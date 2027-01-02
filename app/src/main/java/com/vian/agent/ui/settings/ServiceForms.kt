package com.vian.agent.ui.settings

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.core.tools.ToolPermission
import com.vian.agent.core.tools.mcp.McpServerConfig
import com.vian.agent.ui.components.CockpitActionButton
import com.vian.agent.ui.components.CockpitButtonStyle
import com.vian.agent.ui.components.CockpitPanel
import com.vian.agent.ui.components.CockpitSurfaceTone
import com.vian.agent.ui.components.CockpitWell
import com.vian.agent.ui.components.VianPrimaryButton
import com.vian.agent.ui.components.VianSecondaryButton
import com.vian.agent.ui.components.VianStatusBadge
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.components.cockpitSurface
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

@Composable
internal fun ModelForm(
    draft: SettingsDraft,
    current: Triple<String, String, String>?,
    onSave: (String, String, String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    with(draft) {
        // 离开本组立即恢复密钥遮罩。异步回填不能覆盖已编辑字段，但会补齐未编辑字段以免误清既有 API Key。
        var showKey by remember { mutableStateOf(false) }
        var submitted by remember { mutableStateOf(false) }
        var baseUrlEdited by remember { mutableStateOf(false) }
        var modelNameEdited by remember { mutableStateOf(false) }
        var apiKeyEdited by remember { mutableStateOf(false) }

        val effectiveApiKey = if (!apiKeyEdited && apiKey.isBlank() && current != null && current.third.isNotBlank()) {
            current.third
        } else {
            apiKey.trim()
        }
        val matches = current != null && current.first == baseUrl.trim() &&
            current.second == model.trim() && current.third == effectiveApiKey
        LaunchedEffect(current, matches) {
            if (matches) {
                modelDraftEdited = false
                baseUrlEdited = false
                modelNameEdited = false
                apiKeyEdited = false
            }
            if (current != null) {
                if (!modelDraftEdited) {
                    baseUrl = current.first
                    model = current.second
                    apiKey = current.third
                } else {
                    if (!baseUrlEdited && baseUrl.isBlank() && current.first.isNotBlank()) {
                        baseUrl = current.first
                    }
                    if (!modelNameEdited && model.isBlank() && current.second.isNotBlank()) {
                        model = current.second
                    }
                    if (!apiKeyEdited && apiKey.isBlank() && current.third.isNotBlank()) {
                        apiKey = current.third
                    }
                }
            }
        }
        fun edited() {
            modelDraftEdited = true
            submitted = false
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // 1. 当前生效配置遥测摘要卡（蓝调 ACCENT 面板，已配置时展示）
            if (current != null) {
                CockpitPanel(
                    eyebrow = stringResource(R.string.settings_panel_model_active_eyebrow),
                    title = stringResource(R.string.settings_panel_model_active_title),
                    tone = CockpitSurfaceTone.ACCENT,
                    headerTrailing = {
                        VianStatusBadge(
                            text = stringResource(R.string.settings_status_configured),
                            tone = VianStatusTone.SUCCESS,
                        )
                    },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                    ) {
                        ActiveSummaryWell(
                            label = stringResource(R.string.settings_model_summary_model),
                            value = current.second,
                            accentValue = true,
                            modifier = Modifier.weight(1f),
                        )
                        ActiveSummaryWell(
                            label = stringResource(R.string.settings_model_summary_endpoint),
                            value = current.first,
                            modifier = Modifier.weight(1.4f),
                        )
                        ActiveSummaryWell(
                            label = stringResource(R.string.settings_model_summary_key),
                            value = stringResource(
                                if (current.third.isNotBlank()) R.string.settings_model_key_set
                                else R.string.settings_model_key_empty,
                            ),
                            modifier = Modifier.weight(0.9f),
                        )
                    }
                }
            }

            // 2. 服务接入参数编辑卡（纯白雕塑面板）
            CockpitPanel(
                eyebrow = stringResource(R.string.settings_panel_model_form_eyebrow),
                title = stringResource(R.string.settings_panel_model_form_title),
                tone = CockpitSurfaceTone.PANEL,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
                ) {
                    Field(R.string.chat_config_baseurl, baseUrl, { baseUrl = it; baseUrlEdited = true; edited() })
                    Field(R.string.chat_config_model, model, { model = it; modelNameEdited = true; edited() })
                    Field(
                        label = R.string.chat_config_key,
                        value = apiKey,
                        onValueChange = { apiKey = it; apiKeyEdited = true; edited() },
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        visual = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailing = {
                            TextButton(
                                onClick = { showKey = !showKey },
                                modifier = Modifier.heightIn(min = VianSizing.touchTarget),
                            ) {
                                Text(
                                    text = stringResource(if (showKey) R.string.settings_hide_key else R.string.settings_show_key),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.primary,
                                )
                            }
                        },
                    )
                    Note(stringResource(R.string.settings_key_hint))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CockpitActionButton(
                            text = stringResource(R.string.settings_save_model),
                            style = CockpitButtonStyle.PRIMARY,
                            onClick = {
                                showKey = false
                                submitted = true
                                onSave(baseUrl.trim(), model.trim(), effectiveApiKey)
                            },
                            enabled = baseUrl.isNotBlank() && model.isNotBlank() && !matches,
                        )
                        if (submitted && matches) {
                            VianStatusBadge(
                                text = stringResource(R.string.settings_saved),
                                tone = VianStatusTone.SUCCESS,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveSummaryWell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accentValue: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    CockpitWell(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = label.uppercase(),
                style = VianDataText.instrumentLabel,
                color = if (accentValue) colors.primary else VianTheme.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = VianDataText.standard.copy(
                    fontWeight = if (accentValue) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (accentValue) colors.primary else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
    val extended = VianTheme
    with(draft) {
        var submitted by remember { mutableStateOf(false) }
        var confirmDelete by remember { mutableStateOf(false) }
        val existing = servers.firstOrNull { it.id == mcpName.trim() }
        val matches = existing != null && existing.url == mcpUrl.trim()

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // 1. 添加或编辑来源卡
            CockpitPanel(
                eyebrow = stringResource(R.string.settings_panel_mcp_add_eyebrow),
                title = stringResource(R.string.settings_panel_mcp_add_title),
                tone = CockpitSurfaceTone.PANEL,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
                ) {
                    Field(R.string.chat_mcp_name, mcpName, { mcpName = it; submitted = false }, KeyboardType.Text)
                    Field(R.string.chat_mcp_url, mcpUrl, { mcpUrl = it; submitted = false }, imeAction = ImeAction.Done)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    ) {
                        CockpitActionButton(
                            text = stringResource(R.string.settings_mcp_save),
                            style = CockpitButtonStyle.PRIMARY,
                            onClick = {
                                submitted = true
                                onSave(mcpName.trim(), mcpUrl.trim())
                            },
                            enabled = mcpName.isNotBlank() && mcpUrl.isNotBlank() && !matches,
                        )
                        if (existing != null) {
                            CockpitActionButton(
                                text = stringResource(R.string.settings_mcp_delete),
                                style = CockpitButtonStyle.DANGER,
                                onClick = { confirmDelete = true },
                            )
                        }
                    }
                    if (submitted && matches) {
                        VianStatusBadge(
                            text = stringResource(R.string.settings_saved),
                            tone = VianStatusTone.SUCCESS,
                        )
                    }
                }
            }

            if (existing != null && confirmDelete) {
                AlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    containerColor = extended.panelElevated,
                    shape = RoundedCornerShape(VianSizing.cardCorner),
                    title = {
                        Text(
                            text = stringResource(R.string.settings_mcp_delete_prompt, existing.id),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.onSurface,
                        )
                    },
                    confirmButton = {
                        VianPrimaryButton(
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
                        VianSecondaryButton(
                            text = stringResource(R.string.settings_mcp_cancel),
                            onClick = { confirmDelete = false },
                        )
                    },
                )
            }

            // 2. 已登记 MCP 来源列表卡
            CockpitPanel(
                eyebrow = stringResource(R.string.settings_panel_mcp_list_eyebrow),
                title = stringResource(R.string.settings_panel_mcp_list_title),
                tone = CockpitSurfaceTone.PANEL,
                headerTrailing = {
                    VianStatusBadge(
                        text = if (servers.isEmpty()) {
                            stringResource(R.string.settings_status_mcp_none)
                        } else {
                            stringResource(R.string.settings_status_mcp_count, servers.size)
                        },
                        tone = if (servers.isEmpty()) VianStatusTone.NEUTRAL else VianStatusTone.INFO,
                    )
                },
            ) {
                if (servers.isEmpty()) {
                    CockpitWell(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(VianSpacing.md),
                    ) {
                        Note(stringResource(R.string.settings_mcp_empty))
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    ) {
                        servers.forEach { server ->
                            val selected = server == existing
                            val permissionTone = when (server.permission) {
                                ToolPermission.Auto -> VianStatusTone.SUCCESS
                                ToolPermission.Ask -> VianStatusTone.INFO
                                ToolPermission.Forbid -> VianStatusTone.WARNING
                            }
                            val itemShape = RoundedCornerShape(VianSizing.controlCorner)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = VianSizing.touchTarget)
                                    .then(
                                        if (selected) {
                                            Modifier
                                                .clip(itemShape)
                                                .background(colors.primaryContainer)
                                                .border(1.5.dp, colors.primary, itemShape)
                                        } else {
                                            Modifier.cockpitSurface(
                                                tone = CockpitSurfaceTone.WELL,
                                                cornerRadius = VianSizing.controlCorner,
                                            )
                                        },
                                    )
                                    .clickable {
                                        submitted = false
                                        mcpName = server.id
                                        mcpUrl = server.url
                                    }
                                    .testTag("settings_mcp_source_${server.id}")
                                    .padding(horizontal = VianSpacing.md, vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.5.dp)
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(if (selected) colors.primary else colors.outline),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(VianSpacing.xxs),
                                ) {
                                    Text(
                                        text = server.id,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = server.url,
                                        style = VianDataText.standard,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                VianStatusBadge(
                                    text = server.permission.name.lowercase(),
                                    tone = permissionTone,
                                )
                            }
                        }
                    }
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
    CockpitTextField(
        label = stringResource(label),
        value = value,
        onValueChange = onValueChange,
        keyboardType = keyboardType,
        imeAction = imeAction,
        visualTransformation = visual,
        trailingIcon = trailing,
    )
}

/**
 * Mira 蓝白雾感下沉输入框：雾蓝底槽 + 1.8dp 亮蓝聚焦框 + 亮蓝标签（完整保留 Compose TextField 语义）。
 */
@Composable
internal fun CockpitTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 4,
    isError: Boolean = false,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(VianSizing.controlCorner)

    val focusBorderModifier = when {
        isError -> Modifier.border(1.8.dp, extended.statusError, shape)
        focused -> Modifier.border(1.8.dp, colors.primary, shape)
        else -> Modifier
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .cockpitSurface(
                tone = if (focused && !extended.isDark) CockpitSurfaceTone.ELEVATED else CockpitSurfaceTone.WELL,
                cornerRadius = VianSizing.controlCorner,
            )
            .then(focusBorderModifier),
    ) {
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = VianSizing.fieldHeight),
            label = {
                Text(
                    text = label,
                    style = VianDataText.instrumentLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            textStyle = textStyle,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            isError = isError,
            visualTransformation = visualTransformation,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            trailingIcon = trailingIcon,
            interactionSource = interactionSource,
            shape = shape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                errorContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                errorIndicatorColor = Color.Transparent,
                cursorColor = colors.primary,
                errorCursorColor = extended.statusError,
                focusedTextColor = colors.onSurface,
                unfocusedTextColor = colors.onSurface,
                focusedLabelColor = colors.primary,
                unfocusedLabelColor = colors.onSurfaceVariant,
                errorLabelColor = extended.statusError,
            ),
        )
    }
}

/** Mira 精工开关行：开启态亮蓝边框与高对比皇家蓝轨道，关闭态雾蓝下沉槽，整行 >=72dp。 */
@Composable
internal fun CockpitSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = VianSizing.touchTarget)
            .cockpitSurface(
                tone = if (checked) CockpitSurfaceTone.ELEVATED else CockpitSurfaceTone.WELL,
                cornerRadius = VianSizing.controlCorner,
                borderColorOverride = if (checked) colors.primary.copy(alpha = 0.45f) else null,
            )
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = VianSpacing.md, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.xxs),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onPrimary,
                checkedTrackColor = colors.primary,
                checkedBorderColor = colors.primary,
                uncheckedThumbColor = colors.onSurfaceVariant,
                uncheckedTrackColor = extended.panelBackground,
                uncheckedBorderColor = colors.outline,
            ),
        )
    }
}

/** Mira 蓝白离散选项磁贴：选中态柔和钴蓝容器 + 1.5dp 亮蓝边框 + 蓝色勾选标识，未选中态雾蓝下沉槽。 */
@Composable
internal fun CockpitChoiceTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(90),
        label = "choiceTileScale",
    )
    val tileShape = RoundedCornerShape(VianSizing.controlCorner)

    Row(
        modifier = modifier
            .scale(scale)
            .heightIn(min = VianSizing.touchTarget)
            .then(
                if (selected) {
                    Modifier
                        .clip(tileShape)
                        .background(colors.primaryContainer)
                        .border(1.5.dp, colors.primary, tileShape)
                } else {
                    Modifier.cockpitSurface(
                        tone = CockpitSurfaceTone.WELL,
                        cornerRadius = VianSizing.controlCorner,
                    )
                },
            )
            .clickable(
                role = Role.RadioButton,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (selected) {
            ChoiceCheckMark(tint = colors.primary)
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = VianTheme.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ChoiceCheckMark(tint: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.16f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.78f)
            lineTo(w * 0.86f, h * 0.24f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = w * 0.16f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
