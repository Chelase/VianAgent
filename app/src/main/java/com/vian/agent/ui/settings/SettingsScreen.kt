package com.vian.agent.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.core.carplay.CarPlayConnectionState
import com.vian.agent.core.carplay.CarPlayUiSnapshot
import com.vian.agent.core.carplay.ReceiverInstallState
import com.vian.agent.core.control.ControlBackendMode
import com.vian.agent.core.control.ControlBackendStatus
import com.vian.agent.core.control.LocalAdbClient
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.moss.MossSessionPhase
import com.vian.agent.core.moss.MossVoiceItem
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.tools.mcp.McpServerConfig
import com.vian.agent.core.update.InstallGate
import com.vian.agent.core.update.UpdateFailure
import com.vian.agent.core.update.UpdateOutcome
import com.vian.agent.data.store.MossSettingsSnapshot
import com.vian.agent.ui.browser.BrowserIcons
import com.vian.agent.ui.components.CockpitActionButton
import com.vian.agent.ui.components.CockpitButtonStyle
import com.vian.agent.ui.components.CockpitPanel
import com.vian.agent.ui.components.CockpitSegmentedSelector
import com.vian.agent.ui.components.CockpitSurfaceTone
import com.vian.agent.ui.components.CockpitWell
import com.vian.agent.ui.components.UpdateIndicator
import com.vian.agent.ui.components.VianLanguageSwitch
import com.vian.agent.ui.components.VianRowDivider
import com.vian.agent.ui.components.VianStatusBadge
import com.vian.agent.ui.components.VianStatusDot
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.components.cockpitSurface
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

private enum class Section(
    @param:StringRes val label: Int,
    @param:StringRes val eyebrow: Int,
    @param:StringRes val headerTitle: Int,
    @param:StringRes val headerDescription: Int,
) {
    Model(
        label = R.string.settings_section_model,
        eyebrow = R.string.settings_eyebrow_model,
        headerTitle = R.string.settings_header_model,
        headerDescription = R.string.settings_desc_model,
    ),
    MossLive(
        label = R.string.settings_section_moss_live,
        eyebrow = R.string.settings_eyebrow_moss_live,
        headerTitle = R.string.settings_header_moss_live,
        headerDescription = R.string.settings_desc_moss_live,
    ),
    CarControl(
        label = R.string.settings_section_car_control,
        eyebrow = R.string.settings_eyebrow_car_control,
        headerTitle = R.string.settings_header_car_control,
        headerDescription = R.string.settings_desc_car_control,
    ),
    CarPlay(
        label = R.string.settings_section_carplay,
        eyebrow = R.string.settings_eyebrow_carplay,
        headerTitle = R.string.settings_header_carplay,
        headerDescription = R.string.settings_desc_carplay,
    ),
    Mcp(
        label = R.string.settings_section_mcp,
        eyebrow = R.string.settings_eyebrow_mcp,
        headerTitle = R.string.settings_header_mcp,
        headerDescription = R.string.settings_desc_mcp,
    ),
    General(
        label = R.string.settings_general,
        eyebrow = R.string.settings_eyebrow_general,
        headerTitle = R.string.settings_header_general,
        headerDescription = R.string.settings_desc_general,
    ),
}

private data class SectionStatusSummary(
    val text: String,
    val tone: VianStatusTone,
    val showUpdateDot: Boolean = false,
)

/**
 * Mira 蓝白原生座舱主从双栏设置工作台：
 * 宽屏（>=960dp）左侧 340dp 霜蓝导航栏（纯白浮动选中卡 + 亮蓝图标徽章与 4dp 左指示条）+ 右侧结构化多面板工作区；
 * 标签与各分区滚动位置由 SaveableStateHolder 保留，API Key 草稿只留在内存。
 */
@Composable
fun SettingsScreen(
    currentLlm: Triple<String, String, String>?,
    mcpServers: List<McpServerConfig>,
    onSaveModel: (baseUrl: String, model: String, apiKey: String) -> Unit,
    onSaveMcp: (name: String, url: String) -> Unit,
    onDeleteMcp: (name: String) -> Unit,
    darkTheme: Boolean = false,
    currentLanguageLabel: String = stringResource(R.string.language_current),
    targetLanguageLabel: String = stringResource(R.string.language_switch_to),
    languageSwitchable: Boolean = false,
    onLanguageToggle: () -> Unit = {},
    onOpenEngineer: () -> Unit = {},
    onToggleTheme: () -> Unit = {},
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
    draft: SettingsDraft = remember { SettingsDraft() },
    requestedSection: String? = null,
    onRequestedSectionConsumed: () -> Unit = {},
    mossSettings: MossSettingsSnapshot = MossSettingsSnapshot(),
    mossState: MossLiveUiState = MossLiveUiState(),
    mossVoices: List<MossVoiceItem> = emptyList(),
    mossLoadingVoices: Boolean = false,
    mossVoicesError: String? = null,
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
    carPlaySnapshot: CarPlayUiSnapshot = CarPlayUiSnapshot(),
    onLaunchCarPlay: () -> Unit = {},
    onRefreshCarPlay: () -> Unit = {},
    onSelectCarPlayReceiver: (String?) -> Unit = {},
    onSaveCustomCarPlayPackage: (String) -> Unit = {},
    onToggleObserveDiPlayStatus: (Boolean) -> Unit = {},
    onSaveAndStartMossSession: (MossLiveConfig) -> Unit = {
        onSaveMossConfig(it)
        onStartMossTestSession()
    },
    backupBusy: Boolean = false,
    backupStatusMessage: String? = null,
    backupStatusIsError: Boolean = false,
    onRequestExportBackup: (passphrase: String) -> Unit = {},
    onRequestImportBackup: (passphrase: String) -> Unit = {},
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
            "carplay" -> {
                selected = Section.CarPlay
                onRequestedSectionConsumed()
            }
        }
    }

    val scrollPositions = rememberSaveableStateHolder()
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme

    val statusBySection: Map<Section, SectionStatusSummary> = mapOf(
        Section.Model to if (currentLlm != null && currentLlm.second.isNotBlank()) {
            SectionStatusSummary(currentLlm.second, VianStatusTone.SUCCESS)
        } else {
            SectionStatusSummary(stringResource(R.string.settings_status_unconfigured), VianStatusTone.WARNING)
        },
        Section.MossLive to mossLiveSummary(mossState, mossSettings.config.isConfigured),
        Section.CarControl to carControlSummary(controlStatus),
        Section.CarPlay to carPlaySummary(carPlaySnapshot),
        Section.Mcp to if (mcpServers.isEmpty()) {
            SectionStatusSummary(stringResource(R.string.settings_status_mcp_none), VianStatusTone.NEUTRAL)
        } else {
            SectionStatusSummary(
                stringResource(R.string.settings_status_mcp_count, mcpServers.size),
                VianStatusTone.INFO,
            )
        },
        Section.General to SectionStatusSummary(
            text = stringResource(
                if (darkTheme) R.string.settings_theme_cockpit_dark else R.string.settings_theme_cockpit_light,
            ),
            tone = if (updateOutcome is UpdateOutcome.Available) VianStatusTone.WARNING else VianStatusTone.INFO,
            showUpdateDot = updateOutcome is UpdateOutcome.Available,
        ),
    )

    val masterPaneBackground = if (extended.isDark) {
        extended.panelBackground
    } else {
        lerp(colors.background, extended.rail, 0.55f)
    }

    val detailContent: @Composable () -> Unit = {
        val activeSummary = statusBySection.getValue(selected)
        val headerBadgeShape = RoundedCornerShape(13.dp)
        Column(modifier = Modifier.fillMaxSize().background(colors.background)) {
            // 吸顶分区标题栏：44dp 钴蓝图标徽章 + 亮蓝眉标 + 标题描述 + 实时状态徽章
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(extended.panelBackground)
                    .padding(horizontal = 32.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(headerBadgeShape)
                        .background(colors.primaryContainer)
                        .border(VianSizing.hairline, colors.primary.copy(alpha = 0.25f), headerBadgeShape),
                    contentAlignment = Alignment.Center,
                ) {
                    SettingsSectionIcon(
                        section = selected,
                        tint = colors.primary,
                        size = 22.dp,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(selected.eyebrow),
                        style = VianDataText.instrumentLabel,
                        color = colors.primary,
                        maxLines = 1,
                    )
                    Text(
                        text = stringResource(selected.headerTitle),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(selected.headerDescription),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                VianStatusBadge(
                    text = activeSummary.text,
                    tone = activeSummary.tone,
                )
            }
            VianRowDivider()

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                scrollPositions.SaveableStateProvider(selected.name) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 32.dp, vertical = 24.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 1080.dp)
                                .fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            when (selected) {
                                Section.Model -> ModelForm(draft, currentLlm, onSaveModel)
                                Section.MossLive -> MossLiveForm(
                                    settings = mossSettings,
                                    mossState = mossState,
                                    voices = mossVoices,
                                    loadingVoices = mossLoadingVoices,
                                    voicesError = mossVoicesError,
                                    onSaveConfig = onSaveMossConfig,
                                    onFetchVoices = onFetchMossVoices,
                                    onStartTestSession = onStartMossTestSession,
                                    onStopSession = onStopMossSession,
                                    onSaveAndStartTestSession = onSaveAndStartMossSession,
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
                                Section.CarPlay -> CarPlayForm(
                                    snapshot = carPlaySnapshot,
                                    onLaunchCarPlay = onLaunchCarPlay,
                                    onRefreshCarPlay = onRefreshCarPlay,
                                    onSelectReceiver = onSelectCarPlayReceiver,
                                    onSaveCustomPackage = onSaveCustomCarPlayPackage,
                                    onToggleObserveDiPlayStatus = onToggleObserveDiPlayStatus,
                                )
                                Section.Mcp -> McpForm(draft, mcpServers, onSaveMcp, onDeleteMcp)
                                Section.General -> GeneralWorkspace(
                                    darkTheme = darkTheme,
                                    onToggleTheme = onToggleTheme,
                                    currentLanguageLabel = currentLanguageLabel,
                                    targetLanguageLabel = targetLanguageLabel,
                                    languageSwitchable = languageSwitchable,
                                    onLanguageToggle = onLanguageToggle,
                                    appVersionLabel = appVersionLabel,
                                    updateChecking = updateChecking,
                                    updateOutcome = updateOutcome,
                                    installGate = installGate,
                                    downloadPercent = downloadPercent,
                                    installMessageRes = installMessageRes,
                                    onCheckUpdate = onCheckUpdate,
                                    onDownloadAndInstall = onDownloadAndInstall,
                                    onOpenInstallPermissionSettings = onOpenInstallPermissionSettings,
                                    autoCheckEnabled = autoCheckEnabled,
                                    onAutoCheckChange = onAutoCheckChange,
                                    manualUpdateFailure = manualUpdateFailure,
                                    canLaunchInstaller = canLaunchInstaller,
                                    backupBusy = backupBusy,
                                    backupStatusMessage = backupStatusMessage,
                                    backupStatusIsError = backupStatusIsError,
                                    onRequestExportBackup = onRequestExportBackup,
                                    onRequestImportBackup = onRequestImportBackup,
                                    onOpenEngineer = onOpenEngineer,
                                )
                            }
                            Spacer(modifier = Modifier.height(VianSpacing.md))
                        }
                    }
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        if (maxWidth >= 960.dp) {
            Row(modifier = Modifier.fillMaxSize()) {
                // 左侧 340dp Mira 霜蓝主分类控制栏
                Column(
                    modifier = Modifier
                        .width(VianSizing.masterPaneWidth)
                        .fillMaxHeight()
                        .background(masterPaneBackground),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(VianSpacing.xs),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(14.dp)
                                    .height(3.5.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(
                                        Brush.horizontalGradient(listOf(colors.primary, colors.secondary)),
                                    ),
                            )
                            Text(
                                text = stringResource(R.string.settings_eyebrow),
                                style = VianDataText.instrumentLabel,
                                color = colors.primary,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = stringResource(R.string.settings_deck_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    VianRowDivider()

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .selectableGroup()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Section.entries.forEach { section ->
                            val summary = statusBySection.getValue(section)
                            MasterCategoryTile(
                                section = section,
                                selected = section == selected,
                                summary = summary,
                                onClick = { selected = section },
                            )
                        }
                    }
                }

                // 精工垂直发丝分隔线
                Box(
                    modifier = Modifier
                        .width(VianSizing.hairline)
                        .fillMaxHeight()
                        .background(colors.outlineVariant),
                )

                // 右侧详情工作区
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    detailContent()
                }
            }
        } else {
            // 极窄屏紧凑降级：蓝白几何分段栏 + 同款多面板工作区
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(masterPaneBackground)
                        .horizontalScroll(rememberScrollState())
                        .selectableGroup()
                        .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Section.entries.forEach { section ->
                        val active = section == selected
                        val summary = statusBySection.getValue(section)
                        Row(
                            modifier = Modifier
                                .heightIn(min = VianSizing.touchTarget)
                                .then(
                                    if (active) {
                                        Modifier.cockpitSurface(
                                            tone = CockpitSurfaceTone.ELEVATED,
                                            cornerRadius = VianSizing.controlCorner,
                                            borderColorOverride = colors.primary.copy(alpha = 0.42f),
                                        )
                                    } else {
                                        Modifier
                                            .clip(RoundedCornerShape(VianSizing.controlCorner))
                                            .background(Color.Transparent)
                                    },
                                )
                                .selectable(selected = active, role = Role.Tab) { selected = section }
                                .testTag("settings_${section.name.lowercase()}")
                                .padding(horizontal = 18.dp, vertical = VianSpacing.sm),
                            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(section.label),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (active) colors.primary else colors.onSurfaceVariant,
                                maxLines = 1,
                            )
                            if (summary.showUpdateDot) {
                                UpdateIndicator()
                            }
                        }
                    }
                }
                VianRowDivider()
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    detailContent()
                }
            }
        }
    }
}

@Composable
private fun MasterCategoryTile(
    section: Section,
    selected: Boolean,
    summary: SectionStatusSummary,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val tileShape = RoundedCornerShape(16.dp)
    val iconShape = RoundedCornerShape(12.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 84.dp)
            .then(
                if (selected) {
                    Modifier.cockpitSurface(
                        tone = CockpitSurfaceTone.ELEVATED,
                        cornerRadius = 16.dp,
                        borderColorOverride = colors.primary.copy(alpha = 0.36f),
                    )
                } else {
                    Modifier
                        .clip(tileShape)
                        .background(Color.Transparent)
                },
            )
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .testTag("settings_${section.name.lowercase()}"),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(22.dp)
                    .height(52.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(extended.accentGlow.copy(alpha = if (extended.isDark) 0.45f else 0.24f), Color.Transparent),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(4.dp)
                    .height(42.dp)
                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                    .background(colors.primary),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 40dp 圆角方徽章：选中态实心皇家蓝+白图标，未选中态柔和钴蓝底+蓝图标
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(iconShape)
                    .then(
                        if (selected) {
                            Modifier.background(
                                Brush.verticalGradient(
                                    listOf(
                                        colors.primary,
                                        lerp(colors.primary, colors.secondary, 0.20f),
                                    ),
                                ),
                            )
                        } else {
                            Modifier
                                .background(colors.primaryContainer)
                                .border(VianSizing.hairline, colors.primary.copy(alpha = 0.16f), iconShape)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                SettingsSectionIcon(
                    section = section,
                    tint = if (selected) colors.onPrimary else colors.primary,
                    size = 20.dp,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    Text(
                        text = stringResource(section.label),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (selected) colors.primary else colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (summary.showUpdateDot) {
                        UpdateIndicator()
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    VianStatusDot(tone = summary.tone)
                    Text(
                        text = summary.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) colors.onSurfaceVariant else extended.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun GeneralWorkspace(
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    currentLanguageLabel: String,
    targetLanguageLabel: String,
    languageSwitchable: Boolean,
    onLanguageToggle: () -> Unit,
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
    backupBusy: Boolean,
    backupStatusMessage: String?,
    backupStatusIsError: Boolean,
    onRequestExportBackup: (passphrase: String) -> Unit,
    onRequestImportBackup: (passphrase: String) -> Unit,
    onOpenEngineer: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val lightLabel = stringResource(R.string.settings_theme_cockpit_light)
    val darkLabel = stringResource(R.string.settings_theme_cockpit_dark)

    // 面板 1：外观与语言
    CockpitPanel(
        eyebrow = stringResource(R.string.settings_panel_appearance_eyebrow),
        title = stringResource(R.string.settings_panel_appearance_title),
        tone = CockpitSurfaceTone.PANEL,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.lg),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(0.95f),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.xs),
                ) {
                    Text(
                        text = stringResource(R.string.theme_label),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                    Note(stringResource(R.string.settings_theme_hint))
                }
                CockpitSegmentedSelector(
                    options = listOf(false, true),
                    selected = darkTheme,
                    onSelect = { onToggleTheme() },
                    label = { isDarkOption -> if (isDarkOption) darkLabel else lightLabel },
                    modifier = Modifier
                        .weight(1.35f)
                        .testTag("settings_theme"),
                )
            }

            VianRowDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(0.95f),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.xs),
                ) {
                    Text(
                        text = stringResource(R.string.language_label),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                    Note(stringResource(R.string.language_switch_description))
                }
                VianLanguageSwitch(
                    currentLabel = currentLanguageLabel,
                    targetLabel = targetLanguageLabel,
                    description = stringResource(R.string.language_switch_description),
                    onToggle = onLanguageToggle,
                    modifier = Modifier
                        .weight(1.35f)
                        .testTag("settings_language"),
                    enabled = languageSwitchable,
                    disabledLabel = stringResource(R.string.language_follow_system),
                    disabledReason = stringResource(R.string.language_follow_system_reason),
                )
            }
        }
    }

    // 面板 2：应用更新
    CockpitPanel(
        eyebrow = stringResource(R.string.settings_panel_update_eyebrow),
        title = stringResource(R.string.settings_panel_update_title),
        tone = if (updateOutcome is UpdateOutcome.Available) CockpitSurfaceTone.ACCENT else CockpitSurfaceTone.PANEL,
        headerTrailing = {
            when (updateOutcome) {
                is UpdateOutcome.UpToDate -> if (manualUpdateFailure == null) {
                    VianStatusBadge(
                        text = stringResource(R.string.update_up_to_date),
                        tone = VianStatusTone.SUCCESS,
                    )
                }
                is UpdateOutcome.Available -> VianStatusBadge(
                    text = stringResource(R.string.update_available, updateOutcome.manifest.versionName),
                    tone = VianStatusTone.INFO,
                )
                else -> Unit
            }
        },
    ) {
        AppUpdates(
            appVersionLabel = appVersionLabel,
            updateChecking = updateChecking,
            updateOutcome = updateOutcome,
            installGate = installGate,
            downloadPercent = downloadPercent,
            installMessageRes = installMessageRes,
            onCheckUpdate = onCheckUpdate,
            onDownloadAndInstall = onDownloadAndInstall,
            onOpenInstallPermissionSettings = onOpenInstallPermissionSettings,
            autoCheckEnabled = autoCheckEnabled,
            onAutoCheckChange = onAutoCheckChange,
            manualUpdateFailure = manualUpdateFailure,
            canLaunchInstaller = canLaunchInstaller,
        )
    }

    // 面板 3：数据持久与口令加密备份
    EncryptedBackupPanel(
        backupBusy = backupBusy,
        backupStatusMessage = backupStatusMessage,
        backupStatusIsError = backupStatusIsError,
        onRequestExportBackup = onRequestExportBackup,
        onRequestImportBackup = onRequestImportBackup,
    )

    // 面板 4：工程师诊断入口
    CockpitPanel(
        eyebrow = stringResource(R.string.settings_panel_engineer_eyebrow),
        title = stringResource(R.string.settings_panel_engineer_title),
        tone = CockpitSurfaceTone.PANEL,
    ) {
        EngineerEntryRow(onClick = onOpenEngineer)
    }
}

private enum class BackupDialogMode { EXPORT, IMPORT }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EncryptedBackupPanel(
    backupBusy: Boolean,
    backupStatusMessage: String?,
    backupStatusIsError: Boolean,
    onRequestExportBackup: (passphrase: String) -> Unit,
    onRequestImportBackup: (passphrase: String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    var dialogMode by remember { mutableStateOf<BackupDialogMode?>(null) }

    CockpitPanel(
        eyebrow = stringResource(R.string.settings_panel_backup_eyebrow),
        title = stringResource(R.string.settings_panel_backup_title),
        tone = CockpitSurfaceTone.PANEL,
        headerTrailing = {
            if (backupBusy) {
                VianStatusBadge(
                    text = stringResource(R.string.backup_status_busy),
                    tone = VianStatusTone.INFO,
                )
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
        ) {
            CockpitWell(
                modifier = Modifier.fillMaxWidth(),
                borderColor = colors.primary.copy(alpha = 0.24f),
                contentPadding = PaddingValues(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                    verticalAlignment = Alignment.Top,
                ) {
                    val lockBadgeShape = RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(lockBadgeShape)
                            .background(colors.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        BackupLockIcon(tint = colors.primary, size = 19.dp)
                    }
                    Text(
                        text = stringResource(R.string.backup_note_persistence),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                CockpitActionButton(
                    text = stringResource(R.string.backup_action_export),
                    style = CockpitButtonStyle.PRIMARY,
                    enabled = !backupBusy,
                    onClick = { dialogMode = BackupDialogMode.EXPORT },
                    modifier = Modifier.testTag("settings_backup_export"),
                )
                CockpitActionButton(
                    text = stringResource(R.string.backup_action_import),
                    style = CockpitButtonStyle.SECONDARY,
                    enabled = !backupBusy,
                    onClick = { dialogMode = BackupDialogMode.IMPORT },
                    modifier = Modifier.testTag("settings_backup_import"),
                )
            }

            if (!backupBusy && !backupStatusMessage.isNullOrBlank()) {
                val statusTone = if (backupStatusIsError) VianStatusTone.ERROR else VianStatusTone.SUCCESS
                val statusColor = if (backupStatusIsError) extended.statusError else extended.statusSuccess
                CockpitWell(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = statusColor.copy(alpha = 0.45f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        VianStatusDot(tone = statusTone)
                        Text(
                            text = backupStatusMessage,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = statusColor,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    val activeMode = dialogMode
    if (activeMode != null) {
        BackupPassphraseDialog(
            mode = activeMode,
            onDismiss = { dialogMode = null },
            onConfirm = { passphrase ->
                dialogMode = null
                when (activeMode) {
                    BackupDialogMode.EXPORT -> onRequestExportBackup(passphrase)
                    BackupDialogMode.IMPORT -> onRequestImportBackup(passphrase)
                }
            },
        )
    }
}

@Composable
private fun BackupPassphraseDialog(
    mode: BackupDialogMode,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    var passphrase by remember(mode) { mutableStateOf("") }
    var confirmPassphrase by remember(mode) { mutableStateOf("") }
    var showPassphrase by remember(mode) { mutableStateOf(false) }
    var errorRes by remember(mode) { mutableStateOf<Int?>(null) }

    val isExport = mode == BackupDialogMode.EXPORT

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = extended.panelElevated,
        shape = RoundedCornerShape(VianSizing.cardCorner),
        title = {
            Text(
                text = stringResource(
                    if (isExport) R.string.backup_dialog_export_title else R.string.backup_dialog_import_title,
                ),
                style = MaterialTheme.typography.headlineSmall,
                color = colors.onSurface,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
            ) {
                Note(
                    stringResource(
                        if (isExport) R.string.backup_dialog_export_hint else R.string.backup_dialog_import_hint,
                    ),
                )
                CockpitTextField(
                    label = stringResource(R.string.backup_dialog_passphrase_label),
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        errorRes = null
                    },
                    keyboardType = KeyboardType.Password,
                    imeAction = if (isExport) ImeAction.Next else ImeAction.Done,
                    visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                    isError = errorRes != null,
                    trailingIcon = {
                        TextButton(
                            onClick = { showPassphrase = !showPassphrase },
                            modifier = Modifier.heightIn(min = VianSizing.touchTarget),
                        ) {
                            Text(
                                text = stringResource(
                                    if (showPassphrase) R.string.settings_hide_key else R.string.settings_show_key,
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.primary,
                            )
                        }
                    },
                )
                if (isExport) {
                    CockpitTextField(
                        label = stringResource(R.string.backup_dialog_passphrase_confirm_label),
                        value = confirmPassphrase,
                        onValueChange = {
                            confirmPassphrase = it
                            errorRes = null
                        },
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                        isError = errorRes == R.string.backup_dialog_err_mismatch,
                    )
                }
                errorRes?.let { resId ->
                    Note(stringResource(resId), extended.statusError)
                }
            }
        },
        confirmButton = {
            CockpitActionButton(
                text = stringResource(
                    if (isExport) R.string.backup_dialog_export_confirm else R.string.backup_dialog_import_confirm,
                ),
                style = CockpitButtonStyle.PRIMARY,
                onClick = {
                    val trimmed = passphrase.trim()
                    val validationErr = when {
                        trimmed.isEmpty() -> R.string.backup_status_empty_passphrase
                        isExport && trimmed.length < 4 -> R.string.backup_dialog_err_too_short
                        isExport && trimmed != confirmPassphrase.trim() -> R.string.backup_dialog_err_mismatch
                        else -> null
                    }
                    if (validationErr != null) {
                        errorRes = validationErr
                    } else {
                        onConfirm(trimmed)
                    }
                },
            )
        },
        dismissButton = {
            CockpitActionButton(
                text = stringResource(R.string.settings_mcp_cancel),
                style = CockpitButtonStyle.SECONDARY,
                onClick = onDismiss,
            )
        },
    )
}

@Composable
private fun BackupLockIcon(tint: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val s = this.size.minDimension
        val sw = s * 0.105f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round)
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(s * 0.28f, s * 0.12f),
            size = Size(s * 0.44f, s * 0.44f),
            style = stroke,
        )
        drawLine(tint, Offset(s * 0.28f, s * 0.34f), Offset(s * 0.28f, s * 0.46f), sw, StrokeCap.Round)
        drawLine(tint, Offset(s * 0.72f, s * 0.34f), Offset(s * 0.72f, s * 0.46f), sw, StrokeCap.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(s * 0.18f, s * 0.44f),
            size = Size(s * 0.64f, s * 0.44f),
            cornerRadius = CornerRadius(s * 0.12f, s * 0.12f),
            style = stroke,
        )
        drawCircle(color = tint, radius = sw * 0.62f, center = Offset(s * 0.50f, s * 0.66f))
    }
}

@Composable
private fun EngineerEntryRow(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val iconShape = RoundedCornerShape(13.dp)
    val chevronShape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 84.dp)
            .cockpitSurface(
                tone = CockpitSurfaceTone.ELEVATED,
                cornerRadius = VianSizing.controlCorner,
                borderColorOverride = colors.primary.copy(alpha = 0.28f),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("settings_engineer")
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(iconShape)
                .background(colors.primaryContainer)
                .border(VianSizing.hairline, colors.primary.copy(alpha = 0.24f), iconShape),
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
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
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
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(chevronShape)
                .background(colors.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            BrowserIcons.Forward(tint = colors.primary, size = 20.dp)
        }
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
    val extended = VianTheme
    val versionValue = appVersionLabel.ifBlank { stringResource(R.string.value_unavailable) }
    val checkButtonLabel = stringResource(if (updateChecking) R.string.update_checking else R.string.update_check)
    val checkEnabled = !updateChecking && downloadPercent == null

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
    ) {
        CockpitWell(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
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
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.update_current_version).uppercase(),
                                style = VianDataText.instrumentLabel,
                                color = colors.primary,
                            )
                            Text(
                                text = versionValue,
                                style = VianDataText.metricCompact,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        CockpitActionButton(
                            text = checkButtonLabel,
                            style = CockpitButtonStyle.SECONDARY,
                            onClick = onCheckUpdate,
                            enabled = checkEnabled,
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.update_current_version).uppercase(),
                                style = VianDataText.instrumentLabel,
                                color = colors.primary,
                            )
                            Text(
                                text = versionValue,
                                style = VianDataText.metricCompact,
                                color = colors.onSurface,
                            )
                        }
                        CockpitActionButton(
                            text = checkButtonLabel,
                            style = CockpitButtonStyle.SECONDARY,
                            onClick = onCheckUpdate,
                            enabled = checkEnabled,
                        )
                    }
                }
            }
        }

        if (autoCheckEnabled != null) {
            CockpitSwitchRow(
                title = stringResource(R.string.update_auto_check),
                subtitle = stringResource(R.string.update_auto_check_hint),
                checked = autoCheckEnabled,
                onCheckedChange = onAutoCheckChange,
                modifier = Modifier.testTag("settings_auto_check_updates"),
            )
        }

        val failure = manualUpdateFailure ?: (updateOutcome as? UpdateOutcome.Failed)?.failure
        failure?.let { Note(stringResource(updateFailureRes(it)), extended.statusError) }

        if (updateOutcome is UpdateOutcome.Available) {
            CockpitWell(
                modifier = Modifier.fillMaxWidth(),
                borderColor = colors.primary.copy(alpha = 0.45f),
                contentPadding = PaddingValues(VianSpacing.md),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
                    Note(stringResource(R.string.update_download_hint, updateOutcome.manifest.apkUrl))
                    when {
                        downloadPercent != null -> Note(
                            stringResource(R.string.update_downloading, downloadPercent),
                            colors.primary,
                        )
                        !canLaunchInstaller -> Note(
                            stringResource(R.string.update_requires_parked),
                            extended.statusWarning,
                        )
                        installGate == InstallGate.READY -> CockpitActionButton(
                            text = stringResource(R.string.update_install),
                            style = CockpitButtonStyle.PRIMARY,
                            onClick = onDownloadAndInstall,
                            enabled = checkEnabled,
                        )
                        installGate == InstallGate.PERMISSION_NEEDED -> {
                            Note(stringResource(R.string.update_gate_permission), extended.statusWarning)
                            CockpitActionButton(
                                text = stringResource(R.string.update_gate_open_settings),
                                style = CockpitButtonStyle.AMBER,
                                onClick = onOpenInstallPermissionSettings,
                            )
                        }
                        else -> Note(stringResource(R.string.update_gate_no_installer), extended.statusWarning)
                    }
                }
            }
        }

        installMessageRes?.takeUnless { it == R.string.update_requires_parked && !canLaunchInstaller }?.let {
            Note(
                text = stringResource(it),
                color = when (it) {
                    R.string.update_result_installed -> extended.statusSuccess
                    R.string.update_requires_parked -> extended.statusWarning
                    else -> extended.statusError
                },
            )
        }
    }
}

@Composable
private fun mossLiveSummary(state: MossLiveUiState, configured: Boolean): SectionStatusSummary = when {
    state.phase == MossSessionPhase.ERROR -> SectionStatusSummary(
        stringResource(R.string.settings_status_moss_error),
        VianStatusTone.ERROR,
    )
    state.phase == MossSessionPhase.CONNECTING || state.phase == MossSessionPhase.RECONNECTING -> SectionStatusSummary(
        stringResource(R.string.settings_status_moss_connecting),
        VianStatusTone.WARNING,
    )
    state.phase == MossSessionPhase.READY -> SectionStatusSummary(
        stringResource(R.string.settings_status_moss_online),
        VianStatusTone.SUCCESS,
    )
    configured -> SectionStatusSummary(
        stringResource(R.string.settings_status_configured),
        VianStatusTone.INFO,
    )
    else -> SectionStatusSummary(
        stringResource(R.string.settings_status_unconfigured),
        VianStatusTone.NEUTRAL,
    )
}

@Composable
private fun carControlSummary(status: ControlBackendStatus): SectionStatusSummary = when (status.mode) {
    ControlBackendMode.ADB_AND_ACCESSIBILITY -> SectionStatusSummary(
        stringResource(R.string.settings_status_car_ready),
        VianStatusTone.SUCCESS,
    )
    ControlBackendMode.ADB_ONLY -> SectionStatusSummary(
        stringResource(R.string.settings_status_car_adb),
        VianStatusTone.INFO,
    )
    ControlBackendMode.ACCESSIBILITY_ONLY -> SectionStatusSummary(
        stringResource(R.string.settings_status_car_a11y),
        VianStatusTone.WARNING,
    )
    ControlBackendMode.UNAVAILABLE -> SectionStatusSummary(
        stringResource(R.string.settings_status_car_unavailable),
        VianStatusTone.ERROR,
    )
}

@Composable
private fun carPlaySummary(snapshot: CarPlayUiSnapshot): SectionStatusSummary {
    val active = snapshot.activeReceiver
    return when (snapshot.connectionState) {
        CarPlayConnectionState.STREAM_ACTIVE -> SectionStatusSummary(
            stringResource(R.string.settings_status_carplay_streaming),
            VianStatusTone.SUCCESS,
        )
        CarPlayConnectionState.APP_LAUNCHED -> SectionStatusSummary(
            stringResource(R.string.settings_status_carplay_launched),
            VianStatusTone.INFO,
        )
        CarPlayConnectionState.READY -> SectionStatusSummary(
            text = if (active != null) {
                stringResource(R.string.settings_status_carplay_ready, active.spec.displayName)
            } else {
                stringResource(R.string.settings_status_carplay_ready_generic)
            },
            tone = VianStatusTone.INFO,
        )
        CarPlayConnectionState.NO_RECEIVER -> if (active != null && active.state == ReceiverInstallState.DISABLED) {
            SectionStatusSummary(
                stringResource(R.string.settings_status_carplay_disabled, active.spec.displayName),
                VianStatusTone.WARNING,
            )
        } else {
            SectionStatusSummary(
                stringResource(R.string.settings_status_carplay_not_installed),
                VianStatusTone.NEUTRAL,
            )
        }
    }
}

@Composable
private fun SettingsSectionIcon(section: Section, tint: Color, size: Dp) {
    if (section == Section.CarPlay) {
        CarPlayProjectionIcon(tint = tint, size = size)
        return
    }
    Canvas(modifier = Modifier.size(size)) {
        val s = this.size.minDimension
        val sw = s * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round)
        when (section) {
            Section.Model -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(s * 0.24f, s * 0.24f),
                    size = Size(s * 0.52f, s * 0.52f),
                    cornerRadius = CornerRadius(s * 0.12f, s * 0.12f),
                    style = stroke,
                )
                drawCircle(color = tint, radius = s * 0.09f, center = Offset(s * 0.50f, s * 0.50f))
                listOf(0.38f, 0.62f).forEach { p ->
                    drawLine(tint, Offset(s * p, s * 0.08f), Offset(s * p, s * 0.22f), sw, StrokeCap.Round)
                    drawLine(tint, Offset(s * p, s * 0.78f), Offset(s * p, s * 0.92f), sw, StrokeCap.Round)
                    drawLine(tint, Offset(s * 0.08f, s * p), Offset(s * 0.22f, s * p), sw, StrokeCap.Round)
                    drawLine(tint, Offset(s * 0.78f, s * p), Offset(s * 0.92f, s * p), sw, StrokeCap.Round)
                }
            }
            Section.MossLive -> {
                val bars = listOf(0.18f to 0.30f, 0.34f to 0.56f, 0.50f to 0.78f, 0.66f to 0.52f, 0.82f to 0.30f)
                bars.forEach { (xRatio, hRatio) ->
                    val x = s * xRatio
                    val half = s * hRatio * 0.5f
                    drawLine(tint, Offset(x, s * 0.5f - half), Offset(x, s * 0.5f + half), sw, StrokeCap.Round)
                }
            }
            Section.CarControl -> {
                val c = Offset(s * 0.5f, s * 0.5f)
                drawCircle(color = tint, radius = s * 0.30f, center = c, style = stroke)
                drawCircle(color = tint, radius = s * 0.09f, center = c)
                drawLine(tint, Offset(s * 0.5f, s * 0.08f), Offset(s * 0.5f, s * 0.22f), sw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.5f, s * 0.78f), Offset(s * 0.5f, s * 0.92f), sw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.08f, s * 0.5f), Offset(s * 0.22f, s * 0.5f), sw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.78f, s * 0.5f), Offset(s * 0.92f, s * 0.5f), sw, StrokeCap.Round)
            }
            Section.CarPlay -> Unit
            Section.Mcp -> {
                val p1 = Offset(s * 0.24f, s * 0.50f)
                val p2 = Offset(s * 0.74f, s * 0.24f)
                val p3 = Offset(s * 0.74f, s * 0.76f)
                drawLine(tint, p1, p2, sw, StrokeCap.Round)
                drawLine(tint, p1, p3, sw, StrokeCap.Round)
                listOf(p1, p2, p3).forEach { p ->
                    drawCircle(color = tint, radius = s * 0.13f, center = p, style = stroke)
                }
            }
            Section.General -> {
                val rows = listOf(0.26f to 0.34f, 0.50f to 0.66f, 0.74f to 0.42f)
                rows.forEach { (yRatio, knobRatio) ->
                    val y = s * yRatio
                    drawLine(tint, Offset(s * 0.14f, y), Offset(s * 0.86f, y), sw, StrokeCap.Round)
                    drawCircle(color = tint, radius = s * 0.10f, center = Offset(s * knobRatio, y))
                }
            }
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
