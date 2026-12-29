package com.vian.agent.ui.engineer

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
import com.vian.agent.R
import com.vian.agent.core.voice.WakeDebug
import com.vian.agent.core.voice.WakeWordPhrases
import com.vian.agent.system.DriveRestriction
import com.vian.agent.system.DriveUxDiagnostics
import com.vian.agent.system.SystemInfo
import com.vian.agent.system.vehicle.VehicleStatus
import com.vian.agent.ui.components.VianCard
import com.vian.agent.ui.components.VianDataRow
import com.vian.agent.ui.components.VianLabels
import com.vian.agent.ui.components.VianRowDivider
import com.vian.agent.ui.components.VianSecondaryButton
import com.vian.agent.ui.components.VianSectionHeader
import com.vian.agent.ui.components.VianStatusBadge
import com.vian.agent.ui.components.VianStatusDot
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.components.VianSubpageTopBar
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

/**
 * 现代工程师只读诊断页：
 * 车辆信号与系统驾驶限制单独展示，避免把允许触屏理解成车辆已驻车。
 */
@Composable
fun EngineerModeScreen(
    systemInfo: SystemInfo,
    vehicleStatus: VehicleStatus,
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
        VianSubpageTopBar(
            title = stringResource(R.string.engineer_title),
            badge = stringResource(R.string.engineer_subtitle),
            onBackClick = onBackClick,
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val wide = maxWidth >= VianSizing.paneMinWidth
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(VianSizing.safeZone),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.lg),
            ) {
                if (wide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.lg),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(VianSpacing.lg),
                        ) {
                            if (driveDiagnostics != null) {
                                DriveDiagnosticsCard(diagnostics = driveDiagnostics)
                            }
                            WakeDebugCard(phrases = wakePhrases)
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(VianSpacing.lg),
                        ) {
                            VehicleSignalsCard(vehicleStatus)
                            SystemAndDeviceCard(systemInfo = systemInfo)
                        }
                    }
                } else {
                    VehicleSignalsCard(vehicleStatus)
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
private fun VehicleSignalsCard(status: VehicleStatus) {
    VianCard(modifier = Modifier.fillMaxWidth()) {
        VianSectionHeader(title = stringResource(R.string.vehicle_readings))
        Spacer(modifier = Modifier.height(VianSpacing.sm))
        VianLabels.vehicleLabels(status).forEachIndexed { index, item ->
            if (index > 0) VianRowDivider()
            VianDataRow(item.label, item.value)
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
        DriveRestriction.UNRESTRICTED -> VianStatusTone.SUCCESS
        DriveRestriction.RESTRICTED, DriveRestriction.UNKNOWN -> VianStatusTone.WARNING
    }
    VianCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VianSectionHeader(
                title = stringResource(R.string.section_drive_diag),
                modifier = Modifier.weight(1f),
            )
            VianStatusBadge(
                text = VianLabels.driveRestrictionLabel(restriction),
                tone = badgeTone,
            )
        }
        Spacer(modifier = Modifier.height(VianSpacing.md))
        when (diagnostics) {
            is DriveUxDiagnostics.Bound -> {
                VianDataRow(
                    label = stringResource(R.string.drive_diag_binding),
                    value = diagnostics.carService,
                )
            }
            is DriveUxDiagnostics.Unavailable -> {
                VianDataRow(
                    label = stringResource(R.string.drive_diag_reason),
                    value = VianLabels.driveFailureLabel(diagnostics.stage) + "（${diagnostics.reason}）",
                )
                Spacer(modifier = Modifier.height(VianSpacing.md))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(VianSizing.controlCorner))
                        .background(VianTheme.warningSurface)
                        .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
                ) {
                    Text(
                        text = stringResource(R.string.drive_diag_unavailable_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = VianTheme.statusWarning,
                    )
                }
            }
        }
    }
}

@Composable
private fun WakeDebugCard(phrases: List<String>) {
    val debug by WakeDebug.state.collectAsState()
    VianCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VianSectionHeader(
                title = stringResource(R.string.section_wake_debug),
                modifier = Modifier.weight(1f),
            )
            VianSecondaryButton(
                text = stringResource(R.string.wake_debug_reset),
                onClick = { WakeDebug.resetCounters() },
            )
        }
        Spacer(modifier = Modifier.height(VianSpacing.md))
        VianDataRow(
            label = stringResource(R.string.wake_debug_phrases),
            value = if (phrases.isEmpty()) {
                stringResource(R.string.wake_debug_phrases_none)
            } else {
                WakeWordPhrases.displayOf(phrases)
            },
        )
        Spacer(modifier = Modifier.height(VianSpacing.md))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
        ) {
            WakeCounterPill(
                label = stringResource(R.string.wake_debug_hits),
                count = debug.hits,
                tone = VianStatusTone.SUCCESS,
                modifier = Modifier.weight(1f),
            )
            WakeCounterPill(
                label = stringResource(R.string.wake_debug_misses),
                count = debug.misses,
                tone = VianStatusTone.NEUTRAL,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(VianSpacing.md))
        if (debug.observations.isEmpty()) {
            Text(
                text = stringResource(R.string.wake_debug_empty),
                style = MaterialTheme.typography.bodySmall,
                color = VianTheme.textTertiary,
            )
        } else {
            val reversed = debug.observations.asReversed()
            reversed.forEachIndexed { index, item ->
                if (index > 0) VianRowDivider()
                VianDataRow(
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
    tone: VianStatusTone,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val background = when (tone) {
        VianStatusTone.SUCCESS -> VianTheme.successSurface
        else -> colors.surfaceContainer
    }
    val labelColor = when (tone) {
        VianStatusTone.SUCCESS -> VianTheme.statusSuccess
        else -> colors.onSurfaceVariant
    }
    val borderColor = when (tone) {
        VianStatusTone.SUCCESS -> VianTheme.statusSuccess.copy(alpha = 0.22f)
        else -> colors.outlineVariant
    }
    val shape = RoundedCornerShape(VianSizing.controlCorner)
    Row(
        modifier = modifier
            .clip(shape)
            .background(background)
            .border(VianSizing.hairline, borderColor, shape)
            .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VianStatusDot(tone = tone)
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
            style = VianDataText.standard.copy(fontWeight = FontWeight.SemiBold),
            color = if (tone == VianStatusTone.SUCCESS) VianTheme.statusSuccess else colors.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun SystemAndDeviceCard(systemInfo: SystemInfo) {
    VianCard(modifier = Modifier.fillMaxWidth()) {
        VianSectionHeader(title = stringResource(R.string.section_system))
        Spacer(modifier = Modifier.height(VianSpacing.sm))
        VianDataRow(stringResource(R.string.label_android_version), systemInfo.androidVersion)
        VianRowDivider()
        VianDataRow(stringResource(R.string.label_api_level), systemInfo.sdkInt.toString())
        VianRowDivider()
        VianDataRow(
            stringResource(R.string.label_automotive),
            stringResource(if (systemInfo.isAutomotive) R.string.value_yes else R.string.value_no),
        )
        VianRowDivider()
        VianDataRow(stringResource(R.string.label_network), VianLabels.networkLabel(systemInfo.networkTransport))
        Spacer(modifier = Modifier.height(VianSpacing.lg))
        VianSectionHeader(title = stringResource(R.string.section_device))
        Spacer(modifier = Modifier.height(VianSpacing.sm))
        VianDataRow(stringResource(R.string.label_manufacturer), systemInfo.manufacturer)
        VianRowDivider()
        VianDataRow(stringResource(R.string.label_brand), systemInfo.brand)
        VianRowDivider()
        VianDataRow(stringResource(R.string.label_model), systemInfo.model)
        VianRowDivider()
        VianDataRow(stringResource(R.string.label_device), systemInfo.device)
    }
}
