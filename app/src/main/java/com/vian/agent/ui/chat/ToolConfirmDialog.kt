package com.vian.agent.ui.chat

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
import com.vian.agent.R
import com.vian.agent.ui.components.VianPrimaryButton
import com.vian.agent.ui.components.VianRowDivider
import com.vian.agent.ui.components.VianSecondaryButton
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing

@Composable
fun ToolConfirmDialog(
    pending: PendingConfirm,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val detailShape = RoundedCornerShape(VianSizing.controlCorner)
    AlertDialog(
        onDismissRequest = onDeny,
        containerColor = colors.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(VianSizing.cardCorner),
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
            ) {
                Text(
                    text = stringResource(R.string.chat_tool_confirm_title, pending.toolName),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.onSurface,
                )
                VianRowDivider()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(detailShape)
                        .background(colors.surfaceContainer)
                        .border(VianSizing.hairline, colors.outlineVariant, detailShape)
                        .padding(VianSpacing.md),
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
            VianPrimaryButton(stringResource(R.string.chat_tool_confirm_allow), onAllow)
        },
        dismissButton = {
            VianSecondaryButton(stringResource(R.string.chat_tool_confirm_deny), onDeny)
        },
    )
}
