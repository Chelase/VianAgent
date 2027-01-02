package com.vian.agent

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.vian.agent.core.backup.BackupFailureReason
import com.vian.agent.core.carplay.CarPlayLaunchFailure
import com.vian.agent.core.carplay.CarPlayLaunchOutcome
import com.vian.agent.core.carplay.CarPlayUiSnapshot
import com.vian.agent.core.control.ControlBackendStatus
import com.vian.agent.core.llm.LlmConfig
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.moss.MossTranscriptRole
import com.vian.agent.core.moss.MossVoiceItem
import com.vian.agent.core.moss.kCuratedMossVoices
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.tools.mcp.McpServerConfig
import com.vian.agent.core.update.InstallGate
import com.vian.agent.core.update.InstallGates
import com.vian.agent.core.update.UpdateOutcome
import com.vian.agent.data.store.BrowserDataStore
import com.vian.agent.data.store.MossSettingsSnapshot
import com.vian.agent.data.store.ThemeStore
import com.vian.agent.i18n.AppLocaleController
import com.vian.agent.i18n.localeStoreFor
import com.vian.agent.runtime.AgentRuntime
import com.vian.agent.runtime.RuntimeStatus
import com.vian.agent.runtime.live.VianLiveHub
import com.vian.agent.service.AgentForegroundService
import com.vian.agent.system.AndroidSystemInfoReader
import com.vian.agent.system.CarUxRestrictionsReader
import com.vian.agent.system.DriveRestriction
import com.vian.agent.system.DriveUxDiagnostics
import com.vian.agent.system.SystemInfoProvider
import com.vian.agent.system.backup.BackupImportOutcome
import com.vian.agent.system.backup.VianConfigBackupManager
import com.vian.agent.system.capture.ScreenCapture
import com.vian.agent.system.moss.MossVoiceCatalogResult
import com.vian.agent.system.update.ApkInstaller
import com.vian.agent.system.update.AppUpdates
import com.vian.agent.system.vehicle.VehicleMotion
import com.vian.agent.ui.browser.BrowserScreen
import com.vian.agent.ui.browser.BrowserViewModel
import com.vian.agent.ui.chat.AskUserDialog
import com.vian.agent.ui.chat.ChatEntry
import com.vian.agent.ui.chat.ChatScreen
import com.vian.agent.ui.chat.ChatTranscript
import com.vian.agent.ui.chat.ToolConfirmDialog
import com.vian.agent.ui.chat.UiAskUserChannel
import com.vian.agent.ui.chat.UiToolConfirmer
import com.vian.agent.ui.components.VianAppShell
import com.vian.agent.ui.components.VianDestination as Destination
import com.vian.agent.ui.engineer.EngineerModeScreen
import com.vian.agent.ui.engineer.VehicleAdaptationCard
import com.vian.agent.ui.home.HomeScreen
import com.vian.agent.ui.settings.SettingsDraft
import com.vian.agent.ui.settings.SettingsScreen
import com.vian.agent.ui.state.rememberVehicleSession
import com.vian.agent.ui.theme.VianAgentTheme
import com.vian.agent.ui.voice.DriveVoiceMask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private lateinit var browserViewModel: BrowserViewModel
    private val uxRestrictions by lazy { CarUxRestrictionsReader(this) }

    /**
     * 行驶受限预览开关（仅测试用）：`adb shell am start -n com.vian.agent/.MainActivity --ez <extra> true`。
     *
     * 存在的理由：真值只能由 VHAL 写速度/分心优化位翻起来，而 user 版镜像把
     * `cmd car_service` 全量屏蔽（"requires non-user build"）且 adbd 不能 root，
     * 于是这套遮罩在交付前没有任何可复现的走查手段。它只影响界面裁剪，不给任何权限或数据。
     */
    private val driveRestrictionPreview by lazy {
        intent.getBooleanExtra(EXTRA_PREVIEW_DRIVE_RESTRICTED, false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 主题在 setContentView 前定死：先选对窗口背景样式，避免启动闪屏错色（design.md §9.3）。
        val themeStore = ThemeStore(this)
        val darkTheme = themeStore.isDarkBlocking()
        setTheme(if (darkTheme) R.style.Theme_VianAgent_Dark else R.style.Theme_VianAgent)
        super.onCreate(savedInstanceState)

        // 首启语言兜底在 VianAgentApplication 完成，此处只负责切换入口。
        val localeController = AppLocaleController(localeStoreFor(this))
        val systemInfoProvider = SystemInfoProvider(AndroidSystemInfoReader(this))
        // 浏览器会话同样挂 ViewModel：重建 Activity 时 WebView 不重复创建、页面不丢
        browserViewModel = ViewModelProvider(this)[BrowserViewModel::class.java]
        uxRestrictions.start()

        setContent {
            VianAgentApp(
                systemInfoProvider = systemInfoProvider,
                browserViewModel = browserViewModel,
                driveRestriction = uxRestrictions.restriction,
                driveDiagnostics = uxRestrictions.diagnostics,
                driveRestrictionPreview = driveRestrictionPreview,
                languageSwitchable = localeController.canSwitch,
                onLanguageToggle = { localeController.toggle() },
                darkTheme = darkTheme,
                onToggleTheme = {
                    lifecycleScope.launch {
                        themeStore.saveDark(!darkTheme)
                        recreate()
                    }
                },
                onRecreateForTheme = { if (!isFinishing && !isDestroyed) recreate() },
                onCapture = {
                    val result = ScreenCapture(this@MainActivity).capture()
                    val message = result.fold(
                        onSuccess = { getString(R.string.capture_saved, it.absolutePath) },
                        onFailure = { getString(R.string.capture_failed, it.message ?: "unknown") },
                    )
                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { (application as VianAgentApplication).updates.onForeground() }
    }

    override fun onPause() {
        if (::browserViewModel.isInitialized) browserViewModel.flushSession()
        super.onPause()
    }

    override fun onStop() {
        if (::browserViewModel.isInitialized) browserViewModel.flushSession()
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::browserViewModel.isInitialized) {
            browserViewModel.onTrimMemory(level)
        }
    }

    override fun onDestroy() {
        uxRestrictions.close()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PREVIEW_DRIVE_RESTRICTED = "com.vian.agent.extra.PREVIEW_DRIVE_RESTRICTED"
    }
}

@Composable
private fun VianAgentApp(
    systemInfoProvider: SystemInfoProvider,
    browserViewModel: BrowserViewModel,
    driveRestriction: StateFlow<DriveRestriction>,
    driveDiagnostics: StateFlow<DriveUxDiagnostics>,
    driveRestrictionPreview: Boolean,
    languageSwitchable: Boolean,
    onLanguageToggle: () -> Unit,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onRecreateForTheme: () -> Unit,
    onCapture: () -> Unit,
) {
    VianAgentTheme(darkTheme = darkTheme) {
        var destination by rememberSaveable { mutableStateOf(Destination.Home) }
        // 从聊天点链接进浏览器时，返回应该回聊天而不是首页——记下来源页
        var returnDestination by rememberSaveable { mutableStateOf<Destination?>(null) }
        // 待加载的 URL：切到浏览器页后由 BrowserScreen 消费
        var pendingUrl by rememberSaveable { mutableStateOf<String?>(null) }
        var pendingUrlNewTab by rememberSaveable { mutableStateOf(false) }
        // 从浏览器 AI 伴读侧边栏带入对话页的提问
        var pendingChatPrompt by rememberSaveable { mutableStateOf<String?>(null) }
        val pageStateHolder = rememberSaveableStateHolder()

        // WebView <input type="file"> 文件选择器回调绑定
        val fileChooserLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            browserViewModel.onFileChooserResult(result.resultCode, result.data)
        }
        DisposableEffect(browserViewModel, fileChooserLauncher) {
            browserViewModel.registerFileChooser { intent ->
                runCatching { fileChooserLauncher.launch(intent) }.isSuccess
            }
            onDispose { browserViewModel.registerFileChooser(null) }
        }
        val settingsDraft = remember { SettingsDraft() }
        val restriction by driveRestriction.collectAsStateWithLifecycle()
        val driveDiagnosticsState by driveDiagnostics.collectAsStateWithLifecycle()
        val vehicle = rememberVehicleSession()
        val motion = vehicle.status.motion
        // 系统限制始终生效。额外保护标准服务停在演示状态、实际车辆已移动的情况。
        val driveRestricted = driveRestrictionPreview || restriction == DriveRestriction.RESTRICTED ||
            motion == VehicleMotion.Moving
        val parkedAndUnrestricted = !driveRestricted && motion == VehicleMotion.Parked
        // 异步操作完成时读取当下状态，不能沿用点击时的驻车判断。
        val stillParked = {
            !driveRestrictionPreview && driveRestriction.value != DriveRestriction.RESTRICTED &&
                vehicle.status.motion == VehicleMotion.Parked
        }
        val systemInfo = remember { systemInfoProvider.collect() }
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current
        val app = context.applicationContext as VianAgentApplication
        val updates = app.updates
        val updateState by updates.state.collectAsStateWithLifecycle()
        val appScope = rememberCoroutineScope()
        val runtime = remember(vehicle) { AgentRuntime(context, vehicle.reader, vehicle.allowlist) }
        val liveHub = remember { VianLiveHub.get(context) }
        val mossSettings by liveHub.mossSettingsStore.settings.collectAsStateWithLifecycle()
        val mossState by liveHub.mossSession.state.collectAsStateWithLifecycle()
        val skydiveHudState by liveHub.skydiveController.hudState.collectAsStateWithLifecycle()
        val controlStatus by liveHub.controlStatus.collectAsStateWithLifecycle()
        val visionFallbackEnabled by liveHub.visionFallbackEnabled.collectAsStateWithLifecycle()
        val carPlaySnapshot by liveHub.carPlaySnapshot.collectAsStateWithLifecycle()
        var requestedSettingsSection by rememberSaveable { mutableStateOf<String?>(null) }
        var pendingMossStart by remember { mutableStateOf(false) }
        var pendingMossConfig by remember { mutableStateOf<MossLiveConfig?>(null) }
        var hasMicPermission by remember {
            mutableStateOf(
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED,
            )
        }
        val mossConfigured = mossSettings.config.isConfigured

        DisposableEffect(lifecycleOwner, context, liveHub) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    hasMicPermission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    appScope.launch { liveHub.refreshCarPlaySnapshot() }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        fun ensureLiveServiceRunning() {
            AgentForegroundService.ensureRunning(context)
        }

        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            hasMicPermission = granted
            val configToStart = pendingMossConfig
            pendingMossConfig = null
            if (granted && pendingMossStart) {
                pendingMossStart = false
                ensureLiveServiceRunning()
                if (configToStart != null) {
                    app.appScope.launch { liveHub.saveMossConfigAndStart(configToStart) }
                } else {
                    liveHub.startMossLive()
                }
            } else {
                pendingMossStart = false
            }
        }

        fun openMossSettings() {
            requestedSettingsSection = "moss_live"
            destination = Destination.Settings
        }

        fun launchCarPlayWithFeedback(openSettingsIfMissing: Boolean) {
            when (val outcome = liveHub.launchCarPlay(driveRestricted = driveRestricted)) {
                is CarPlayLaunchOutcome.Launched -> Unit
                is CarPlayLaunchOutcome.Failed -> {
                    if (openSettingsIfMissing && !driveRestricted &&
                        (outcome.reason == CarPlayLaunchFailure.NO_RECEIVER_SELECTED ||
                            outcome.reason == CarPlayLaunchFailure.NOT_INSTALLED)
                    ) {
                        requestedSettingsSection = "carplay"
                        destination = Destination.Settings
                    } else {
                        val msg = when (outcome.reason) {
                            CarPlayLaunchFailure.NO_RECEIVER_SELECTED ->
                                context.getString(R.string.home_carplay_toast_no_receiver)
                            CarPlayLaunchFailure.NOT_INSTALLED ->
                                context.getString(R.string.home_carplay_toast_not_installed)
                            CarPlayLaunchFailure.DISABLED ->
                                context.getString(R.string.home_carplay_toast_disabled)
                            CarPlayLaunchFailure.NO_LAUNCH_INTENT ->
                                context.getString(R.string.home_carplay_toast_no_launch_intent)
                            CarPlayLaunchFailure.DRIVE_RESTRICTED ->
                                context.getString(R.string.home_carplay_toast_drive_restricted)
                            CarPlayLaunchFailure.SYSTEM_ERROR ->
                                if (outcome.detail.isNotBlank()) {
                                    context.getString(R.string.home_carplay_toast_system_error, outcome.detail)
                                } else {
                                    context.getString(R.string.home_carplay_toast_system_error_generic)
                                }
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        fun startMossLiveWithPermission() {
            if (!mossConfigured) {
                if (!driveRestricted) {
                    openMossSettings()
                } else {
                    Toast.makeText(
                        context,
                        context.getString(R.string.moss_live_not_configured),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                return
            }
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            hasMicPermission = granted
            if (granted) {
                ensureLiveServiceRunning()
                liveHub.startMossLive()
            } else if (!driveRestricted) {
                pendingMossStart = true
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            } else {
                Toast.makeText(
                    context,
                    context.getString(R.string.moss_live_permission_needed),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }

        fun saveAndStartMossSession(config: MossLiveConfig) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            hasMicPermission = granted
            if (granted) {
                ensureLiveServiceRunning()
                app.appScope.launch { liveHub.saveMossConfigAndStart(config) }
            } else if (!driveRestricted) {
                liveHub.saveMossConfigDurable(config)
                pendingMossConfig = config
                pendingMossStart = true
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            } else {
                liveHub.saveMossConfigDurable(config)
                Toast.makeText(
                    context,
                    context.getString(R.string.moss_live_permission_needed),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }

        fun toggleMossVoice() {
            when {
                !mossState.isSessionActive -> startMossLiveWithPermission()
                mossState.isAssistantSpeaking -> liveHub.cancelMossResponse()
                else -> liveHub.stopMossLive()
            }
        }

        // 浏览器导航通道：Agent 请求开页，界面决定怎么呈现。
        // remember 保证对象稳定，闭包读到的 destination 始终是最新值。
        val browserNavigator = remember {
            com.vian.agent.ui.browser.BrowserNavigatorAdapter(
                showForeground = { url ->
                    // 停车：切到浏览器页并加载，用户能看到加载过程
                    if (browserViewModel.engineState.value.initialized &&
                        browserViewModel.engineState.value.unavailableReason == null
                    ) {
                        browserViewModel.navigate(url)
                    } else {
                        pendingUrl = url
                        pendingUrlNewTab = false
                    }
                    returnDestination = Destination.Chat
                    destination = Destination.Browser
                },
                showForegroundNewTab = { url ->
                    // 停车且 Agent 请求开新标签：不覆盖用户当前阅读页
                    if (browserViewModel.engineState.value.initialized &&
                        browserViewModel.engineState.value.unavailableReason == null
                    ) {
                        browserViewModel.navigateInNewTab(url, owner = com.vian.agent.core.web.TabOwner.AGENT)
                    } else {
                        pendingUrl = url
                        pendingUrlNewTab = true
                    }
                    returnDestination = Destination.Chat
                    destination = Destination.Browser
                },
                enqueue = { url ->
                    // 驾驶：不能切页，记下来停车后自动打开
                    browserViewModel.enqueueUrl(url)
                },
            )
        }

        // 通道要早于 refresh() 注入：refresh 会把工具注册进 ToolSystem
        SideEffect {
            runtime.setBrowserNavigator(browserNavigator)
            // 跨应用确认可能发生在起步后。退到后台停止采样时，车况会回到 Unknown。
            liveHub.attachRuntimeHooks(isDriveRestricted = {
                driveRestricted || vehicle.status.motion != VehicleMotion.Parked
            })
        }
        DisposableEffect(liveHub, vehicle) {
            onDispose { liveHub.attachRuntimeHooks(isDriveRestricted = { true }) }
        }

        LaunchedEffect(Unit) {
            liveHub.refreshControlStatus()
            liveHub.refreshCarPlaySnapshot()
        }

        // 只要 Skydive 或 MOSS-Live 进入活动态，自动确保前台服务与玻璃悬浮层运行
        LaunchedEffect(skydiveHudState.phase.isActive, mossState.isSessionActive) {
            if (skydiveHudState.phase.isActive || mossState.isSessionActive) {
                ensureLiveServiceRunning()
            }
        }

        // 行驶中排队的网址：停车后自动打开。
        // 这里只负责切页——真正加载由浏览器页做（那边才有 WebView）。
        // 不在这里取走 queuedUrl，否则浏览器页就拿不到它，页面不会打开。
        val queuedUrl by browserViewModel.queuedUrl.collectAsStateWithLifecycle()
        LaunchedEffect(queuedUrl, parkedAndUnrestricted) {
            if (queuedUrl == null || !parkedAndUnrestricted) return@LaunchedEffect
            returnDestination = Destination.Chat
            destination = Destination.Browser
        }

        Box(modifier = Modifier.fillMaxSize()) {
            val driveMaskUp = driveRestricted && destination != Destination.Home
            // 遮罩覆盖导航和页面；底页保留组合但从无障碍树隐藏。
            Box(modifier = if (driveMaskUp) Modifier.semantics { hideFromAccessibility() } else Modifier) {
                VianAppShell(
                    destination = destination,
                    driveRestricted = driveRestricted,
                    updateAvailable = parkedAndUnrestricted && updateState.outcome is UpdateOutcome.Available,
                    onNavigate = { target ->
                        if (target != destination) {
                            returnDestination = null
                            destination = target
                        }
                    },
                    browserReturn = returnDestination,
                    onCapture = onCapture,
                ) {
                    // 宿主始终在组合中，rail 切页不会取消请求或中断实时会话同步。
                    ChatConsole(
                        runtime = runtime,
                        liveHub = liveHub,
                        hasMicPermission = hasMicPermission,
                        mossConfigured = mossConfigured,
                        mossState = mossState,
                        skydiveHudState = skydiveHudState,
                        visible = destination == Destination.Chat,
                        driveRestricted = driveRestricted,
                        pageStateHolder = pageStateHolder,
                        pendingPrompt = pendingChatPrompt,
                        onPendingPromptConsumed = { pendingChatPrompt = null },
                        onBackClick = { destination = Destination.Home },
                        onOpenSettings = { destination = Destination.Settings },
                        onOpenMossSettings = ::openMossSettings,
                        onVoiceToggle = ::toggleMossVoice,
                        onMossConnect = ::startMossLiveWithPermission,
                        onOpenLink = { url ->
                            // 栈式：记下来源页，返回时回聊天而不是首页
                            returnDestination = Destination.Chat
                            pendingUrl = url
                            pendingUrlNewTab = false
                            destination = Destination.Browser
                        },
                    )
                    if (destination != Destination.Chat) {
                        pageStateHolder.SaveableStateProvider(destination.name) {
                            when (destination) {
                                Destination.Home -> HomeScreen(
                                    systemInfo = systemInfo,
                                    provider = systemInfoProvider,
                                    assistantName = mossSettings.config.personaName,
                                    driveRestricted = driveRestricted,
                                    vehicleStatus = vehicle.status,
                                    onVehiclePermissionClick = vehicle.requestPermissions,
                                    onChatClick = { destination = Destination.Chat },
                                    onVoiceClick = ::toggleMossVoice,
                                    hasMicPermission = hasMicPermission,
                                    mossConfigured = mossConfigured,
                                    mossState = mossState,
                                    skydiveHudState = skydiveHudState,
                                    onMossConnect = ::startMossLiveWithPermission,
                                    onMossDisconnect = { liveHub.stopMossLive() },
                                    onMossToggleMute = { liveHub.toggleMossMute() },
                                    onMossInterrupt = { liveHub.cancelMossResponse() },
                                    onOpenMossSettings = ::openMossSettings,
                                    onOpenCarControlSettings = {
                                        requestedSettingsSection = "car_control"
                                        destination = Destination.Settings
                                    },
                                    onStopSkydive = { liveHub.stopSkydive() },
                                    onConfirmSkydive = { id, approved ->
                                        liveHub.resolveSkydiveConfirmation(id, approved)
                                    },
                                    carPlaySnapshot = carPlaySnapshot,
                                    onCarPlayClick = if (driveRestricted) null else {
                                        { launchCarPlayWithFeedback(openSettingsIfMissing = true) }
                                    },
                                )
                                Destination.Engineer -> EngineerModeScreen(
                                    adaptationCard = {
                                        VehicleAdaptationCard(
                                            reader = vehicle.reader,
                                            canEdit = parkedAndUnrestricted && !skydiveHudState.phase.isActive,
                                            stillAllowed = {
                                                stillParked() && !liveHub.skydiveController.hudState.value.phase.isActive
                                            },
                                        )
                                    },
                                    systemInfo = systemInfo,
                                    driveDiagnostics = driveDiagnosticsState,
                                    vehicleStatus = vehicle.status,
                                    onBackClick = { destination = Destination.Settings },
                                    controlStatus = controlStatus,
                                    canDrawOverlay = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false),
                                    mossState = mossState,
                                    mossConfig = mossSettings.config,
                                    onProbeControl = {
                                        appScope.launch { liveHub.refreshControlStatus() }
                                    },
                                    onBootstrapControl = {
                                        ensureLiveServiceRunning()
                                        appScope.launch {
                                            val result = liveHub.bootstrapCarControl()
                                            val msg = if (result.adbConnected) {
                                                context.getString(
                                                    R.string.car_control_bootstrap_done,
                                                    liveHub.controlStatus.value.label,
                                                )
                                            } else {
                                                context.getString(R.string.car_control_bootstrap_offline)
                                            }
                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        }
                                    },
                                )
                                Destination.Browser -> BrowserScreen(
                                    viewModel = browserViewModel,
                                    initialUrl = pendingUrl,
                                    initialUrlNewTab = pendingUrlNewTab,
                                    onUrlConsumed = {
                                        pendingUrl = null
                                        pendingUrlNewTab = false
                                    },
                                    showReturnToChat = returnDestination == Destination.Chat,
                                    driveRestricted = !parkedAndUnrestricted,
                                    onCapture = onCapture,
                                    onAskAiAboutPage = { prompt ->
                                        pendingChatPrompt = prompt
                                        returnDestination = null
                                        destination = Destination.Chat
                                    },
                                    onBackClick = {
                                        // 栈式返回：从聊天进来的回聊天，其他来源回首页
                                        val back = returnDestination ?: Destination.Home
                                        returnDestination = null
                                        destination = back
                                    },
                                )
                                Destination.Settings -> SettingsHost(
                                    draft = settingsDraft,
                                    updates = updates,
                                    parkedAndUnrestricted = parkedAndUnrestricted,
                                    stillParked = stillParked,
                                    runtime = runtime,
                                    liveHub = liveHub,
                                    mossSettings = mossSettings,
                                    mossState = mossState,
                                    skydiveHudState = skydiveHudState,
                                    controlStatus = controlStatus,
                                    visionFallback = visionFallbackEnabled,
                                    carPlaySnapshot = carPlaySnapshot,
                                    onLaunchCarPlay = { launchCarPlayWithFeedback(openSettingsIfMissing = false) },
                                    requestedSection = requestedSettingsSection,
                                    onRequestedSectionConsumed = { requestedSettingsSection = null },
                                    onStartMossLive = ::startMossLiveWithPermission,
                                    onSaveAndStartMossSession = ::saveAndStartMossSession,
                                    onEnsureLiveService = ::ensureLiveServiceRunning,
                                    onBeforeInstall = { browserViewModel.flushSession() },
                                    browserDataStore = browserViewModel.dataStore,
                                    darkTheme = darkTheme,
                                    onToggleTheme = onToggleTheme,
                                    onRecreateForTheme = onRecreateForTheme,
                                    languageSwitchable = languageSwitchable,
                                    onLanguageToggle = onLanguageToggle,
                                    onOpenEngineer = { if (!driveRestricted) destination = Destination.Engineer },
                                )
                                Destination.Chat -> Unit
                            }
                        }
                    }
                }
            }
            if (driveMaskUp) {
                DriveVoiceMask(
                    mossState = mossState,
                    mossConfigured = mossConfigured,
                    hasMicPermission = hasMicPermission,
                    onMicClick = ::toggleMossVoice,
                    onBackHome = { destination = Destination.Home },
                )
            }
        }
    }
}

/**
 * 控制台宿主：持有文本对话状态并将 AgentRuntime 事件与 MOSS-Live 实时转写统一折叠到对话流中。
 */
@Composable
private fun ChatConsole(
    runtime: AgentRuntime,
    liveHub: VianLiveHub,
    hasMicPermission: Boolean,
    mossConfigured: Boolean,
    mossState: MossLiveUiState,
    skydiveHudState: SkydiveHudState,
    visible: Boolean,
    driveRestricted: Boolean,
    pageStateHolder: SaveableStateHolder,
    pendingPrompt: String?,
    onPendingPromptConsumed: () -> Unit,
    onBackClick: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMossSettings: () -> Unit,
    onVoiceToggle: () -> Unit,
    onMossConnect: () -> Unit,
    onOpenLink: (String) -> Unit,
) {
    val entries = remember { mutableStateListOf<ChatEntry>() }
    val syncedMossIds = remember { mutableMapOf<String, Int>() }
    var status by remember { mutableStateOf(RuntimeStatus.EMPTY) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val confirmer = remember { UiToolConfirmer() }
    val pendingConfirm by confirmer.pending.collectAsStateWithLifecycle()
    val askChannel = remember { UiAskUserChannel() }
    val pendingQuestion by askChannel.pending.collectAsStateWithLifecycle()

    fun submit(query: String) {
        if (busy) return
        scope.launch {
            busy = true
            ChatTranscript.startTurn(entries, query, runtime.matchedSkill(query)?.name)
            try {
                runtime.send(query).collect { event ->
                    ChatTranscript.apply(entries, event)
                }
            } catch (_: Exception) {
                // 错误已由 AgentRuntime 事件流折叠进 entries
            } finally {
                busy = false
                status = runtime.status()
            }
        }
    }

    // 挂载 MOSS-Live 界面指令处理器（go_home / open_settings / new_session）
    LaunchedEffect(liveHub, runtime) {
        liveHub.attachRuntimeHooks(
            uiCommandHandler = { cmd ->
                withContext(Dispatchers.Main) {
                    when (cmd) {
                        "go_home" -> {
                            onBackClick()
                            "已返回首页"
                        }
                        "open_settings" -> {
                            onOpenSettings()
                            "已打开设置页"
                        }
                        "new_session" -> {
                            if (!busy) {
                                entries.clear()
                                syncedMossIds.clear()
                                runtime.resetSession()
                                "已清空对话并开启新会话"
                            } else {
                                "当前任务执行中，暂不能清空会话"
                            }
                        }
                        else -> "未知界面指令：$cmd"
                    }
                }
            },
        )
    }

    // 同步 MOSS-Live 最终字幕到统一对话流，文本对话与实时语音共享一份历史
    LaunchedEffect(mossState.transcripts) {
        mossState.transcripts.forEach { item ->
            if (!item.isFinal || item.text.isBlank()) return@forEach
            val entry = when (item.role) {
                MossTranscriptRole.USER -> ChatEntry.User(item.text)
                MossTranscriptRole.ASSISTANT -> ChatEntry.Assistant(item.text)
                MossTranscriptRole.SYSTEM -> ChatEntry.Note(item.text)
            }
            val existingIdx = syncedMossIds[item.id]
            if (existingIdx == null) {
                syncedMossIds[item.id] = entries.size
                entries += entry
            } else if (existingIdx in entries.indices && entries[existingIdx] != entry) {
                entries[existingIdx] = entry
            }
        }
    }

    LaunchedEffect(visible, driveRestricted) {
        runtime.setToolApproval(confirmer) { driveRestricted }
        runtime.setAskUserChannel(askChannel)
        if (visible) {
            runtime.refresh()
            status = runtime.status()
        }
    }

    // 来自浏览器 AI 伴读侧边栏的提问：切入对话页后自动刷新运行时并提交
    LaunchedEffect(pendingPrompt, visible, busy) {
        val prompt = pendingPrompt ?: return@LaunchedEffect
        if (!visible || busy) return@LaunchedEffect
        onPendingPromptConsumed()
        runtime.refresh()
        status = runtime.status()
        submit(prompt)
    }

    // 停车时发出的授权/询问请求可能恰好遇到驾驶状态变化，弹窗不能盖过语音遮罩。
    LaunchedEffect(driveRestricted, pendingConfirm, pendingQuestion) {
        if (driveRestricted) {
            if (pendingConfirm != null) confirmer.respond(false)
            if (pendingQuestion != null) askChannel.dismiss()
        }
    }

    if (visible) {
        pageStateHolder.SaveableStateProvider(Destination.Chat.name) {
            ChatScreen(
                entries = entries,
                status = status,
                busy = busy,
                onOpenSettings = onOpenSettings,
                onSend = { query -> submit(query) },
                onVoiceToggle = onVoiceToggle,
                onOpenLink = onOpenLink,
                onClearSession = {
                    if (!busy) {
                        entries.clear()
                        syncedMossIds.clear()
                        runtime.resetSession()
                    }
                },
                hasMicPermission = hasMicPermission,
                mossState = mossState,
                mossConfigured = mossConfigured,
                onMossConnect = onMossConnect,
                onMossDisconnect = { liveHub.stopMossLive() },
                onMossToggleMute = { liveHub.toggleMossMute() },
                onMossInterrupt = { liveHub.cancelMossResponse() },
                onOpenMossSettings = onOpenMossSettings,
                skydiveHudState = skydiveHudState,
                onStopSkydive = { liveHub.stopSkydive() },
                onConfirmSkydive = { id, approved ->
                    liveHub.resolveSkydiveConfirmation(id, approved)
                },
                onSteerSkydive = { instruction -> liveHub.steerSkydive(instruction) },
            )
            // 驾驶态不弹这个框（遮罩盖住）；非驾驶态弹窗点选。
            if (!driveRestricted) {
                pendingConfirm?.let { pending ->
                    ToolConfirmDialog(
                        pending = pending,
                        onAllow = { confirmer.respond(true) },
                        onDeny = { confirmer.respond(false) },
                    )
                }
                pendingQuestion?.let { pending ->
                    AskUserDialog(
                        pending = pending,
                        onAnswer = { askChannel.respond(it) },
                        onDismiss = { askChannel.dismiss() },
                    )
                }
            }
        }
    }
}

/** 设置宿主：读写外观、模型、MCP、MOSS-Live 与车机控制。 */
@Composable
private fun SettingsHost(
    draft: SettingsDraft,
    updates: AppUpdates,
    parkedAndUnrestricted: Boolean,
    stillParked: () -> Boolean,
    runtime: AgentRuntime,
    liveHub: VianLiveHub,
    mossSettings: MossSettingsSnapshot,
    mossState: MossLiveUiState,
    skydiveHudState: SkydiveHudState,
    controlStatus: ControlBackendStatus,
    visionFallback: Boolean,
    carPlaySnapshot: CarPlayUiSnapshot,
    onLaunchCarPlay: () -> Unit,
    requestedSection: String?,
    onRequestedSectionConsumed: () -> Unit,
    onStartMossLive: () -> Unit,
    onSaveAndStartMossSession: (MossLiveConfig) -> Unit,
    onEnsureLiveService: () -> Unit,
    onBeforeInstall: () -> Unit,
    browserDataStore: BrowserDataStore,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onRecreateForTheme: () -> Unit,
    languageSwitchable: Boolean,
    onLanguageToggle: () -> Unit,
    onOpenEngineer: () -> Unit,
) {
    var current by remember { mutableStateOf<LlmConfig?>(null) }
    var servers by remember { mutableStateOf<List<McpServerConfig>>(emptyList()) }
    var mossVoices by remember { mutableStateOf<List<MossVoiceItem>>(kCuratedMossVoices) }
    var mossLoadingVoices by remember { mutableStateOf(false) }
    var mossVoicesError by remember { mutableStateOf<String?>(null) }
    var backupBusy by remember { mutableStateOf(false) }
    var backupStatusMessage by remember { mutableStateOf<String?>(null) }
    var backupStatusIsError by remember { mutableStateOf(false) }
    var pendingExportPassphrase by remember { mutableStateOf<String?>(null) }
    var pendingImportPassphrase by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val app = context.applicationContext as VianAgentApplication
    val adbEndpoint by liveHub.adbEndpoint.collectAsStateWithLifecycle()
    var canDrawOverlay by remember {
        mutableStateOf(runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false))
    }
    val appVersion = updates.version
    val updateState by updates.state.collectAsStateWithLifecycle()
    var downloading by remember { mutableStateOf<UpdateOutcome.Available?>(null) }
    val installer = remember { ApkInstaller(context) }
    var installGate by remember {
        mutableStateOf(InstallGates.decide(installer.canRequestInstalls(), installer.installerPresent()))
    }
    var downloadPercent by remember { mutableStateOf<Int?>(null) }
    var installMessageRes by remember { mutableStateOf<Int?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    fun canInstallNow() = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && stillParked()

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(VianConfigBackupManager.MIME_TYPE),
    ) { uri ->
        val pass = pendingExportPassphrase
        pendingExportPassphrase = null
        if (uri == null || pass.isNullOrEmpty()) return@rememberLauncherForActivityResult
        backupBusy = true
        backupStatusMessage = null
        app.appScope.launch {
            val result = app.configBackup.exportEncrypted(pass, browserDataStore).fold(
                onSuccess = { bytes -> app.configBackup.writeToUri(uri, bytes) },
                onFailure = { err -> Result.failure(err) },
            )
            withContext(Dispatchers.Main) {
                backupBusy = false
                result.fold(
                    onSuccess = {
                        backupStatusIsError = false
                        backupStatusMessage = context.getString(R.string.backup_status_export_done)
                    },
                    onFailure = { err ->
                        backupStatusIsError = true
                        backupStatusMessage = context.getString(
                            R.string.backup_status_export_failed,
                            err.message ?: err.javaClass.simpleName,
                        )
                    },
                )
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val pass = pendingImportPassphrase
        pendingImportPassphrase = null
        if (uri == null || pass.isNullOrEmpty()) return@rememberLauncherForActivityResult
        backupBusy = true
        backupStatusMessage = null
        app.appScope.launch {
            val readResult = app.configBackup.readFromUri(uri)
            val readBytes = readResult.getOrNull()
            if (readBytes == null) {
                val err = readResult.exceptionOrNull()
                withContext(Dispatchers.Main) {
                    backupBusy = false
                    backupStatusIsError = true
                    backupStatusMessage = context.getString(
                        R.string.backup_status_io_failed,
                        err?.message ?: err?.javaClass?.simpleName ?: "IO",
                    )
                }
                return@launch
            }
            when (val outcome = app.configBackup.importEncrypted(readBytes, pass, browserDataStore)) {
                is BackupImportOutcome.Success -> {
                    runtime.refresh()
                    val updatedLlm = runtime.llmConfig()
                    val updatedServers = runtime.mcpServers()
                    liveHub.reloadFromStores()
                    withContext(Dispatchers.Main) {
                        current = updatedLlm
                        servers = updatedServers
                        draft.baseUrl = ""
                        draft.model = ""
                        draft.apiKey = ""
                        draft.mcpName = ""
                        draft.mcpUrl = ""
                        draft.modelDraftEdited = false
                        backupBusy = false
                        backupStatusIsError = false
                        backupStatusMessage = context.getString(
                            R.string.backup_status_import_done,
                            outcome.summary.totalSectionsRestored,
                        )
                        if (outcome.summary.themeChanged) {
                            onRecreateForTheme()
                        }
                    }
                }
                is BackupImportOutcome.Failure -> {
                    val msg = when (outcome.reason) {
                        BackupFailureReason.WRONG_PASSPHRASE ->
                            context.getString(R.string.backup_status_wrong_passphrase)
                        BackupFailureReason.CORRUPT_FILE ->
                            context.getString(R.string.backup_status_corrupt_file)
                        BackupFailureReason.UNSUPPORTED_VERSION ->
                            context.getString(R.string.backup_status_unsupported_version)
                        BackupFailureReason.EMPTY_PASSPHRASE ->
                            context.getString(R.string.backup_status_empty_passphrase)
                    }
                    withContext(Dispatchers.Main) {
                        backupBusy = false
                        backupStatusIsError = true
                        backupStatusMessage = msg
                    }
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        // 从系统授权页（安装/悬浮窗/无障碍）回来时重探一次，否则状态会一直停在旧值
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                installGate = InstallGates.decide(installer.canRequestInstalls(), installer.installerPresent())
                canDrawOverlay = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
                scope.launch { liveHub.refreshControlStatus() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        current = runtime.llmConfig()
        servers = runtime.mcpServers()
        liveHub.refreshControlStatus()
    }

    SettingsScreen(
        draft = draft,
        currentLlm = current?.let { Triple(it.baseUrl, it.model, it.apiKey) },
        mcpServers = servers,
        darkTheme = darkTheme,
        onToggleTheme = onToggleTheme,
        appVersionLabel = appVersion.versionName + " (" + appVersion.versionCode + ")",
        updateChecking = updateState.checking,
        updateOutcome = downloading ?: updateState.outcome,
        autoCheckEnabled = updateState.autoCheckEnabled,
        onAutoCheckChange = { enabled -> lifecycleOwner.lifecycleScope.launch { updates.setEnabled(enabled) } },
        manualUpdateFailure = updateState.manualFailure,
        canLaunchInstaller = parkedAndUnrestricted,
        installGate = installGate,
        downloadPercent = downloadPercent,
        installMessageRes = installMessageRes,
        onCheckUpdate = {
            installMessageRes = null
            lifecycleOwner.lifecycleScope.launch { updates.checkManually() }
        },
        onDownloadAndInstall = {
            val offer = updateState.outcome as? UpdateOutcome.Available ?: return@SettingsScreen
            val latest = updates.state.value
            if (!canInstallNow() || downloading != null || latest.checking || latest.outcome != offer) return@SettingsScreen
            val manifest = offer.manifest
            downloading = offer
            downloadPercent = 0
            scope.launch {
                installMessageRes = null
                val outcome = installer.download(manifest.apkUrl, manifest.sha256) { percent ->
                    launch(Dispatchers.Main) { downloadPercent = percent }
                }
                downloadPercent = null
                downloading = null
                installMessageRes = when (outcome.result) {
                    ApkInstaller.DownloadResult.DOWNLOADED -> {
                        installGate = InstallGates.decide(installer.canRequestInstalls(), installer.installerPresent())
                        when {
                            !canInstallNow() -> R.string.update_requires_parked
                            updates.state.value.outcome != offer || installGate != InstallGate.READY -> null
                            outcome.file?.let { file ->
                                onBeforeInstall()
                                installer.launchInstall(file)
                            } == true -> R.string.update_result_installed
                            else -> R.string.update_gate_no_installer
                        }
                    }

                    ApkInstaller.DownloadResult.CHECKSUM_MISMATCH -> R.string.update_result_checksum_failed
                    ApkInstaller.DownloadResult.UNTRUSTED_URL -> R.string.update_result_untrusted
                    else -> R.string.update_result_network
                }
            }
        },
        onOpenInstallPermissionSettings = { if (canInstallNow()) installer.openInstallPermissionSettings() },
        currentLanguageLabel = stringResource(R.string.language_current),
        targetLanguageLabel = stringResource(R.string.language_switch_to),
        languageSwitchable = languageSwitchable,
        onLanguageToggle = onLanguageToggle,
        onOpenEngineer = onOpenEngineer,
        onSaveModel = { baseUrl, model, apiKey ->
            app.appScope.launch {
                runtime.saveLlmConfig(baseUrl, model, apiKey)
                val updated = runtime.llmConfig()
                withContext(Dispatchers.Main) { current = updated }
            }
        },
        onSaveMcp = { name, url ->
            app.appScope.launch {
                runtime.saveMcpServer(name, url)
                runtime.refresh()
                val updated = runtime.mcpServers()
                withContext(Dispatchers.Main) { servers = updated }
            }
        },
        onDeleteMcp = { name ->
            app.appScope.launch {
                runtime.deleteMcpServer(name)
                runtime.refresh()
                val updated = runtime.mcpServers()
                withContext(Dispatchers.Main) { servers = updated }
            }
        },
        requestedSection = requestedSection,
        onRequestedSectionConsumed = onRequestedSectionConsumed,
        mossSettings = mossSettings,
        mossState = mossState,
        mossVoices = mossVoices,
        mossLoadingVoices = mossLoadingVoices,
        mossVoicesError = mossVoicesError,
        onSaveMossConfig = { config -> liveHub.saveMossConfigDurable(config) },
        onSaveAndStartMossSession = onSaveAndStartMossSession,
        onFetchMossVoices = { apiKey, voicesUrl ->
            if (!mossLoadingVoices) {
                mossLoadingVoices = true
                mossVoicesError = null
                scope.launch {
                    when (val result = liveHub.mossVoiceCatalog.fetchPage(apiKey, voicesUrl)) {
                        is MossVoiceCatalogResult.Success -> {
                            mossVoices = result.voices.ifEmpty { kCuratedMossVoices }
                            mossVoicesError = null
                        }
                        is MossVoiceCatalogResult.Failure -> {
                            mossVoicesError = result.message
                        }
                    }
                    mossLoadingVoices = false
                }
            }
        },
        onStartMossTestSession = onStartMossLive,
        onStopMossSession = { liveHub.stopMossLive() },
        controlStatus = controlStatus,
        canDrawOverlay = canDrawOverlay,
        skydiveHudState = skydiveHudState,
        adbHost = adbEndpoint.first,
        adbPort = adbEndpoint.second,
        visionFallback = visionFallback,
        onBootstrapCarControl = {
            onEnsureLiveService()
            scope.launch {
                val result = liveHub.bootstrapCarControl()
                canDrawOverlay = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
                val msg = if (result.adbConnected) {
                    context.getString(R.string.car_control_bootstrap_done, liveHub.controlStatus.value.label)
                } else {
                    context.getString(R.string.car_control_bootstrap_offline)
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        },
        onRefreshCarControlStatus = {
            scope.launch {
                liveHub.refreshControlStatus()
                canDrawOverlay = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
            }
        },
        onUpdateAdbEndpoint = { host, port ->
            app.appScope.launch { liveHub.updateAdbEndpoint(host, port) }
        },
        onToggleVisionFallback = { enabled ->
            liveHub.setVisionFallbackEnabled(enabled)
        },
        onQuickInspectScreen = {
            scope.launch {
                val inspection = liveHub.carControlBackend.inspectScreen(
                    includeScreenshot = false,
                    drawSom = false,
                )
                val snap = inspection.snapshot
                val msg = if (snap.nodes.isNotEmpty() || snap.topPackage.isNotBlank()) {
                    context.getString(
                        R.string.car_control_inspect_toast,
                        snap.topPackage.ifBlank { "-" },
                        snap.nodes.size,
                    )
                } else {
                    context.getString(R.string.car_control_inspect_empty, inspection.backendMode.name)
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        },
        onQuickSkydiveDemo = { goal ->
            onEnsureLiveService()
            liveHub.startSkydive(goal)
        },
        onStopSkydive = { liveHub.stopSkydive() },
        carPlaySnapshot = carPlaySnapshot,
        onLaunchCarPlay = onLaunchCarPlay,
        onRefreshCarPlay = { scope.launch { liveHub.refreshCarPlaySnapshot() } },
        onSelectCarPlayReceiver = { pkg -> app.appScope.launch { liveHub.selectCarPlayReceiver(pkg) } },
        onSaveCustomCarPlayPackage = { pkg -> app.appScope.launch { liveHub.saveCustomCarPlayPackage(pkg) } },
        onToggleObserveDiPlayStatus = { enabled -> app.appScope.launch { liveHub.setObserveDiPlayStatus(enabled) } },
        backupBusy = backupBusy,
        backupStatusMessage = backupStatusMessage,
        backupStatusIsError = backupStatusIsError,
        onRequestExportBackup = { pass ->
            pendingExportPassphrase = pass
            runCatching { exportLauncher.launch(app.configBackup.suggestedFileName()) }.onFailure { err ->
                pendingExportPassphrase = null
                backupStatusIsError = true
                backupStatusMessage = context.getString(
                    R.string.backup_status_export_failed,
                    err.message ?: err.javaClass.simpleName,
                )
            }
        },
        onRequestImportBackup = { pass ->
            pendingImportPassphrase = pass
            runCatching { importLauncher.launch(arrayOf("*/*")) }.onFailure { err ->
                pendingImportPassphrase = null
                backupStatusIsError = true
                backupStatusMessage = context.getString(
                    R.string.backup_status_io_failed,
                    err.message ?: err.javaClass.simpleName,
                )
            }
        },
    )
}
