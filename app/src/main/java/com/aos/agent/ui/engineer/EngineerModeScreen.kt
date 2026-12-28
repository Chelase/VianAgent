package com.aos.agent.ui.engineer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.aos.agent.R
import com.aos.agent.core.voice.WakeDebug
import com.aos.agent.core.voice.WakeWordPhrases
import com.aos.agent.system.DriveRestriction
import com.aos.agent.system.DriveUxDiagnostics
import com.aos.agent.system.SystemInfo
import com.aos.agent.ui.components.AOSCard
import com.aos.agent.ui.components.AOSDataRow
import com.aos.agent.ui.components.AOSLabels
import com.aos.agent.ui.components.AOSRowDivider
import com.aos.agent.ui.components.AOSSecondaryButton
import com.aos.agent.ui.components.AOSSectionHeader
import com.aos.agent.ui.components.AOSStatusBadge
import com.aos.agent.ui.components.AOSStatusDot
import com.aos.agent.ui.components.AOSStatusTone
import com.aos.agent.ui.components.AOSSubpageTopBar
import com.aos.agent.ui.theme.AOSDataText
import com.aos.agent.ui.theme.AOSSizing
import com.aos.agent.ui.theme.AOSSpacing
import com.aos.agent.ui.theme.AOSTheme

/**
 * 现代工程师只读诊断页：
 * 吸顶工具栏 + 可滚动响应式双栏/单栏布局 + 三张无冗余发丝卡片（驾驶态诊断、唤醒调试、系统与设备）。
 */
@Composable
fun EngineerModeScreen(
    systemInfo: SystemInfo,
    wakePhrases: List<String> = emptyList(),
    driveDiagnostics: DriveUxDiagnostics? = null,
    onBackClick: () -> Unit,
) {
    DisposableEffect(Unit) {
        WakeDebug.open()
        onDispose { WakeDebug.close() }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        AOSSubpageTopBar(
            title = stringResource(R.string.engineer_title),
            badge = stringResource(R.string.engineer_subtitle),
            onBackClick = onBackClick,
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val wide = maxWidth >= AOSSizing.paneMinWidth
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(AOSSizing.safeZone),
                verticalArrangement = Arrangement.spacedBy(AOSSpacing.lg),
            ) {
                if (wide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AOSSpacing.lg),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(AOSSpacing.lg),
                        ) {
                            if (driveDiagnostics != null) {
                                DriveDiagnosticsCard(diagnostics = driveDiagnostics)
                            }
                            WakeDebugCard(phrases = wakePhrases)
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(AOSSpacing.lg),
                        ) {
                            SystemAndDeviceCard(systemInfo = systemInfo)
                        }
                    }
                } else {
                    if (driveDiagnostics != null) {
                        DriveDiagnosticsCard(diagnostics = driveDiagnostics)
                    }
                    WakeDebugCard(phrases = wakePhrases)
                    SystemAndDeviceCard(systemInfo = systemInfo)
                }
            }
        }
    }
}

@Composable
private fun DriveDiagnosticsCard(diagnostics: DriveUxDiagnostics) {
    val restriction = when (diagnostics) {
        is DriveUxDiagnostics.Bound -> diagnostics.restriction
        is DriveUxDiagnostics.Unavailable -> DriveRestriction.UNKNOWN
    }
    val badgeTone = when (restriction) {
        DriveRestriction.UNRESTRICTED -> AOSStatusTone.SUCCESS
        DriveRestriction.RESTRICTED, DriveRestriction.UNKNOWN -> AOSStatusTone.WARNING
    }
    AOSCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AOSSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AOSSectionHeader(
                title = stringResource(R.string.section_drive_diag),
                modifier = Modifier.weight(1f),
            )
            AOSStatusBadge(
                text = AOSLabels.driveRestrictionLabel(restriction),
                tone = badgeTone,
            )
        }
        Spacer(modifier = Modifier.height(AOSSpacing.md))
        when (diagnostics) {
            is DriveUxDiagnostics.Bound -> {
                AOSDataRow(
                    label = stringResource(R.string.drive_diag_binding),
                    value = diagnostics.carService,
                )
            }
            is DriveUxDiagnostics.Unavailable -> {
                AOSDataRow(
                    label = stringResource(R.string.drive_diag_reason),
                    value = AOSLabels.driveFailureLabel(diagnostics.stage) + "（${diagnostics.reason}）",
                )
                Spacer(modifier = Modifier.height(AOSSpacing.md))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AOSSizing.controlCorner))
                        .background(AOSTheme.warningSurface)
                        .padding(horizontal = AOSSpacing.md, vertical = AOSSpacing.sm),
                ) {
                    Text(
                        text = stringResource(R.string.drive_diag_unavailable_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = AOSTheme.statusWarning,
                    )
                }
            }
        }
    }
}

@Composable
private fun WakeDebugCard(phrases: List<String>) {
    val debug by WakeDebug.state.collectAsState()
    AOSCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AOSSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AOSSectionHeader(
                title = stringResource(R.string.section_wake_debug),
                modifier = Modifier.weight(1f),
            )
            AOSSecondaryButton(
                text = stringResource(R.string.wake_debug_reset),
                onClick = { WakeDebug.resetCounters() },
            )
        }
        Spacer(modifier = Modifier.height(AOSSpacing.md))
        AOSDataRow(
            label = stringResource(R.string.wake_debug_phrases),
            value = if (phrases.isEmpty()) {
                stringResource(R.string.wake_debug_phrases_none)
            } else {
                WakeWordPhrases.displayOf(phrases)
            },
        )
        Spacer(modifier = Modifier.height(AOSSpacing.md))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AOSSpacing.md),
        ) {
            WakeCounterPill(
                label = stringResource(R.string.wake_debug_hits),
                count = debug.hits,
                tone = AOSStatusTone.SUCCESS,
                modifier = Modifier.weight(1f),
            )
            WakeCounterPill(
                label = stringResource(R.string.wake_debug_misses),
                count = debug.misses,
                tone = AOSStatusTone.NEUTRAL,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(AOSSpacing.md))
        if (debug.observations.isEmpty()) {
            Text(
                text = stringResource(R.string.wake_debug_empty),
                style = MaterialTheme.typography.bodySmall,
                color = AOSTheme.textTertiary,
            )
        } else {
            val reversed = debug.observations.asReversed()
            reversed.forEachIndexed { index, item ->
                if (index > 0) AOSRowDivider()
                AOSDataRow(
                    label = "+%.1fs".format(item.sinceOpenMillis / 1000f),
                    value = stringResource(
                        if (item.matched) R.string.wake_debug_result_hit else R.string.wake_debug_result_miss,
                        item.text.ifBlank { stringResource(R.string.wake_debug_result_empty) },
                    ),
                )
            }
        }
    }
}

@Composable
private fun WakeCounterPill(
    label: String,
    count: Int,
    tone: AOSStatusTone,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val background = when (tone) {
        AOSStatusTone.SUCCESS -> AOSTheme.successSurface
        else -> colors.surfaceContainer
    }
    val labelColor = when (tone) {
        AOSStatusTone.SUCCESS -> AOSTheme.statusSuccess
        else -> colors.onSurfaceVariant
    }
    val borderColor = when (tone) {
        AOSStatusTone.SUCCESS -> AOSTheme.statusSuccess.copy(alpha = 0.22f)
        else -> colors.outlineVariant
    }
    val shape = RoundedCornerShape(AOSSizing.controlCorner)
    Row(
        modifier = modifier
            .clip(shape)
            .background(background)
            .border(AOSSizing.hairline, borderColor, shape)
            .padding(horizontal = AOSSpacing.md, vertical = AOSSpacing.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(AOSSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AOSStatusDot(tone = tone)
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = count.toString(),
            style = AOSDataText.standard.copy(fontWeight = FontWeight.SemiBold),
            color = if (tone == AOSStatusTone.SUCCESS) AOSTheme.statusSuccess else colors.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun SystemAndDeviceCard(systemInfo: SystemInfo) {
    AOSCard(modifier = Modifier.fillMaxWidth()) {
        AOSSectionHeader(title = stringResource(R.string.section_system))
        Spacer(modifier = Modifier.height(AOSSpacing.sm))
        AOSDataRow(stringResource(R.string.label_android_version), systemInfo.androidVersion)
        AOSRowDivider()
        AOSDataRow(stringResource(R.string.label_api_level), systemInfo.sdkInt.toString())
        AOSRowDivider()
        AOSDataRow(
            stringResource(R.string.label_automotive),
            stringResource(if (systemInfo.isAutomotive) R.string.value_yes else R.string.value_no),
        )
        AOSRowDivider()
        AOSDataRow(stringResource(R.string.label_network), AOSLabels.networkLabel(systemInfo.networkTransport))
        Spacer(modifier = Modifier.height(AOSSpacing.lg))
        AOSSectionHeader(title = stringResource(R.string.section_device))
        Spacer(modifier = Modifier.height(AOSSpacing.sm))
        AOSDataRow(stringResource(R.string.label_manufacturer), systemInfo.manufacturer)
        AOSRowDivider()
        AOSDataRow(stringResource(R.string.label_brand), systemInfo.brand)
        AOSRowDivider()
        AOSDataRow(stringResource(R.string.label_model), systemInfo.model)
        AOSRowDivider()
        AOSDataRow(stringResource(R.string.label_device), systemInfo.device)
    }
}
