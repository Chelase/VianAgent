package com.vian.agent.ui.engineer

import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import com.vian.agent.R
import com.vian.agent.core.control.ControlBackendMode
import com.vian.agent.core.control.ControlBackendStatus
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossLiveUiState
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
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.components.VianSubpageTopBar
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

/**
 * 现代工程师只读诊断页：
 * 车辆信号、系统驾驶限制、Car Skydive 与 MOSS-Live 会话状态单独展示，
 * 避免把允许触屏理解成车辆已驻车。
 */
@Composable
fun EngineerModeScreen(
    systemInfo: SystemInfo,
    vehicleStatus: VehicleStatus,
    driveDiagnostics: DriveUxDiagnostics? = null,
    onBackClick: () -> Unit,
    controlStatus: ControlBackendStatus? = null,
    canDrawOverlay: Boolean = false,
    mossState: MossLiveUiState? = null,
    mossConfig: MossLiveConfig? = null,
    onProbeControl: (() -> Unit)? = null,
    onBootstrapControl: (() -> Unit)? = null,
    adaptationCard: (@Composable () -> Unit)? = null,
) {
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
                            if (controlStatus != null || mossState != null || mossConfig != null) {
                                LiveAndControlDiagnosticsCard(
                                    controlStatus = controlStatus,
                                    canDrawOverlay = canDrawOverlay,
                                    mossState = mossState,
                                    mossConfig = mossConfig,
                                    onProbeControl = onProbeControl,
                                    onBootstrapControl = onBootstrapControl,
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(VianSpacing.lg),
                        ) {
                            VehicleSignalsCard(vehicleStatus)
                            adaptationCard?.invoke()
                            SystemAndDeviceCard(systemInfo = systemInfo)
                        }
                    }
                } else {
                    VehicleSignalsCard(vehicleStatus)
                    adaptationCard?.invoke()
                    if (driveDiagnostics != null) {
                        DriveDiagnosticsCard(diagnostics = driveDiagnostics)
                    }
                    if (controlStatus != null || mossState != null || mossConfig != null) {
                        LiveAndControlDiagnosticsCard(
                            controlStatus = controlStatus,
                            canDrawOverlay = canDrawOverlay,
                            mossState = mossState,
                            mossConfig = mossConfig,
                            onProbeControl = onProbeControl,
                            onBootstrapControl = onBootstrapControl,
                        )
                    }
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

@Composable
private fun LiveAndControlDiagnosticsCard(
    controlStatus: ControlBackendStatus?,
    canDrawOverlay: Boolean,
    mossState: MossLiveUiState?,
    mossConfig: MossLiveConfig?,
    onProbeControl: (() -> Unit)?,
    onBootstrapControl: (() -> Unit)?,
) {
    val statusTone = when (controlStatus?.mode) {
        ControlBackendMode.ADB_AND_ACCESSIBILITY -> VianStatusTone.SUCCESS
        ControlBackendMode.ADB_ONLY, ControlBackendMode.ACCESSIBILITY_ONLY -> VianStatusTone.INFO
        ControlBackendMode.UNAVAILABLE, null -> VianStatusTone.WARNING
    }
    VianCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VianSectionHeader(
                title = stringResource(R.string.engineer_section_live_control),
                modifier = Modifier.weight(1f),
            )
            controlStatus?.let {
                VianStatusBadge(text = it.label, tone = statusTone)
            }
        }
        Spacer(modifier = Modifier.height(VianSpacing.md))
        if (controlStatus != null) {
            val adbValue = if (controlStatus.adbConnected) {
                "${stringResource(R.string.engineer_status_connected)} · ${controlStatus.adbHost}:${controlStatus.adbPort}" +
                    " (uid=${controlStatus.adbShellUid ?: "?"}, ${controlStatus.adbAuthMode.name})"
            } else {
                "${stringResource(R.string.engineer_status_offline)} · ${controlStatus.adbHost}:${controlStatus.adbPort}"
            }
            VianDataRow(stringResource(R.string.engineer_adb_status), adbValue)
            VianRowDivider()
            VianDataRow(
                stringResource(R.string.engineer_a11y_status),
                stringResource(
                    if (controlStatus.accessibilityConnected) R.string.engineer_status_connected
                    else R.string.engineer_status_offline,
                ),
            )
            VianRowDivider()
            VianDataRow(
                stringResource(R.string.engineer_overlay_status),
                stringResource(
                    if (canDrawOverlay || controlStatus.overlayGranted) R.string.engineer_status_granted
                    else R.string.engineer_status_denied,
                ),
            )
            VianRowDivider()
            VianDataRow(
                stringResource(R.string.engineer_ime_status),
                stringResource(
                    if (controlStatus.imeEnabled) R.string.engineer_status_enabled
                    else R.string.engineer_status_disabled,
                ),
            )
            VianRowDivider()
        }
        if (mossConfig != null) {
            VianDataRow(
                stringResource(R.string.engineer_moss_config),
                if (mossConfig.isConfigured) {
                    "${mossConfig.maskedSummary()} · ${mossConfig.audioRouting.name}"
                } else {
                    stringResource(R.string.engineer_moss_unconfigured)
                },
            )
        }
        if (mossState != null) {
            if (mossConfig != null) VianRowDivider()
            val sessionDesc = buildString {
                append(mossState.phase.name)
                if (!mossState.actualModelId.isNullOrBlank()) {
                    append(" · ")
                    append(mossState.actualModelId)
                }
                if (mossState.isMuted) append(" · muted")
                if (mossState.isSuspendedByFocus) append(" · focus-paused")
                if (!mossState.activeToolName.isNullOrBlank()) {
                    append(" · tool=")
                    append(mossState.activeToolName)
                }
                if (!mossState.errorMessage.isNullOrBlank()) {
                    append(" · ")
                    append(mossState.errorMessage)
                }
            }
            VianDataRow(stringResource(R.string.engineer_moss_phase), sessionDesc)
        }
        if (onProbeControl != null || onBootstrapControl != null) {
            Spacer(modifier = Modifier.height(VianSpacing.md))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onProbeControl != null) {
                    VianSecondaryButton(
                        text = stringResource(R.string.engineer_control_probe),
                        onClick = onProbeControl,
                    )
                }
                if (onBootstrapControl != null) {
                    VianSecondaryButton(
                        text = stringResource(R.string.engineer_control_bootstrap),
                        onClick = onBootstrapControl,
                    )
                }
            }
        }
    }
}
