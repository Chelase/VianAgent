package com.vian.agent.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.core.control.ControlBackendMode
import com.vian.agent.core.control.ControlBackendStatus
import com.vian.agent.core.control.LocalAdbClient
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.moss.MossVoiceItem
import com.vian.agent.core.moss.VoiceEngineMode
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.tools.mcp.McpServerConfig
import com.vian.agent.core.update.InstallGate
import com.vian.agent.core.update.UpdateFailure
import com.vian.agent.core.update.UpdateOutcome
import com.vian.agent.core.voice.WakeVariant
import com.vian.agent.data.store.MossSettingsSnapshot
import com.vian.agent.data.store.VoiceSettings
import com.vian.agent.system.voice.WakeModelState
import com.vian.agent.ui.browser.BrowserIcons
import com.vian.agent.ui.components.UpdateIndicator
import com.vian.agent.ui.components.VianCard
import com.vian.agent.ui.components.VianLanguageSwitch
import com.vian.agent.ui.components.VianPrimaryButton
import com.vian.agent.ui.components.VianRowDivider
import com.vian.agent.ui.components.VianSecondaryButton
import com.vian.agent.ui.components.VianStatusBadge
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

private enum class Section(@param:StringRes val label: Int) {
    Model(R.string.settings_section_model),
    Mcp(R.string.settings_section_mcp),
    Voice(R.string.settings_section_voice),
    MossLive(R.string.settings_section_moss_live),
    CarControl(R.string.settings_section_car_control),
    General(R.string.settings_general),
}

/** 标签与滚动位置可以恢复，表单（尤其是 API Key）只由 Activity 内存中的草稿持有。 */
@Composable
fun SettingsScreen(
    currentLlm: Triple<String, String, String>?,
    mcpServers: List<McpServerConfig>,
    onSaveModel: (baseUrl: String, model: String, apiKey: String) -> Unit,
    onSaveMcp: (name: String, url: String) -> Unit,
    onDeleteMcp: (name: String) -> Unit,
    darkTheme: Boolean = false,
    voiceSettings: VoiceSettings = VoiceSettings(),
    wakeModelState: WakeModelState = WakeModelState.Missing,
    currentLanguageLabel: String = stringResource(R.string.language_current),
    targetLanguageLabel: String = stringResource(R.string.language_switch_to),
    languageSwitchable: Boolean = false,
    onLanguageToggle: () -> Unit = {},
    onOpenEngineer: () -> Unit = {},
    onToggleTheme: () -> Unit = {},
    onToggleTts: (Boolean) -> Unit = {},
    onToggleContinuous: (Boolean) -> Unit = {},
    onToggleBargeIn: (Boolean) -> Unit = {},
    onToggleWake: (Boolean) -> Unit = {},
    onSaveAgentName: (String) -> Unit = {},
    onToggleWakeVariant: (WakeVariant, Boolean) -> Unit = { _, _ -> },
    onDownloadWakeModel: () -> Unit = {},
    appVersionLabel: String = "",
    updateChecking: Boolean = false,
    updateOutcome: UpdateOutcome? = null,
    autoCheckEnabled: Boolean? = null,
    onAutoCheckChange: (Boolean) -> Unit = {},
    manualUpdateFailure: UpdateFailure? = null,
    canLaunchInstaller: Boolean = true,
    installGate: InstallGate = InstallGate.PERMISSION_NEEDED,
    downloadPercent: Int? = null,
    @StringRes installMessageRes: Int? = null,
    onCheckUpdate: () -> Unit = {},
    onDownloadAndInstall: () -> Unit = {},
    onOpenInstallPermissionSettings: () -> Unit = {},
    speechInputAvailable: Boolean = true,
    speechOutputAvailable: Boolean = true,
    draft: SettingsDraft = remember { SettingsDraft() },
    requestedSection: String? = null,
    onRequestedSectionConsumed: () -> Unit = {},
    mossSettings: MossSettingsSnapshot = MossSettingsSnapshot(),
    mossState: MossLiveUiState = MossLiveUiState(),
    mossVoices: List<MossVoiceItem> = emptyList(),
    mossLoadingVoices: Boolean = false,
    mossVoicesError: String? = null,
    onMossModeChange: (VoiceEngineMode) -> Unit = {},
    onSaveMossConfig: (MossLiveConfig) -> Unit = {},
    onFetchMossVoices: (apiKey: String, voicesUrl: String) -> Unit = { _, _ -> },
    onStartMossTestSession: () -> Unit = {},
    onStopMossSession: () -> Unit = {},
    controlStatus: ControlBackendStatus = ControlBackendStatus(
        mode = ControlBackendMode.UNAVAILABLE,
        adbConnected = false,
    ),
    canDrawOverlay: Boolean = false,
    skydiveHudState: SkydiveHudState = SkydiveHudState(),
    adbHost: String = LocalAdbClient.DEFAULT_HOST,
    adbPort: Int = LocalAdbClient.DEFAULT_PORT,
    visionFallback: Boolean = true,
    onBootstrapCarControl: () -> Unit = {},
    onRefreshCarControlStatus: () -> Unit = {},
    onUpdateAdbEndpoint: (String, Int) -> Unit = { _, _ -> },
    onToggleVisionFallback: (Boolean) -> Unit = {},
    onQuickInspectScreen: () -> Unit = {},
    onQuickSkydiveDemo: (String) -> Unit = {},
    onStopSkydive: () -> Unit = {},
) {
    var selected by rememberSaveable { mutableStateOf(Section.Model) }
    LaunchedEffect(requestedSection) {
        when (requestedSection) {
            "moss_live" -> {
                selected = Section.MossLive
                onRequestedSectionConsumed()
            }
            "car_control" -> {
                selected = Section.CarControl
                onRequestedSectionConsumed()
            }
            "voice" -> {
                selected = Section.Voice
                onRequestedSectionConsumed()
            }
        }
    }
    val scrollPositions = rememberSaveableStateHolder()
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize().background(colors.background),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .horizontalScroll(rememberScrollState())
                .selectableGroup()
                .padding(horizontal = VianSpacing.lg, vertical = VianSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Section.entries.forEach { section ->
                val active = section == selected
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) colors.primaryContainer else Color.Transparent)
                        .then(
                            if (active) {
                                Modifier.border(VianSizing.hairline, colors.primary.copy(alpha = 0.25f), CircleShape)
                            } else {
                                Modifier
                            },
                        )
                        .selectable(selected = active, role = Role.Tab) { selected = section }
                        .testTag("settings_${section.name.lowercase()}")
                        .heightIn(min = VianSizing.touchTarget)
                        .padding(horizontal = VianSpacing.lg, vertical = VianSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(section.label),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (active) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                    if (section == Section.General && updateOutcome is UpdateOutcome.Available) {
                        UpdateIndicator()
                    }
                }
            }
        }
        VianRowDivider()
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            scrollPositions.SaveableStateProvider(selected.name) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = VianSpacing.lg, vertical = VianSpacing.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    VianCard(
                        modifier = Modifier
                            .widthIn(max = VianSizing.contentMaxWidth)
                            .fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
                        ) {
                            when (selected) {
                                Section.Model -> ModelForm(draft, currentLlm, onSaveModel)
                                Section.Mcp -> McpForm(draft, mcpServers, onSaveMcp, onDeleteMcp)
                                Section.Voice -> VoicePreferences(
                                    draft, voiceSettings, wakeModelState, speechInputAvailable, speechOutputAvailable,
                                    onToggleTts, onToggleContinuous, onToggleBargeIn, onToggleWake,
                                    onSaveAgentName, onToggleWakeVariant, onDownloadWakeModel,
                                )
                                Section.MossLive -> MossLiveForm(
                                    settings = mossSettings,
                                    mossState = mossState,
                                    voices = mossVoices,
                                    loadingVoices = mossLoadingVoices,
                                    voicesError = mossVoicesError,
                                    onModeChange = onMossModeChange,
                                    onSaveConfig = onSaveMossConfig,
                                    onFetchVoices = onFetchMossVoices,
                                    onStartTestSession = onStartMossTestSession,
                                    onStopSession = onStopMossSession,
                                )
                                Section.CarControl -> CarControlForm(
                                    status = controlStatus,
                                    canDrawOverlay = canDrawOverlay,
                                    skydiveHudState = skydiveHudState,
                                    adbHost = adbHost,
                                    adbPort = adbPort,
                                    visionFallback = visionFallback,
                                    onBootstrap = onBootstrapCarControl,
                                    onRefreshStatus = onRefreshCarControlStatus,
                                    onUpdateAdbEndpoint = onUpdateAdbEndpoint,
                                    onToggleVisionFallback = onToggleVisionFallback,
                                    onQuickInspect = onQuickInspectScreen,
                                    onQuickDemo = onQuickSkydiveDemo,
                                    onStopSkydive = onStopSkydive,
                                )
                                Section.General -> {
                                    Preference(
                                        label = stringResource(R.string.theme_label),
                                        current = stringResource(if (darkTheme) R.string.theme_dark else R.string.theme_light),
                                        target = stringResource(if (darkTheme) R.string.theme_light else R.string.theme_dark),
                                        description = stringResource(R.string.theme_switch_description),
                                        tag = "settings_theme",
                                        onToggle = onToggleTheme,
                                    )
                                    Preference(
                                        label = stringResource(R.string.language_label),
                                        current = currentLanguageLabel,
                                        target = targetLanguageLabel,
                                        description = stringResource(R.string.language_switch_description),
                                        tag = "settings_language",
                                        enabled = languageSwitchable,
                                        onToggle = onLanguageToggle,
                                    )
                                    VianRowDivider()
                                    AppUpdates(
                                        appVersionLabel, updateChecking, updateOutcome, installGate, downloadPercent,
                                        installMessageRes, onCheckUpdate, onDownloadAndInstall, onOpenInstallPermissionSettings,
                                        autoCheckEnabled, onAutoCheckChange, manualUpdateFailure, canLaunchInstaller,
                                    )
                                    VianRowDivider()
                                    EngineerEntryRow(onClick = onOpenEngineer)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EngineerEntryRow(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(VianSizing.controlCorner)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VianSizing.touchTarget)
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .border(VianSizing.hairline, colors.outlineVariant, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("settings_engineer")
            .padding(horizontal = VianSpacing.md, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(colors.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_nav_engineer),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = colors.primary,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.xxs),
        ) {
            Text(
                text = stringResource(R.string.action_engineer_mode),
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.engineer_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BrowserIcons.Forward(tint = colors.onSurfaceVariant, size = 20.dp)
    }
}

@Composable
private fun Preference(
    label: String,
    current: String,
    target: String,
    description: String,
    tag: String,
    enabled: Boolean = true,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        VianLanguageSwitch(
            currentLabel = current,
            targetLabel = target,
            description = description,
            onToggle = onToggle,
            modifier = Modifier.weight(2f).testTag(tag),
            enabled = enabled,
            disabledLabel = stringResource(R.string.language_follow_system),
            disabledReason = stringResource(R.string.language_follow_system_reason),
        )
    }
}

@Composable
private fun AppUpdates(
    appVersionLabel: String,
    updateChecking: Boolean,
    updateOutcome: UpdateOutcome?,
    installGate: InstallGate,
    downloadPercent: Int?,
    @StringRes installMessageRes: Int?,
    onCheckUpdate: () -> Unit,
    onDownloadAndInstall: () -> Unit,
    onOpenInstallPermissionSettings: () -> Unit,
    autoCheckEnabled: Boolean?,
    onAutoCheckChange: (Boolean) -> Unit,
    manualUpdateFailure: UpdateFailure?,
    canLaunchInstaller: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val versionValue = appVersionLabel.ifBlank { stringResource(R.string.value_unavailable) }
    val checkButtonLabel = stringResource(if (updateChecking) R.string.update_checking else R.string.update_check)
    val checkEnabled = !updateChecking && downloadPercent == null

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            if (maxWidth >= 520.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(VianSpacing.xxs),
                    ) {
                        Text(
                            text = stringResource(R.string.update_current_version),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        Text(
                            text = versionValue,
                            style = VianDataText.standard,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    VianSecondaryButton(
                        text = checkButtonLabel,
                        onClick = onCheckUpdate,
                        enabled = checkEnabled,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.xxs)) {
                        Text(
                            text = stringResource(R.string.update_current_version),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        Text(
                            text = versionValue,
                            style = VianDataText.standard,
                            color = colors.onSurface,
                        )
                    }
                    VianSecondaryButton(
                        text = checkButtonLabel,
                        onClick = onCheckUpdate,
                        enabled = checkEnabled,
                    )
                }
            }
        }

        if (autoCheckEnabled != null) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(min = VianSizing.touchTarget)
                    .toggleable(value = autoCheckEnabled, role = Role.Switch, onValueChange = onAutoCheckChange)
                    .testTag("settings_auto_check_updates")
                    .padding(vertical = VianSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(VianSpacing.xxs)) {
                    Text(
                        text = stringResource(R.string.update_auto_check),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                    Note(stringResource(R.string.update_auto_check_hint))
                }
                Switch(checked = autoCheckEnabled, onCheckedChange = null)
            }
        }
        val failure = manualUpdateFailure ?: (updateOutcome as? UpdateOutcome.Failed)?.failure
        failure?.let { Note(stringResource(updateFailureRes(it)), VianTheme.statusError) }
        when (val outcome = updateOutcome) {
            null, is UpdateOutcome.Failed -> Unit
            is UpdateOutcome.UpToDate -> if (failure == null) {
                VianStatusBadge(
                    text = stringResource(R.string.update_up_to_date),
                    tone = VianStatusTone.SUCCESS,
                )
            }
            is UpdateOutcome.Available -> {
                val panelShape = RoundedCornerShape(VianSizing.controlCorner)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(panelShape)
                        .background(colors.surfaceContainer)
                        .border(VianSizing.hairline, colors.outlineVariant, panelShape)
                        .padding(VianSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    VianStatusBadge(
                        text = stringResource(R.string.update_available, outcome.manifest.versionName),
                        tone = VianStatusTone.INFO,
                    )
                    Note(stringResource(R.string.update_download_hint, outcome.manifest.apkUrl))
                    when {
                        downloadPercent != null -> Note(
                            stringResource(R.string.update_downloading, downloadPercent),
                            colors.primary,
                        )
                        !canLaunchInstaller -> Note(stringResource(R.string.update_requires_parked), VianTheme.statusWarning)
                        installGate == InstallGate.READY ->
                            VianPrimaryButton(stringResource(R.string.update_install), onDownloadAndInstall, enabled = checkEnabled)
                        installGate == InstallGate.PERMISSION_NEEDED -> {
                            Note(stringResource(R.string.update_gate_permission), VianTheme.statusWarning)
                            VianSecondaryButton(
                                stringResource(R.string.update_gate_open_settings),
                                onOpenInstallPermissionSettings,
                            )
                        }
                        else -> Note(stringResource(R.string.update_gate_no_installer), VianTheme.statusWarning)
                    }
                }
            }
        }
        installMessageRes?.takeUnless { it == R.string.update_requires_parked && !canLaunchInstaller }?.let {
            Note(
                text = stringResource(it),
                color = when (it) {
                    R.string.update_result_installed -> VianTheme.statusSuccess
                    R.string.update_requires_parked -> VianTheme.statusWarning
                    else -> VianTheme.statusError
                },
            )
        }
    }
}

@StringRes
private fun updateFailureRes(failure: UpdateFailure): Int = when (failure) {
    UpdateFailure.NETWORK -> R.string.update_err_network
    UpdateFailure.BAD_MANIFEST -> R.string.update_err_manifest
    UpdateFailure.UNTRUSTED_SOURCE -> R.string.update_err_untrusted
}

@Composable
internal fun Note(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)
}
