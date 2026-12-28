package com.aos.agent.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aos.agent.R
import com.aos.agent.ui.components.AOSPrimaryButton
import com.aos.agent.ui.components.AOSRowDivider
import com.aos.agent.ui.components.AOSSecondaryButton
import com.aos.agent.ui.theme.AOSSizing
import com.aos.agent.ui.theme.AOSSpacing

@Composable
fun ToolConfirmDialog(
    pending: PendingConfirm,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val detailShape = RoundedCornerShape(AOSSizing.controlCorner)
    AlertDialog(
        onDismissRequest = onDeny,
        containerColor = colors.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(AOSSizing.cardCorner),
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AOSSpacing.md),
            ) {
                Text(
                    text = stringResource(R.string.chat_tool_confirm_title, pending.toolName),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.onSurface,
                )
                AOSRowDivider()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(detailShape)
                        .background(colors.surfaceContainer)
                        .border(AOSSizing.hairline, colors.outlineVariant, detailShape)
                        .padding(AOSSpacing.md),
                ) {
                    Text(
                        text = stringResource(R.string.chat_tool_confirm_body, pending.argsSummary),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            AOSPrimaryButton(stringResource(R.string.chat_tool_confirm_allow), onAllow)
        },
        dismissButton = {
            AOSSecondaryButton(stringResource(R.string.chat_tool_confirm_deny), onDeny)
        },
    )
}
