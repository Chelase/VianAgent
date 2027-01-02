package com.vian.agent.runtime.live

import android.content.Context
import com.vian.agent.core.carplay.CarPlayLaunchFailure
import com.vian.agent.core.carplay.CarPlayLaunchOutcome
import com.vian.agent.core.carplay.CarPlaySelector
import com.vian.agent.core.carplay.CarPlayUiSnapshot
import com.vian.agent.core.control.BootstrapResult
import com.vian.agent.core.control.ControlBackendMode
import com.vian.agent.core.control.ControlBackendStatus
import com.vian.agent.core.control.LocalAdbClient
import com.vian.agent.core.llm.LlmProvider
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossLiveSession
import com.vian.agent.core.moss.MossSessionPhase
import com.vian.agent.core.skydive.SkydiveBounds
import com.vian.agent.core.skydive.SkydiveConfig
import com.vian.agent.core.skydive.SkydiveController
import com.vian.agent.core.skydive.SkydiveMilestone
import com.vian.agent.core.skydive.SkydiveMilestoneType
import com.vian.agent.core.tools.Tool
import com.vian.agent.core.tools.skydive.CarAppLaunchTool
import com.vian.agent.core.tools.skydive.CarMediaControlTool
import com.vian.agent.core.tools.skydive.CarSkydiveDoTool
import com.vian.agent.core.tools.skydive.CarSkydiveInspectTool
import com.vian.agent.data.store.CarControlSettingsStore
import com.vian.agent.data.store.CarPlaySettingsSnapshot
import com.vian.agent.data.store.CarPlaySettingsStore
import com.vian.agent.data.store.MossSettingsStore
import com.vian.agent.runtime.control.CarControlSkydiveAdapter
import com.vian.agent.runtime.moss.VianMossToolBridge
import com.vian.agent.system.carplay.CarPlayEnvironmentReader
import com.vian.agent.system.carplay.DiPlayEmbedMapClient
import com.vian.agent.system.control.CompositeCarControlBackend
import com.vian.agent.system.moss.MossAudioCoordinator
import com.vian.agent.system.moss.MossVoiceCatalogClient
import com.vian.agent.system.moss.OkHttpMossTransport
import com.vian.agent.system.moss.PcmAudioCapturer
import com.vian.agent.system.moss.PcmAudioPlayer
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * 进程级实时语音（MOSS-Live 1.1）与 Car Skydive 协同枢纽。
 *
 * 生命周期跨越 `MainActivity` 与 `AgentForegroundService`，保证：
 * - 当 Skydive 切到高德导航 / QQ 音乐等其他车机应用时，MOSS-Live 全双工通话与悬浮控制保持存活；
 * - 聊天 `AgentEngine` 工具、MOSS-Live 语音工具与悬浮 Glass Overlay 共享同一套 `SkydiveController` 与状态流；
 * - 通过 [attachRuntimeHooks] 解耦装配，避免 `AgentRuntime` / `MainActivity` / Overlay 之间的循环依赖。
 */
class VianLiveHub private constructor(context: Context) {

    private val appContext: Context = context.applicationContext
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val httpClient: OkHttpClient = OkHttpClient()
    private val milestoneSeq = AtomicInteger(0)

    // 可按模块独立挂载的运行时回调（仅覆盖传入的非空项）
    @Volatile
    private var llmProviderSourceHook: () -> LlmProvider? = { null }

    @Volatile
    private var isDriveRestrictedHook: () -> Boolean = { true }

    @Volatile
    private var vehicleStatusHook: suspend () -> String = { "当前未接入车辆状态读取器" }

    @Volatile
    private var systemInfoHook: suspend () -> String = { "当前未接入系统信息读取器" }

    @Volatile
    private var webSearchHook: suspend (String) -> String = { "当前未配置联网搜索工具" }

    @Volatile
    private var agentRunnerHook: suspend (String) -> String = { "当前未接入 Vian 综合引擎" }

    @Volatile
    private var uiCommandHook: suspend (String) -> String = { cmd -> "当前界面未挂载控制回调($cmd)" }

    @Volatile
    private var beforeScreenshotHook: (suspend () -> Unit)? = null

    @Volatile
    private var afterScreenshotHook: (suspend () -> Unit)? = null

    @Volatile
    private var sessionRef: MossLiveSession? = null

    private val _visionFallbackEnabled = MutableStateFlow(false)
    val visionFallbackEnabled: StateFlow<Boolean> = _visionFallbackEnabled.asStateFlow()

    private val _controlStatus = MutableStateFlow(
        ControlBackendStatus(
            mode = ControlBackendMode.UNAVAILABLE,
            adbConnected = false,
            detail = "尚未探测车机控制通道",
        ),
    )
    val controlStatus: StateFlow<ControlBackendStatus> = _controlStatus.asStateFlow()

    val carControlBackend: CompositeCarControlBackend = CompositeCarControlBackend(appContext)

    val skydiveDevicePort: CarControlSkydiveAdapter = CarControlSkydiveAdapter(
        backend = carControlBackend,
        onBeforeScreenshot = { beforeScreenshotHook?.invoke() },
        onAfterScreenshot = { afterScreenshotHook?.invoke() },
        allowScreenshots = { _visionFallbackEnabled.value },
        safeViewportProvider = { width, height -> defaultSafeViewport(width, height) },
    )

    val skydiveController: SkydiveController = SkydiveController(
        llmProviderSource = { llmProviderSourceHook() },
        devicePort = skydiveDevicePort,
        restrictedNow = { isDriveRestrictedHook() },
        config = SkydiveConfig(),
        scope = scope,
    )

    val mossSettingsStore: MossSettingsStore = MossSettingsStore(appContext)

    val carPlaySettingsStore: CarPlaySettingsStore = CarPlaySettingsStore(appContext)

    val carControlSettingsStore: CarControlSettingsStore = CarControlSettingsStore(appContext)

    val adbEndpoint: StateFlow<Pair<String, Int>> = carControlSettingsStore.settings
        .map { it.adbHost to it.adbPort }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = LocalAdbClient.DEFAULT_HOST to LocalAdbClient.DEFAULT_PORT,
        )

    private val adbEndpointInitJob: Job

    val carPlayReader: CarPlayEnvironmentReader = CarPlayEnvironmentReader(appContext)

    val diPlayEmbedMapClient: DiPlayEmbedMapClient = DiPlayEmbedMapClient(appContext)

    @Volatile
    private var lastLaunchedCarPlayPackage: String? = null

    private val _carPlaySnapshot = MutableStateFlow(CarPlayUiSnapshot())
    val carPlaySnapshot: StateFlow<CarPlayUiSnapshot> = _carPlaySnapshot.asStateFlow()

    val mossVoiceCatalog: MossVoiceCatalogClient = MossVoiceCatalogClient(httpClient)

    val toolBridge: VianMossToolBridge = VianMossToolBridge(
        skydiveController = skydiveController,
        devicePort = skydiveDevicePort,
        isDriveRestricted = { isDriveRestrictedHook() },
        vehicleStatusProvider = { vehicleStatusHook() },
        systemInfoProvider = { systemInfoHook() },
        webSearchProvider = { query -> webSearchHook(query) },
        agentRunner = { task -> agentRunnerHook(task) },
        uiCommandHandler = { cmd -> uiCommandHook(cmd) },
        onSendScreenImage = { caption, jpegBase64 ->
            sessionRef?.sendImageMessage(text = caption, jpegBase64 = jpegBase64)
        },
    )

    val mossSession: MossLiveSession = MossLiveSession(
        scope = scope,
        transport = OkHttpMossTransport(httpClient),
        capturer = PcmAudioCapturer(appContext),
        player = PcmAudioPlayer(),
        focusController = MossAudioCoordinator(appContext),
        toolExecutor = toolBridge,
    )

    init {
        sessionRef = mossSession
        adbEndpointInitJob = scope.launch(Dispatchers.IO) {
            val saved = carControlSettingsStore.current()
            carControlBackend.adbBackend.updateEndpoint(saved.adbHost, saved.adbPort)
        }
        observeSkydiveMilestonesForMoss()
        observeCarPlayState()
    }

    /**
     * 挂载/更新外部运行时能力回调；传 null 的参数保持既有回调不变，支持
     * `AgentRuntime`、`MainActivity` 与 `SkydiveOverlayManager` 各自独立注册。
     */
    fun attachRuntimeHooks(
        llmProviderSource: (() -> LlmProvider?)? = null,
        isDriveRestricted: (() -> Boolean)? = null,
        vehicleStatusProvider: (suspend () -> String)? = null,
        systemInfoProvider: (suspend () -> String)? = null,
        webSearchProvider: (suspend (String) -> String)? = null,
        agentRunner: (suspend (String) -> String)? = null,
        uiCommandHandler: (suspend (String) -> String)? = null,
        onBeforeScreenshot: (suspend () -> Unit)? = null,
        onAfterScreenshot: (suspend () -> Unit)? = null,
    ) {
        if (llmProviderSource != null) llmProviderSourceHook = llmProviderSource
        if (isDriveRestricted != null) isDriveRestrictedHook = isDriveRestricted
        if (vehicleStatusProvider != null) vehicleStatusHook = vehicleStatusProvider
        if (systemInfoProvider != null) systemInfoHook = systemInfoProvider
        if (webSearchProvider != null) webSearchHook = webSearchProvider
        if (agentRunner != null) agentRunnerHook = agentRunner
        if (uiCommandHandler != null) uiCommandHook = uiCommandHandler
        if (onBeforeScreenshot != null) beforeScreenshotHook = onBeforeScreenshot
        if (onAfterScreenshot != null) afterScreenshotHook = onAfterScreenshot
    }

    /** 显式设置或解绑截屏前后的悬浮标注隐藏/恢复钩子（传 null 即解绑）。 */
    fun setOverlayScreenshotHooks(
        onBeforeScreenshot: (suspend () -> Unit)?,
        onAfterScreenshot: (suspend () -> Unit)?,
    ) {
        beforeScreenshotHook = onBeforeScreenshot
        afterScreenshotHook = onAfterScreenshot
    }

    fun setVisionFallbackEnabled(enabled: Boolean) {
        _visionFallbackEnabled.value = enabled
    }

    suspend fun updateAdbEndpoint(host: String, port: Int): ControlBackendStatus {
        adbEndpointInitJob.join()
        val cleanHost = host.trim().ifEmpty { LocalAdbClient.DEFAULT_HOST }
        val validPort = port.coerceIn(1, 65535)
        withContext(NonCancellable + Dispatchers.IO) {
            carControlSettingsStore.saveAdbEndpoint(cleanHost, validPort)
        }
        carControlBackend.adbBackend.updateEndpoint(cleanHost, validPort)
        return refreshControlStatus()
    }

    suspend fun refreshControlStatus(): ControlBackendStatus {
        adbEndpointInitJob.join()
        val status = carControlBackend.status()
        _controlStatus.value = status
        return status
    }

    suspend fun bootstrapCarControl(): BootstrapResult {
        adbEndpointInitJob.join()
        val result = carControlBackend.bootstrap()
        refreshControlStatus()
        return result
    }

    /** 恢复配置备份后调用：将最新持久化 ADB 端点与 CarPlay 偏好同步到运行时。 */
    suspend fun reloadFromStores() {
        adbEndpointInitJob.join()
        val savedControl = carControlSettingsStore.current()
        carControlBackend.adbBackend.updateEndpoint(savedControl.adbHost, savedControl.adbPort)
        refreshCarPlaySnapshot()
        refreshControlStatus()
    }

    /** 重新探测硬件能力、已知与自定义 CarPlay 接收端状态，并同步 DiPlay 被动状态监听。 */
    suspend fun refreshCarPlaySnapshot(): CarPlayUiSnapshot {
        val settings = carPlaySettingsStore.current()
        return refreshCarPlaySnapshotInternal(settings)
    }

    /** 安全拉起当前选定的外部 CarPlay 接收端；不侧载、不使用私有 API、诚实区分已打开与投屏态。 */
    fun launchCarPlay(driveRestricted: Boolean = false): CarPlayLaunchOutcome {
        val current = _carPlaySnapshot.value.takeIf { it.receivers.isNotEmpty() }
            ?: probeCarPlaySnapshotSync(carPlaySettingsStore.settings.value).also { _carPlaySnapshot.value = it }

        val active = current.activeReceiver ?: return CarPlayLaunchOutcome.Failed(
            reason = CarPlayLaunchFailure.NO_RECEIVER_SELECTED,
            detail = "未检测到可用的 CarPlay 接收端，请先安装 DiPlay 或在设置中填写接收端包名",
        )

        val outcome = carPlayReader.launchReceiver(active, driveRestricted = driveRestricted)
        when (outcome) {
            is CarPlayLaunchOutcome.Launched -> {
                lastLaunchedCarPlayPackage = outcome.packageName
                _carPlaySnapshot.update { snap ->
                    val nextState = CarPlaySelector.deriveConnectionState(
                        activeReceiver = snap.activeReceiver,
                        lastLaunchedPackage = outcome.packageName,
                        streamActiveObserved = snap.streamActiveObserved,
                    )
                    snap.copy(connectionState = nextState)
                }
            }

            is CarPlayLaunchOutcome.Failed -> {
                if (outcome.reason == CarPlayLaunchFailure.NOT_INSTALLED ||
                    outcome.reason == CarPlayLaunchFailure.DISABLED ||
                    outcome.reason == CarPlayLaunchFailure.NO_LAUNCH_INTENT
                ) {
                    scope.launch { refreshCarPlaySnapshot() }
                }
            }
        }
        return outcome
    }

    /** 持久化并切换首选 CarPlay 接收端（传 null/空白恢复自动优先选择）。 */
    suspend fun selectCarPlayReceiver(pkg: String?): CarPlayUiSnapshot {
        carPlaySettingsStore.setPreferredPackage(pkg)
        return refreshCarPlaySnapshot()
    }

    /** 持久化自定义/OEM CarPlay 接收端包名并立即刷新探测结果。 */
    suspend fun saveCustomCarPlayPackage(pkg: String): CarPlayUiSnapshot {
        carPlaySettingsStore.setCustomPackage(pkg)
        return refreshCarPlaySnapshot()
    }

    /** 开关 Android 11+ DiPlay `EMBED_MAP` 被动状态观测并立即刷新。 */
    suspend fun setObserveDiPlayStatus(enabled: Boolean): CarPlayUiSnapshot {
        carPlaySettingsStore.setObserveDiPlayStatus(enabled)
        return refreshCarPlaySnapshot()
    }

    /** 进程级持久化保存 MOSS-Live 配置：不受设置页 Composable 销毁或切页取消影响。 */
    fun saveMossConfigDurable(config: MossLiveConfig): Job = scope.launch(Dispatchers.IO) {
        mossSettingsStore.saveConfig(config)
    }

    /** 先确保配置落盘，再以该配置直接启动 MOSS-Live 会话（避免 StateFlow 尚未刷新读到旧值）。 */
    suspend fun saveMossConfigAndStart(config: MossLiveConfig) {
        withContext(NonCancellable + Dispatchers.IO) {
            mossSettingsStore.saveConfig(config)
        }
        startMossLive(overrideConfig = config)
    }

    /** 按最新持久化配置（或指定覆盖配置）启动 MOSS-Live 实时语音会话。 */
    fun startMossLive(overrideConfig: MossLiveConfig? = null) {
        if (overrideConfig != null) {
            mossSession.connect(applyCarDefaults(overrideConfig))
            return
        }
        val snap = mossSettingsStore.settings.value
        if (snap.loaded) {
            mossSession.connect(applyCarDefaults(snap.config))
        } else {
            scope.launch(Dispatchers.IO) {
                val latest = mossSettingsStore.current().config
                mossSession.connect(applyCarDefaults(latest))
            }
        }
    }

    /** 异步优雅挂断当前 MOSS-Live 实时语音会话。 */
    fun stopMossLive() {
        scope.launch {
            mossSession.disconnect()
        }
    }

    suspend fun stopMossLiveAndWait() {
        mossSession.disconnect()
    }

    fun toggleMossMute() {
        val nextMuted = !mossSession.state.value.isMuted
        mossSession.setMuted(nextMuted)
    }

    fun cancelMossResponse() {
        mossSession.cancelResponse()
    }

    fun startSkydive(goal: String, appHint: String? = null): String =
        skydiveController.startTaskAsync(
            goal = goal,
            appHint = appHint,
            isDriveRestricted = isDriveRestrictedHook(),
        )

    fun steerSkydive(instruction: String): Boolean = skydiveController.steer(instruction)

    fun stopSkydive(reason: String = "用户已停止操作"): Boolean = skydiveController.stop(reason)

    fun resolveSkydiveConfirmation(requestId: String, approved: Boolean): Boolean =
        skydiveController.resolveConfirmation(requestId, approved)

    /** 产出全部 4 个 Car Skydive 工具，供 `AgentRuntime.refresh()` 一键注册到 `ToolSystem`。 */
    fun createSkydiveTools(): List<Tool> = listOf(
        CarSkydiveDoTool(
            controller = skydiveController,
            isDriveRestricted = { isDriveRestrictedHook() },
        ),
        CarSkydiveInspectTool(devicePort = skydiveDevicePort),
        CarAppLaunchTool(
            devicePort = skydiveDevicePort,
            isDriveRestricted = { isDriveRestrictedHook() },
        ),
        CarMediaControlTool(
            devicePort = skydiveDevicePort,
            isDriveRestricted = { isDriveRestrictedHook() },
        ),
    )

    private fun observeSkydiveMilestonesForMoss() {
        scope.launch {
            skydiveController.milestones.collect { milestone ->
                forwardMilestoneToMoss(milestone)
            }
        }
    }

    private fun observeCarPlayState() {
        scope.launch {
            carPlaySettingsStore.settings.collect { settings ->
                refreshCarPlaySnapshotInternal(settings)
            }
        }
        scope.launch {
            diPlayEmbedMapClient.streamActive.collect { streamActive ->
                _carPlaySnapshot.update { snap ->
                    val effectiveStreamActive = streamActive &&
                        snap.observeDiPlayStatus &&
                        snap.embedMapServiceAvailable
                    val nextState = CarPlaySelector.deriveConnectionState(
                        activeReceiver = snap.activeReceiver,
                        lastLaunchedPackage = lastLaunchedCarPlayPackage,
                        streamActiveObserved = effectiveStreamActive,
                    )
                    snap.copy(
                        streamActiveObserved = effectiveStreamActive,
                        connectionState = nextState,
                    )
                }
            }
        }
    }

    private suspend fun refreshCarPlaySnapshotInternal(
        settings: CarPlaySettingsSnapshot,
    ): CarPlayUiSnapshot = withContext(Dispatchers.IO) {
        val snapshot = probeCarPlaySnapshotSync(settings)
        _carPlaySnapshot.value = snapshot
        snapshot
    }

    private fun probeCarPlaySnapshotSync(
        settings: CarPlaySettingsSnapshot,
    ): CarPlayUiSnapshot {
        val capabilities = carPlayReader.probeCapabilities()
        val receivers = carPlayReader.probeAllReceivers(settings.customPackage)
        val activeReceiver = CarPlaySelector.resolveActiveReceiver(
            receivers = receivers,
            preferredPackage = settings.preferredPackage,
        )

        val embedMapPackage = activeReceiver
            ?.takeIf { it.isReady && it.spec.supportsEmbedMap }
            ?.spec
            ?.packageName
            ?.takeIf { diPlayEmbedMapClient.isEmbedMapServiceAvailable(it) }
        val embedMapAvailable = embedMapPackage != null

        if (settings.observeDiPlayStatus && embedMapPackage != null) {
            diPlayEmbedMapClient.startObserving(embedMapPackage)
        } else {
            diPlayEmbedMapClient.stopObserving()
        }

        val streamActive = settings.observeDiPlayStatus &&
            embedMapAvailable &&
            diPlayEmbedMapClient.streamActive.value

        val connectionState = CarPlaySelector.deriveConnectionState(
            activeReceiver = activeReceiver,
            lastLaunchedPackage = lastLaunchedCarPlayPackage,
            streamActiveObserved = streamActive,
        )

        return CarPlayUiSnapshot(
            capabilities = capabilities,
            receivers = receivers,
            preferredPackage = settings.preferredPackage,
            activeReceiver = activeReceiver,
            connectionState = connectionState,
            streamActiveObserved = streamActive,
            customPackage = settings.customPackage,
            observeDiPlayStatus = settings.observeDiPlayStatus,
            embedMapServiceAvailable = embedMapAvailable,
        )
    }

    private fun forwardMilestoneToMoss(milestone: SkydiveMilestone) {
        if (mossSession.state.value.phase != MossSessionPhase.READY) return
        val spokenSummary = when (milestone.type) {
            SkydiveMilestoneType.CONFIRM_REQUIRED ->
                "车机操控需要车主手动触屏确认：${milestone.summary}（原因：${milestone.detail.ifBlank { "敏感操作" }}）"

            SkydiveMilestoneType.ASK_USER ->
                "车机操控需要车主做决定：${milestone.summary}"

            SkydiveMilestoneType.COMPLETED ->
                "车机操控已完成：${milestone.summary}"

            SkydiveMilestoneType.STOPPED ->
                "车机操控已停止：${milestone.summary}"

            SkydiveMilestoneType.FAILED ->
                "车机操控未能完成：${milestone.summary}"

            SkydiveMilestoneType.STARTED,
            SkydiveMilestoneType.PROGRESS,
            SkydiveMilestoneType.STEERED,
            -> return
        }
        val bgId = "bg_sky_${milestoneSeq.incrementAndGet()}"
        mossSession.injectBackgroundMilestone(
            id = bgId,
            summary = spokenSummary,
        )
    }

    private fun applyCarDefaults(config: MossLiveConfig): MossLiveConfig {
        val personaName = config.personaName.trim().ifEmpty { DEFAULT_CAR_PERSONA_NAME }
        val personaPrompt = config.personaPrompt.trim().ifEmpty { DEFAULT_CAR_PERSONA_PROMPT }
        val baseInstructions = when {
            config.instructions.isBlank() || config.instructions == MossLiveConfig.DEFAULT_INSTRUCTIONS ->
                DEFAULT_CAR_INSTRUCTIONS

            else -> config.instructions
        }
        val preferredCarPlayPkg = carPlaySettingsStore.settings.value.preferredPackage
        val instructions = if (baseInstructions == DEFAULT_CAR_INSTRUCTIONS && !preferredCarPlayPkg.isNullOrBlank()) {
            "$baseInstructions 当前车主偏好的 CarPlay 接收端包名为 $preferredCarPlayPkg，打开 CarPlay 时优先传入该包名。"
        } else {
            baseInstructions
        }
        return config.copy(
            personaName = personaName,
            personaPrompt = personaPrompt,
            instructions = instructions,
        )
    }

    private fun defaultSafeViewport(width: Int, height: Int): SkydiveBounds? =
        if (width == 1920 && height == 1080) {
            // 实测 SGMW LingOS 1920x1080 车机常驻栏：顶 80px、左 88px、底 88px
            SkydiveBounds(left = 88, top = 80, right = 1920, bottom = 992)
        } else {
            null
        }

    companion object {
        const val DEFAULT_CAR_PERSONA_NAME = "维安"

        const val DEFAULT_CAR_PERSONA_PROMPT =
            "你是车载实时智能语音副驾“维安”，运行在车机中控屏上。说话简洁、自然、沉稳，像一位贴心可靠的副驾驶。"

        const val DEFAULT_CAR_INSTRUCTIONS =
            "你正在车内与驾驶员实时语音对话，回答必须简短口语化（通常一两句话），绝不念长列表或符号。" +
                "操控车机应用时优先用最快通道：单纯打开应用用 car_launch_app，播放/切歌/音量用 car_media_control，" +
                "需要打开应用并完成搜索、点歌、发起导航等多步屏幕操作时调用 car_skydive_do。" +
                "若任务执行中车主补充新要求，立即调用 car_skydive_steer 纠偏；" +
                "车主说“停”“算了”“别点了”时立刻调用 car_skydive_stop 立即中止。" +
                "车主询问屏幕上显示内容时调用 car_skydive_inspect(attach_screenshot=true)。" +
                "车主说打开 CarPlay 或 DiPlay 时调用 car_launch_app(app=\"carplay\")（如车主指定接收端则传对应名称或包名），说返回维安时调用 vian_ui_command(command=\"go_home\")。" +
                "安全红线：凡是涉及付款、发消息、拨打电话、删除数据或修改车辆关键设置，必须提醒车主在车机屏幕上手动点击确认；" +
                "严禁假装语音口头说“好的”就能替车主确认，驾驶中敏感操作一律提醒停车后再试。"

        @Volatile
        private var instance: VianLiveHub? = null

        fun get(context: Context): VianLiveHub {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: VianLiveHub(context.applicationContext).also { instance = it }
            }
        }
    }
}
