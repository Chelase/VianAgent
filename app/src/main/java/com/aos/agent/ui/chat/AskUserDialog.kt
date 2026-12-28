package com.aos.agent.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.aos.agent.R
import com.aos.agent.core.tools.AskUserAnswer
import com.aos.agent.ui.components.AOSPrimaryButton
import com.aos.agent.ui.components.AOSRowDivider
import com.aos.agent.ui.components.AOSSecondaryButton
import com.aos.agent.ui.theme.AOSSizing
import com.aos.agent.ui.theme.AOSSpacing

/**
 * 结构化提问弹窗：问题 + 1-4 个选项 + 可选自由输入。
 * 超时/点外部关闭都算 dismissed，由通道统一处理。
 */
@Composable
fun AskUserDialog(
    pending: PendingQuestion,
    onAnswer: (AskUserAnswer) -> Unit,
    onDismiss: () -> Unit,
) {
    var freeText by rememberSaveable(pending) { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val controlShape = RoundedCornerShape(AOSSizing.controlCorner)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(AOSSizing.cardCorner),
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    text = pending.question,
                    modifier = Modifier.padding(bottom = AOSSpacing.md),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.onSurface,
                )
                pending.options.forEachIndexed { index, option ->
                    ListItem(
                        headlineContent = {
                            Text(
                                text = "${index + 1}. ${option.label}",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        },
                        supportingContent = option.description.takeIf { it.isNotBlank() }?.let {
                            {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = Color.Transparent,
                            headlineColor = colors.onSurface,
                            supportingColor = colors.onSurfaceVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = AOSSizing.touchTarget)
                            .clip(controlShape)
                            .clickable(role = Role.Button) {
                                onAnswer(
                                    AskUserAnswer(
                                        selectedIndex = index,
                                        text = if (option.description.isNotBlank()) {
                                            "${option.label}：${option.description}"
                                        } else {
                                            option.label
                                        },
                                    ),
                                )
                            },
                    )
                    if (index < pending.options.lastIndex) AOSRowDivider()
                }
                if (pending.allowFreeText) {
                    OutlinedTextField(
                        value = freeText,
                        onValueChange = { freeText = it },
                        label = { Text(stringResource(R.string.ask_user_free_text)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = AOSSpacing.md)
                            .heightIn(min = AOSSizing.touchTarget),
                        shape = controlShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.primary,
                            unfocusedBorderColor = colors.outline,
                            focusedTextColor = colors.onSurface,
                            unfocusedTextColor = colors.onSurface,
                            focusedLabelColor = colors.primary,
                            unfocusedLabelColor = colors.onSurfaceVariant,
                            cursorColor = colors.primary,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                        ),
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            if (pending.allowFreeText) {
                AOSPrimaryButton(
                    text = stringResource(R.string.ask_user_send),
                    onClick = {
                        onAnswer(AskUserAnswer(selectedIndex = null, text = freeText.trim()))
                    },
                    enabled = freeText.isNotBlank(),
                )
            }
        },
        dismissButton = {
            AOSSecondaryButton(stringResource(R.string.ask_user_skip), onDismiss)
        },
    )
}
