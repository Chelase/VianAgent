package com.aos.agent.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import com.aos.agent.R
import com.aos.agent.core.tools.ToolPermission
import com.aos.agent.core.tools.mcp.McpServerConfig
import com.aos.agent.ui.components.AOSPrimaryButton
import com.aos.agent.ui.components.AOSRowDivider
import com.aos.agent.ui.components.AOSSecondaryButton
import com.aos.agent.ui.components.AOSStatusBadge
import com.aos.agent.ui.components.AOSStatusTone
import com.aos.agent.ui.theme.AOSSizing
import com.aos.agent.ui.theme.AOSSpacing
import com.aos.agent.ui.theme.AOSTheme

@Composable
internal fun ModelForm(
    draft: SettingsDraft,
    current: Triple<String, String, String>?,
    onSave: (String, String, String) -> Unit,
) {
    with(draft) {
        // 离开本组立即恢复密钥遮罩。异步回填不能覆盖已编辑的草稿。
        var showKey by remember { mutableStateOf(false) }
        var submitted by remember { mutableStateOf(false) }
        val matches = current != null && current.first == baseUrl.trim() &&
            current.second == model.trim() && current.third == apiKey.trim()
        LaunchedEffect(current, matches) {
            if (matches) modelDraftEdited = false
            if (current != null && !modelDraftEdited) {
                baseUrl = current.first
                model = current.second
                apiKey = current.third
            }
        }
        fun edited() {
            modelDraftEdited = true
            submitted = false
        }
        Field(R.string.chat_config_baseurl, baseUrl, { baseUrl = it; edited() })
        Field(R.string.chat_config_model, model, { model = it; edited() })
        Field(
            R.string.chat_config_key, apiKey, { apiKey = it; edited() },
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
            visual = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailing = {
                TextButton(
                    onClick = { showKey = !showKey },
                    modifier = Modifier.heightIn(min = AOSSizing.touchTarget),
                ) {
                    Text(stringResource(if (showKey) R.string.settings_hide_key else R.string.settings_show_key))
                }
            },
        )
        Note(stringResource(R.string.settings_key_hint))
        AOSPrimaryButton(
            text = stringResource(R.string.settings_save_model),
            onClick = {
                showKey = false
                submitted = true
                onSave(baseUrl.trim(), model.trim(), apiKey.trim())
            },
            enabled = baseUrl.isNotBlank() && model.isNotBlank() && !matches,
        )
        if (submitted && matches) Note(stringResource(R.string.settings_saved), AOSTheme.statusSuccess)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun McpForm(
    draft: SettingsDraft,
    servers: List<McpServerConfig>,
    onSave: (String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    with(draft) {
        var submitted by remember { mutableStateOf(false) }
        var confirmDelete by remember { mutableStateOf(false) }
        val existing = servers.firstOrNull { it.id == mcpName.trim() }
        val matches = existing != null && existing.url == mcpUrl.trim()
        Field(R.string.chat_mcp_name, mcpName, { mcpName = it; submitted = false }, KeyboardType.Text)
        Field(R.string.chat_mcp_url, mcpUrl, { mcpUrl = it; submitted = false }, imeAction = ImeAction.Done)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(AOSSpacing.md),
            verticalArrangement = Arrangement.spacedBy(AOSSpacing.sm),
        ) {
            AOSPrimaryButton(
                text = stringResource(R.string.settings_mcp_save),
                onClick = {
                    submitted = true
                    onSave(mcpName.trim(), mcpUrl.trim())
                },
                enabled = mcpName.isNotBlank() && mcpUrl.isNotBlank() && !matches,
            )
            if (existing != null) {
                AOSSecondaryButton(
                    text = stringResource(R.string.settings_mcp_delete),
                    onClick = { confirmDelete = true },
                )
            }
        }
        if (submitted && matches) Note(stringResource(R.string.settings_saved), AOSTheme.statusSuccess)
        if (existing != null && confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                containerColor = colors.surface,
                shape = RoundedCornerShape(AOSSizing.cardCorner),
                title = {
                    Text(
                        text = stringResource(R.string.settings_mcp_delete_prompt, existing.id),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface,
                    )
                },
                confirmButton = {
                    AOSPrimaryButton(
                        text = stringResource(R.string.settings_mcp_confirm),
                        modifier = Modifier.testTag("settings_mcp_confirm"),
                        onClick = {
                            confirmDelete = false
                            submitted = false
                            mcpName = ""
                            mcpUrl = ""
                            onDelete(existing.id)
                        },
                    )
                },
                dismissButton = {
                    AOSSecondaryButton(
                        text = stringResource(R.string.settings_mcp_cancel),
                        onClick = { confirmDelete = false },
                    )
                },
            )
        }
        if (servers.isEmpty()) {
            Note(stringResource(R.string.settings_mcp_empty))
        } else {
            AOSRowDivider()
            val itemShape = RoundedCornerShape(AOSSizing.controlCorner)
            servers.forEach { server ->
                val selected = server == existing
                val permissionTone = when (server.permission) {
                    ToolPermission.Auto -> AOSStatusTone.SUCCESS
                    ToolPermission.Ask -> AOSStatusTone.INFO
                    ToolPermission.Forbid -> AOSStatusTone.WARNING
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AOSSizing.touchTarget)
                        .clip(itemShape)
                        .background(if (selected) colors.primaryContainer else Color.Transparent)
                        .border(
                            width = AOSSizing.hairline,
                            color = if (selected) colors.primary.copy(alpha = 0.45f) else colors.outlineVariant,
                            shape = itemShape,
                        )
                        .clickable {
                            submitted = false
                            mcpName = server.id
                            mcpUrl = server.url
                        }
                        .testTag("settings_mcp_source_${server.id}")
                        .padding(horizontal = AOSSpacing.md, vertical = AOSSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(AOSSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(AOSSpacing.xxs),
                    ) {
                        Text(
                            text = server.id,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = server.url,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    AOSStatusBadge(
                        text = server.permission.name.lowercase(),
                        tone = permissionTone,
                    )
                }
            }
        }
    }
}

@Composable
internal fun Field(
    @StringRes label: Int,
    value: String,
    onValueChange: (String) -> Unit,
    keyboardType: KeyboardType = KeyboardType.Uri,
    imeAction: ImeAction = ImeAction.Next,
    visual: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().heightIn(min = AOSSizing.fieldHeight),
        label = { Text(stringResource(label), style = MaterialTheme.typography.bodySmall) },
        textStyle = MaterialTheme.typography.bodyMedium,
        singleLine = true,
        shape = RoundedCornerShape(AOSSizing.controlCorner),
        visualTransformation = visual,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        trailingIcon = trailing,
    )
}
