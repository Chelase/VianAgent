package com.vian.agent

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.Manifest
import android.content.Intent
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vian.agent.runtime.AgentRuntime
import com.vian.agent.runtime.RuntimeStatus
import com.vian.agent.runtime.live.VianLiveHub
import com.vian.agent.core.control.ControlBackendStatus
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.moss.MossSessionPhase
import com.vian.agent.core.moss.MossTranscriptRole
import com.vian.agent.core.moss.MossVoiceItem
import com.vian.agent.core.moss.VoiceEngineMode
import com.vian.agent.core.moss.kCuratedMossVoices
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.tools.AskUserAnswer
import com.vian.agent.data.store.MossSettingsSnapshot
import com.vian.agent.system.moss.MossVoiceCatalogResult
import com.vian.agent.ui.chat.AskUserDialog
import com.vian.agent.ui.chat.ChatEntry
import com.vian.agent.ui.chat.ChatScreen
import com.vian.agent.ui.chat.ChatTranscript
import com.vian.agent.ui.chat.PendingQuestion
import com.vian.agent.ui.chat.ToolConfirmDialog
import com.vian.agent.ui.chat.UiAskUserChannel
import com.vian.agent.ui.chat.UiToolConfirmer
import com.vian.agent.ui.settings.SettingsDraft
import com.vian.agent.ui.settings.SettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import com.vian.agent.core.engine.AgentEvent
import com.vian.agent.core.llm.LlmConfig
import com.vian.agent.core.tools.mcp.McpServerConfig
import com.vian.agent.core.update.InstallGate
import com.vian.agent.core.update.InstallGates
import com.vian.agent.core.update.UpdateOutcome
import com.vian.agent.core.voice.VoiceCommand
import com.vian.agent.core.voice.WakeWordGate
import com.vian.agent.core.voice.WakeWordPhrases
import com.vian.agent.data.store.ThemeStore
import com.vian.agent.data.store.VoiceSettingsStore
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.vian.agent.i18n.AppLocaleController
import com.vian.agent.i18n.localeStoreFor
import com.vian.agent.service.AgentWakeWatcher
import com.vian.agent.system.AndroidSystemInfoReader
import com.vian.agent.system.CarUxRestrictionsReader
import com.vian.agent.system.DriveRestriction
import com.vian.agent.system.DriveUxDiagnostics
import com.vian.agent.system.SystemInfoProvider
import com.vian.agent.system.vehicle.VehicleMotion
import com.vian.agent.ui.state.rememberVehicleSession
import com.vian.agent.system.capture.ScreenCapture
import com.vian.agent.system.update.ApkInstaller
import com.vian.agent.system.update.AppUpdates
import com.vian.agent.system.voice.AndroidSpeechSynthesizer
import com.vian.agent.system.voice.AndroidSpeechTranscriber
import com.vian.agent.system.voice.AndroidVoiceFocus
import com.vian.agent.system.voice.WakeModelInstaller
import com.vian.agent.system.voice.WakeModelState
import com.vian.agent.ui.browser.BrowserScreen
import com.vian.agent.ui.browser.BrowserViewModel
import com.vian.agent.ui.engineer.EngineerModeScreen
import com.vian.agent.ui.engineer.VehicleAdaptationCard
import com.vian.agent.ui.components.VianAppShell
import com.vian.agent.ui.components.VianDestination as Destination
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.SaveableStateHolder
import com.vian.agent.ui.home.HomeScreen
import com.vian.agent.ui.theme.VianAgentTheme
import com.vian.agent.ui.voice.DriveVoiceMask
import com.vian.agent.ui.voice.VoiceController
import com.vian.agent.ui.voice.VoicePhase
import com.vian.agent.ui.voice.VoiceUiState
import com.vian.agent.ui.voice.voiceVocabularyFrom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class MainActivity : ComponentActivity() {

    private lateinit var voiceController: VoiceController
    private lateinit var voiceSettingsStore: VoiceSettingsStore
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

    /** 唤醒请求：Intent 拉起（Activity 不在栈上）与进程内事件（Activity 活着）两条路都汇到这里。 */
    private val wakeRequested = MutableStateFlow(false)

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

        voiceSettingsStore = VoiceSettingsStore(this)
        // 识别器与 TTS 都绑定主线程与 Activity 生命周期，随 Activity 创建/释放
        voiceController = VoiceController(
            transcriber = AndroidSpeechTranscriber(this),
            synthesizer = AndroidSpeechSynthesizer(this),
            focus = AndroidVoiceFocus(this),
            vocabulary = voiceVocabularyFrom(this),
            settings = voiceSettingsStore.settings,
            scope = lifecycleScope,
            hasPermission = {
                ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
            },
        )
        uxRestrictions.start()
        takeWakeFromIntent(intent)

        setContent {
            VianAgentApp(
                systemInfoProvider = systemInfoProvider,
                browserViewModel = browserViewModel,
                voiceController = voiceController,
                voiceSettingsStore = voiceSettingsStore,
                driveRestriction = uxRestrictions.restriction,
                driveDiagnostics = uxRestrictions.diagnostics,
                driveRestrictionPreview = driveRestrictionPreview,
                wakeRequested = wakeRequested,
                onWakeHandled = { wakeRequested.value = false },
                languageSwitchable = localeController.canSwitch,
                onLanguageToggle = { localeController.toggle() },
                darkTheme = darkTheme,
                onToggleTheme = {
                    lifecycleScope.launch {
                        themeStore.saveDark(!darkTheme)
                        recreate()
                    }
                },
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeWakeFromIntent(intent)
    }

    private fun takeWakeFromIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_VOICE_WAKE, false) == true) wakeRequested.value = true
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::browserViewModel.isInitialized) {
            browserViewModel.onTrimMemory(level)
        }
    }

    override fun onDestroy() {
        voiceController.release()
        uxRestrictions.close()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PREVIEW_DRIVE_RESTRICTED = "com.vian.agent.extra.PREVIEW_DRIVE_RESTRICTED"
        const val EXTRA_VOICE_WAKE = "com.vian.agent.extra.VOICE_WAKE"
    }
}



@Composable
private fun VianAgentApp(
    systemInfoProvider: SystemInfoProvider,
    browserViewModel: BrowserViewModel,
    voiceController: VoiceController,
    voiceSettingsStore: VoiceSettingsStore,
    driveRestriction: StateFlow<DriveRestriction>,
    driveDiagnostics: StateFlow<DriveUxDiagnostics>,
    driveRestrictionPreview: Boolean,
    wakeRequested: StateFlow<Boolean>,
    onWakeHandled: () -> Unit,
    languageSwitchable: Boolean,
    onLanguageToggle: () -> Unit,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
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
        val driveDiagnostics by driveDiagnostics.collectAsStateWithLifecycle()
        val voiceState by voiceController.state.collectAsStateWithLifecycle()
        val voiceSettings by voiceSettingsStore.settings.collectAsStateWithLifecycle()
        val wakePending by wakeRequested.collectAsStateWithLifecycle()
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
        LaunchedEffect(destination) { voiceController.refreshAvailability() }
        val systemInfo = remember { systemInfoProvider.collect() }
        val context = LocalContext.current
        val updates = (context.applicationContext as VianAgentApplication).updates
        val updateState by updates.state.collectAsStateWithLifecycle()
        val appScope = rememberCoroutineScope()
        val runtime = remember(vehicle) { AgentRuntime(context, vehicle.reader, vehicle.allowlist) }
        val liveHub = remember { VianLiveHub.get(context) }
        val mossSettings by liveHub.mossSettingsStore.settings.collectAsStateWithLifecycle()
        val mossState by liveHub.mossSession.state.collectAsStateWithLifecycle()
        val skydiveHudState by liveHub.skydiveController.hudState.collectAsStateWithLifecycle()
        val controlStatus by liveHub.controlStatus.collectAsStateWithLifecycle()
        val visionFallbackEnabled by liveHub.visionFallbackEnabled.collectAsStateWithLifecycle()
        var requestedSettingsSection by rememberSaveable { mutableStateOf<String?>(null) }
        var pendingMossStart by remember { mutableStateOf(false) }
        var hasMicPermission by remember {
            mutableStateOf(
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED,
            )
        }
        val mossConfigured = mossSettings.config.apiKey.isNotBlank()
        val useMossLive = mossSettings.voiceEngineMode == VoiceEngineMode.MOSS_LIVE && mossConfigured

        fun ensureLiveServiceRunning() {
            AgentWakeWatcher.requestRefresh(context)
        }

        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            hasMicPermission = granted
            voiceController.refreshAvailability()
            if (granted && pendingMossStart) {
                pendingMossStart = false
                ensureLiveServiceRunning()
                liveHub.startMossLive()
            } else {
                pendingMossStart = false
                if (granted && destination == Destination.Chat && !driveRestricted) {
                    voiceController.startFromWake()
                }
            }
        }

        fun startMossLiveWithPermission() {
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

        fun toggleVoice() {
            if (useMossLive || mossState.isSessionActive) {
                when {
                    !mossState.isSessionActive -> startMossLiveWithPermission()
                    mossState.isAssistantSpeaking -> liveHub.cancelMossResponse()
                    else -> liveHub.stopMossLive()
                }
                return
            }
            voiceController.refreshAvailability()
            if (voiceController.state.value.needsPermission) {
                if (!driveRestricted) permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            } else {
                voiceController.toggle()
            }
        }

        val effectiveVoiceState = if (useMossLive || mossState.isSessionActive) {
            projectMossToVoiceUiState(mossState, hasMicPermission)
        } else {
            voiceState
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

        fun openChatByVoice() {
            destination = Destination.Chat
            if (useMossLive) {
                if (!mossState.isSessionActive) {
                    startMossLiveWithPermission()
                }
            } else {
                voiceController.startFromWake()
            }
        }

        // 界面正在用麦克风（Classic 或 MOSS-Live）时让常驻唤醒让路：同进程两路 AudioRecord 抢一只麦，
        // 抢不过的那路只会报"麦克风被占用"
        LaunchedEffect(voiceState.phase, mossState.isSessionActive) {
            WakeWordGate.paused.value = (voiceState.phase != VoicePhase.IDLE) || mossState.isSessionActive
        }
        LaunchedEffect(Unit) {
            WakeWordGate.wakes.collect { openChatByVoice() }
        }
        LaunchedEffect(wakePending) {
            if (wakePending) {
                onWakeHandled()
                openChatByVoice()
            }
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
                    // 宿主始终在组合中，rail 切页不会取消请求或留下已释放的语音回调。
                    ChatConsole(
                        runtime = runtime,
                        liveHub = liveHub,
                        voice = voiceController,
                        effectiveVoiceState = effectiveVoiceState,
                        mossSettings = mossSettings,
                        mossState = mossState,
                        skydiveHudState = skydiveHudState,
                        visible = destination == Destination.Chat,
                        driveRestricted = driveRestricted,
                        pageStateHolder = pageStateHolder,
                        pendingPrompt = pendingChatPrompt,
                        onPendingPromptConsumed = { pendingChatPrompt = null },
                        onBackClick = { destination = Destination.Home },
                        onOpenSettings = { destination = Destination.Settings },
                        onOpenMossSettings = {
                            requestedSettingsSection = "moss_live"
                            destination = Destination.Settings
                        },
                        onVoiceToggle = ::toggleVoice,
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
                                    voiceState = effectiveVoiceState,
                                    agentName = voiceSettings.agentName,
                                    driveRestricted = driveRestricted,
                                    vehicleStatus = vehicle.status,
                                    onVehiclePermissionClick = vehicle.requestPermissions,
                                    onChatClick = { destination = Destination.Chat },
                                    onVoiceClick = {
                                        destination = Destination.Chat
                                        toggleVoice()
                                    },
                                    mossLiveMode = mossSettings.voiceEngineMode == VoiceEngineMode.MOSS_LIVE,
                                    mossConfigured = mossConfigured,
                                    mossState = mossState,
                                    skydiveHudState = skydiveHudState,
                                    onMossConnect = ::startMossLiveWithPermission,
                                    onMossDisconnect = { liveHub.stopMossLive() },
                                    onMossToggleMute = { liveHub.toggleMossMute() },
                                    onMossInterrupt = { liveHub.cancelMossResponse() },
                                    onOpenMossSettings = {
                                        requestedSettingsSection = "moss_live"
                                        destination = Destination.Settings
                                    },
                                    onOpenCarControlSettings = {
                                        requestedSettingsSection = "car_control"
                                        destination = Destination.Settings
                                    },
                                    onStopSkydive = { liveHub.stopSkydive() },
                                    onConfirmSkydive = { id, approved ->
                                        liveHub.resolveSkydiveConfirmation(id, approved)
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
                                    wakePhrases = WakeWordPhrases.build(voiceSettings.agentName, voiceSettings.wakeVariants),
                                    driveDiagnostics = driveDiagnostics,
                                    vehicleStatus = vehicle.status,
                                    onBackClick = { destination = Destination.Settings },
                                    controlStatus = controlStatus,
                                    canDrawOverlay = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false),
                                    mossState = mossState,
                                    mossEngineMode = mossSettings.voiceEngineMode,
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
                                    requestedSection = requestedSettingsSection,
                                    onRequestedSectionConsumed = { requestedSettingsSection = null },
                                    onStartMossLive = ::startMossLiveWithPermission,
                                    onEnsureLiveService = ::ensureLiveServiceRunning,
                                    voiceSettingsStore = voiceSettingsStore,
                                    speechInputAvailable = voiceController.speechInputAvailable,
                                    speechOutputAvailable = voiceController.speechOutputAvailable,
                                    darkTheme = darkTheme,
                                    onToggleTheme = onToggleTheme,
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
                LaunchedEffect(Unit) { voiceController.refreshAvailability() }
                DriveVoiceMask(
                    state = effectiveVoiceState,
                    onMicClick = ::toggleVoice,
                    onBackHome = { destination = Destination.Home },
                )
            }
        }
    }
}

/** 把 MOSS-Live 实时会话态投影为既有 `VoiceUiState`，让首页大按钮与行驶遮罩无缝工作。 */
private fun projectMossToVoiceUiState(
    mossState: MossLiveUiState,
    hasMicPermission: Boolean,
): VoiceUiState {
    val phase = when (mossState.phase) {
        MossSessionPhase.CONNECTING,
        MossSessionPhase.RECONNECTING,
        -> VoicePhase.WAITING

        MossSessionPhase.READY -> when {
            mossState.isAssistantSpeaking -> VoicePhase.SPEAKING
            !mossState.activeToolName.isNullOrBlank() -> VoicePhase.THINKING
            else -> VoicePhase.LISTENING
        }

        MossSessionPhase.IDLE,
        MossSessionPhase.PAUSED,
        MossSessionPhase.CLOSING,
        MossSessionPhase.ERROR,
        -> VoicePhase.IDLE
    }
    return VoiceUiState(
        phase = phase,
        partial = mossState.liveUserTranscript.ifBlank { mossState.liveAssistantTranscript },
        usable = hasMicPermission,
        needsPermission = !hasMicPermission,
        blockedReasonRes = if (hasMicPermission) null else R.string.voice_err_permission,
        continuous = true,
        suspendedByFocus = mossState.isSuspendedByFocus,
    )
}

/**
 * 控制台宿主：持有对话状态并把引擎事件折叠进去；引擎本身不知道界面存在。
 *
 * 语音与键盘共用同一条发送通路：识别出的普通提问走 [submit]，命中本地指令的
 * 就地执行（清对话、跳页面），不进模型。
 */
@Composable
private fun ChatConsole(
    runtime: AgentRuntime,
    liveHub: VianLiveHub,
    voice: VoiceController,
    effectiveVoiceState: VoiceUiState,
    mossSettings: MossSettingsSnapshot,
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
    val context = LocalContext.current
    val confirmer = remember { UiToolConfirmer() }
    val pendingConfirm by confirmer.pending.collectAsStateWithLifecycle()
    val askChannel = remember { UiAskUserChannel() }
    val pendingQuestion by askChannel.pending.collectAsStateWithLifecycle()
    val voiceState by voice.state.collectAsStateWithLifecycle()
    val skillMissing = { name: String -> context.getString(R.string.voice_skill_missing, name) }

    fun submit(query: String) {
        if (busy) return
        scope.launch {
            busy = true
            voice.onTurnStarted()
            ChatTranscript.startTurn(entries, query, runtime.matchedSkill(query)?.name)
            try {
                runtime.send(query).collect { event ->
                    ChatTranscript.apply(entries, event)
                    when (event) {
                        is AgentEvent.Completed -> voice.onAnswer(event.text)
                        is AgentEvent.Failed -> voice.onTurnFailed()
                        else -> Unit
                    }
                }
            } catch (ignored: Exception) {
                voice.onTurnFailed()
            } finally {
                busy = false
                status = runtime.status()
            }
        }
    }

    fun runCommand(command: VoiceCommand) {
        when (command) {
            VoiceCommand.NewSession -> {
                entries.clear()
                syncedMossIds.clear()
                runtime.resetSession()
            }
            VoiceCommand.OpenSettings, VoiceCommand.UseMcp -> onOpenSettings()
            VoiceCommand.CloseSettings, VoiceCommand.GoHome -> onBackClick()
            is VoiceCommand.UseSkill -> {
                val named = runtime.skillNames().firstOrNull { it.equals(command.skill, ignoreCase = true) }
                if (named != null) submit(named) else entries += ChatEntry.Note(skillMissing(command.skill))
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

    // 同步 MOSS-Live 最终字幕到统一对话流，Classic 与实时语音共享一份历史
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
            voice.refreshAvailability()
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

    // 停车时发出的授权请求可能恰好遇到驾驶状态变化，弹窗不能盖过语音遮罩。
    LaunchedEffect(driveRestricted, pendingConfirm) {
        if (driveRestricted && pendingConfirm != null) confirmer.respond(false)
    }

    // 驾驶态不弹窗：播报问题 + 选项，用户说"第 N 个"或选项关键词回答。
    // 非驾驶态走下面的 AskUserDialog 弹窗；语音可用时同样播报一遍。
    // 问句播报复用 onAnswer：播完按连续模式回聆听，正好接住用户的语音回答。
    LaunchedEffect(pendingQuestion, driveRestricted) {
        val pending = pendingQuestion ?: return@LaunchedEffect
        val spoken = buildString {
            append(pending.question)
            pending.options.forEachIndexed { index, option ->
                append("第${index + 1}个，${option.label}")
                if (option.description.isNotBlank()) append("，${option.description}")
                append("；")
            }
        }
        if (driveRestricted || voiceState.usable) {
            voice.onAnswer(spoken)
        }
    }

    // 问句待回答时，语音识别到的文本先给 askChannel 做选项匹配，
    // 匹配不上才当新问题发给引擎。
    SideEffect {
        val askPending = pendingQuestion
        voice.onQuery = { text ->
            val pending = askPending
            if (pending != null && answerAsk(askChannel, pending, text)) {
                // 已作为问句回答消费
            } else {
                submit(text)
            }
        }
        voice.onCommand = { command -> runCommand(command) }
    }

    if (visible) {
        pageStateHolder.SaveableStateProvider(Destination.Chat.name) {
            ChatScreen(
                entries = entries,
                status = status,
                busy = busy,
                voiceState = effectiveVoiceState,
                onOpenSettings = onOpenSettings,
                onSend = { query -> submit(query) },
                onOpenLink = onOpenLink,
                onVoiceToggle = onVoiceToggle,
                onClearSession = {
                    if (!busy) {
                        entries.clear()
                        syncedMossIds.clear()
                        runtime.resetSession()
                    }
                },
                showMossStrip = mossSettings.voiceEngineMode == VoiceEngineMode.MOSS_LIVE ||
                    mossState.isSessionActive,
                mossState = mossState,
                mossConfigured = mossSettings.config.apiKey.isNotBlank(),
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
            // 驾驶态不弹这个框（遮罩盖住），只走语音；非驾驶态弹窗点选。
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

/**
 * 语音回答解析："第 N 个"/"N"/"选第一个"按序号；选项 label 原样出现按关键词。
 * 自由输入允许时，匹配不上就当自由文本回灌；否则返回 false 让调用方当新问题处理。
 */
private fun answerAsk(
    channel: UiAskUserChannel,
    pending: PendingQuestion,
    heard: String,
): Boolean {
    val text = heard.trim()
    if (text.isEmpty()) return false
    val index = parseOptionIndex(text, pending.options.size)
    if (index != null) {
        val option = pending.options[index]
        channel.respond(
            AskUserAnswer(
                selectedIndex = index,
                text = if (option.description.isNotBlank()) "${option.label}：${option.description}" else option.label,
            ),
        )
        return true
    }
    pending.options.forEachIndexed { i, option ->
        if (option.label.isNotBlank() && text.contains(option.label)) {
            channel.respond(
                AskUserAnswer(
                    selectedIndex = i,
                    text = if (option.description.isNotBlank()) "${option.label}：${option.description}" else option.label,
                ),
            )
            return true
        }
    }
    if (pending.allowFreeText) {
        channel.respond(AskUserAnswer(selectedIndex = null, text = text))
        return true
    }
    return false
}

private fun parseOptionIndex(text: String, optionCount: Int): Int? {
    // "第2个"/"选第一个"/"2"都认；中文数字一二三四也认。
    val digit = Regex("第?\\s*([1-4])\\s*个?").find(text)?.groupValues?.get(1)?.toIntOrNull()
        ?: (text.trim().toIntOrNull()?.takeIf { it in 1..4 })
        ?: "一二三四".indexOf(text.filter { it in "一二三四" }.takeIf { it.length == 1 } ?: "").takeIf { it >= 0 }?.plus(1)
    return digit?.minus(1)?.takeIf { it in 0 until optionCount }
}

/** 设置宿主：读写外观、模型、MCP、语音偏好、MOSS-Live 与车机控制。 */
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
    requestedSection: String?,
    onRequestedSectionConsumed: () -> Unit,
    onStartMossLive: () -> Unit,
    onEnsureLiveService: () -> Unit,
    voiceSettingsStore: VoiceSettingsStore,
    speechInputAvailable: Boolean,
    speechOutputAvailable: Boolean,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    languageSwitchable: Boolean,
    onLanguageToggle: () -> Unit,
    onOpenEngineer: () -> Unit,
) {
    var current by remember { mutableStateOf<com.vian.agent.core.llm.LlmConfig?>(null) }
    var servers by remember { mutableStateOf<List<com.vian.agent.core.tools.mcp.McpServerConfig>>(emptyList()) }
    var mossVoices by remember { mutableStateOf<List<MossVoiceItem>>(kCuratedMossVoices) }
    var mossLoadingVoices by remember { mutableStateOf(false) }
    var mossVoicesError by remember { mutableStateOf<String?>(null) }
    val voiceSettings by voiceSettingsStore.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var canDrawOverlay by remember {
        mutableStateOf(runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false))
    }
    var adbHost by remember { mutableStateOf(liveHub.carControlBackend.adbBackend.host) }
    var adbPort by remember { mutableStateOf(liveHub.carControlBackend.adbBackend.port) }
    val wakeInstaller = remember { WakeModelInstaller(context, scope) }
    val wakeModelState by wakeInstaller.state.collectAsStateWithLifecycle()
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
        adbHost = liveHub.carControlBackend.adbBackend.host
        adbPort = liveHub.carControlBackend.adbBackend.port
    }

    // 模型下完后常驻侧那份实例并不知道，再拉一次服务让它重算，否则开关会一直"开不了"
    LaunchedEffect(wakeModelState) {
        if (wakeModelState is WakeModelState.Ready) AgentWakeWatcher.requestRefresh(context)
    }

    SettingsScreen(
        draft = draft,
        speechInputAvailable = speechInputAvailable,
        speechOutputAvailable = speechOutputAvailable,
        currentLlm = current?.let { Triple(it.baseUrl, it.model, it.apiKey) },
        mcpServers = servers,
        darkTheme = darkTheme,
        voiceSettings = voiceSettings,
        wakeModelState = wakeModelState,
        onToggleTheme = onToggleTheme,
        onToggleTts = { enabled -> scope.launch { voiceSettingsStore.setTtsEnabled(enabled) } },
        onToggleContinuous = { enabled -> scope.launch { voiceSettingsStore.setContinuous(enabled) } },
        onToggleBargeIn = { enabled -> scope.launch { voiceSettingsStore.setBargeInEnabled(enabled) } },
        onToggleWake = { enabled ->
            scope.launch {
                voiceSettingsStore.setWakeWordEnabled(enabled)
                // 开关变化要让常驻侧立刻重算"该不该听"，否则要等到下次进前台才生效
                AgentWakeWatcher.requestRefresh(context)
            }
        },
        onSaveAgentName = { name -> scope.launch { voiceSettingsStore.setAgentName(name) } },
        onToggleWakeVariant = { variant, checked ->
            scope.launch {
                val current = voiceSettingsStore.settings.value.wakeVariants
                voiceSettingsStore.setWakeVariants(if (checked) current + variant else current - variant)
            }
        },
        onDownloadWakeModel = { wakeInstaller.download() },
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
                            outcome.file?.let { installer.launchInstall(it) } == true -> R.string.update_result_installed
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
            scope.launch {
                runtime.saveLlmConfig(baseUrl, model, apiKey)
                current = runtime.llmConfig()
            }
        },
        onSaveMcp = { name, url ->
            scope.launch {
                runtime.saveMcpServer(name, url)
                runtime.refresh()
                servers = runtime.mcpServers()
            }
        },
        onDeleteMcp = { name ->
            scope.launch {
                runtime.deleteMcpServer(name)
                runtime.refresh()
                servers = runtime.mcpServers()
            }
        },
        requestedSection = requestedSection,
        onRequestedSectionConsumed = onRequestedSectionConsumed,
        mossSettings = mossSettings,
        mossState = mossState,
        mossVoices = mossVoices,
        mossLoadingVoices = mossLoadingVoices,
        mossVoicesError = mossVoicesError,
        onMossModeChange = { mode ->
            scope.launch { liveHub.mossSettingsStore.setVoiceEngineMode(mode) }
        },
        onSaveMossConfig = { config ->
            scope.launch { liveHub.mossSettingsStore.saveConfig(config) }
        },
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
        adbHost = adbHost,
        adbPort = adbPort,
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
            scope.launch {
                liveHub.updateAdbEndpoint(host, port)
                adbHost = liveHub.carControlBackend.adbBackend.host
                adbPort = liveHub.carControlBackend.adbBackend.port
            }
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
    )
}
