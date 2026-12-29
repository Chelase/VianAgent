package com.vian.agent.core.skydive

import com.vian.agent.core.llm.LlmProvider
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 统一协调单个活跃 Car Skydive 任务的控制器。
 *
 * 同时服务于：
 * - `AgentEngine` 文本/聊天工具（`car_skydive_do`）；
 * - `MOSS-Live` 实时全双工语音工具（异步提交、播报里程碑、中途纠偏 `steer`、毫秒级喊停 `stop`）；
 * - Glass Overlay / Floating Pill HUD（订阅 [hudState]，通过 [resolveConfirmation] 提交触屏确认）。
 */
class SkydiveController(
    private val llmProviderSource: () -> LlmProvider?,
    private val devicePort: SkydiveDevicePort,
    private val config: SkydiveConfig = SkydiveConfig(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val restrictedNow: () -> Boolean = { false },
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
) {
    constructor(
        llmProvider: LlmProvider,
        devicePort: SkydiveDevicePort,
        config: SkydiveConfig = SkydiveConfig(),
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        delayFn: suspend (Long) -> Unit = { delay(it) },
    ) : this(
        llmProviderSource = { llmProvider },
        devicePort = devicePort,
        config = config,
        scope = scope,
        delayFn = delayFn,
    )

    private class ActiveSession(
        val taskId: String,
        val goal: String,
    ) {
        val steeringQueue = ArrayDeque<String>()
        var deferred: Deferred<SkydiveTaskResult>? = null
        var pendingConfirmId: String? = null
        var pendingConfirmDeferred: CompletableDeferred<Boolean>? = null
        var stopReason: String? = null
        var terminalMilestoneEmitted: Boolean = false
        var lastStep: Int = 0
        var lastApp: String = ""
    }

    private val lock = Any()
    private val lifecycleMutex = Mutex()
    private val taskCounter = AtomicInteger(0)
    private var active: ActiveSession? = null

    private val _hudState = MutableStateFlow(SkydiveHudState(maxSteps = config.maxSteps))
    val hudState: StateFlow<SkydiveHudState> = _hudState.asStateFlow()

    private val _milestones = MutableSharedFlow<SkydiveMilestone>(extraBufferCapacity = 32)
    val milestones: SharedFlow<SkydiveMilestone> = _milestones.asSharedFlow()

    val isRunning: Boolean
        get() = _hudState.value.phase.isActive

    fun currentStatus(): SkydiveHudState = _hudState.value

    fun devicePort(): SkydiveDevicePort = devicePort

    suspend fun backendInfo(): SkydiveBackendInfo = devicePort.backendInfo()

    suspend fun inspectScreen(
        includeScreenshot: Boolean = false,
        drawSom: Boolean = false,
    ): SkydiveScreenState = devicePort.inspectScreen(includeScreenshot, drawSom)

    /**
     * 挂起执行一次完整的 Car Skydive 任务。
     * 若已有旧任务在运行，会先安全中止旧任务再启动新任务，避免双循环争抢屏幕。
     */
    suspend fun runTask(
        goal: String,
        appHint: String? = null,
        isDriveRestricted: Boolean = false,
    ): SkydiveTaskResult {
        val taskId = nextTaskId()
        return executeManaged(
            taskId = taskId,
            goal = goal,
            appHint = appHint,
            isDriveRestricted = isDriveRestricted,
        )
    }

    /**
     * 异步启动一次 Car Skydive 任务并立即返回 `taskId`（适用于 MOSS-Live 语音非阻塞派单）。
     * 进度与终态通过 [hudState] 与 [milestones] 实时推送。
     */
    fun startTaskAsync(
        goal: String,
        appHint: String? = null,
        isDriveRestricted: Boolean = false,
    ): String {
        val taskId = nextTaskId()
        scope.launch {
            executeManaged(
                taskId = taskId,
                goal = goal,
                appHint = appHint,
                isDriveRestricted = isDriveRestricted,
            )
        }
        return taskId
    }

    /** 向当前运行中的 Skydive 任务注入中途语音纠偏指令。 */
    fun steer(instruction: String): Boolean {
        val cleaned = instruction.trim()
        if (cleaned.isEmpty()) return false
        synchronized(lock) {
            val session = active ?: return false
            if (session.stopReason != null) return false
            session.steeringQueue.addLast(cleaned)
            return true
        }
    }

    /** 紧急停止当前任务（“车主优先”Kill-Switch，零确认、立即清除标注与待确认弹窗）。 */
    fun stop(reason: String = "用户已停止操作"): Boolean {
        val cleanedReason = reason.ifBlank { "用户已停止操作" }
        val toCancel: Deferred<SkydiveTaskResult>?
        val confirmToCancel: CompletableDeferred<Boolean>?
        val stoppedTaskId: String
        val stoppedGoal: String
        val stoppedStep: Int
        val backendLabel: String
        val shouldEmitMilestone: Boolean

        synchronized(lock) {
            val session = active ?: return false
            if (session.stopReason == null) {
                session.stopReason = cleanedReason
            }
            toCancel = session.deferred
            confirmToCancel = session.pendingConfirmDeferred
            session.pendingConfirmDeferred = null
            session.pendingConfirmId = null
            stoppedTaskId = session.taskId
            stoppedGoal = session.goal
            stoppedStep = session.lastStep
            backendLabel = _hudState.value.backendLabel
            shouldEmitMilestone = !session.terminalMilestoneEmitted
            session.terminalMilestoneEmitted = true
        }

        confirmToCancel?.complete(false)
        _hudState.value = SkydiveHudState(
            phase = SkydivePhase.STOPPED,
            taskId = stoppedTaskId,
            goal = stoppedGoal,
            currentStep = stoppedStep,
            maxSteps = config.maxSteps,
            statusText = cleanedReason,
            annotation = null,
            pendingConfirm = null,
            backendLabel = backendLabel,
            canSteer = false,
        )
        if (shouldEmitMilestone) {
            _milestones.tryEmit(
                SkydiveMilestone(
                    taskId = stoppedTaskId,
                    type = SkydiveMilestoneType.STOPPED,
                    summary = cleanedReason,
                ),
            )
        }
        toCancel?.cancel(CancellationException(cleanedReason))
        return true
    }

    /** 供 Glass Overlay / 悬浮确认卡片回传触屏点击结果（语音通道不调用此方法）。 */
    fun resolveConfirmation(requestId: String, approved: Boolean): Boolean {
        val target: CompletableDeferred<Boolean>?
        synchronized(lock) {
            val session = active ?: return false
            if (session.pendingConfirmId != requestId) return false
            target = session.pendingConfirmDeferred
            session.pendingConfirmId = null
            session.pendingConfirmDeferred = null
        }
        return target?.complete(approved) == true
    }

    /** 任务结束后由 UI 复位 HUD 到 IDLE（运行中调用会被忽略）。 */
    fun resetHud() {
        synchronized(lock) {
            if (active != null) return
        }
        _hudState.value = SkydiveHudState(maxSteps = config.maxSteps)
    }

    private suspend fun executeManaged(
        taskId: String,
        goal: String,
        appHint: String?,
        isDriveRestricted: Boolean,
    ): SkydiveTaskResult {
        // 先立即叫停可能仍在运行的旧任务，再串行等待其释放，防止死锁或双任务并发操控屏幕。
        stop("已切换为新的操控任务")

        val provider = llmProviderSource()
        if (provider == null) {
            val msg = "模型尚未配置，无法启动 Car Skydive"
            _hudState.value = SkydiveHudState(
                phase = SkydivePhase.FAILED,
                taskId = taskId,
                goal = goal,
                maxSteps = config.maxSteps,
                statusText = msg,
                lastError = msg,
                canSteer = false,
            )
            _milestones.tryEmit(
                SkydiveMilestone(
                    taskId = taskId,
                    type = SkydiveMilestoneType.FAILED,
                    summary = msg,
                    detail = "llm_not_configured",
                ),
            )
            return SkydiveTaskResult(
                success = false,
                summary = msg,
                error = "llm_not_configured",
            )
        }

        val session = ActiveSession(taskId = taskId, goal = goal)
        val engineJob: Deferred<SkydiveTaskResult> = lifecycleMutex.withLock {
            val prevDeferred = synchronized(lock) { active?.deferred }
            prevDeferred?.join()

            val engine = SkydiveEngine(
                llmProvider = provider,
                devicePort = devicePort,
                config = config,
                requestConfirmation = { req -> awaitTouchConfirmation(session, req) },
                restrictedNow = restrictedNow,
                onHudUpdate = { state -> updateHudIfCurrent(session, state) },
                onMilestone = { milestone -> emitMilestoneIfCurrent(session, milestone) },
                consumeSteering = { drainSteering(session) },
                stopReasonProvider = { synchronized(lock) { session.stopReason } },
                delayFn = delayFn,
            )

            val created = scope.async(start = CoroutineStart.LAZY) {
                engine.run(
                    taskId = taskId,
                    goal = goal,
                    appHint = appHint,
                    isDriveRestricted = isDriveRestricted,
                )
            }
            synchronized(lock) {
                session.deferred = created
                active = session
            }
            created.start()
            created
        }

        return try {
            val result = engineJob.await()
            if (result.lastApp.isNotBlank()) {
                synchronized(lock) { session.lastApp = result.lastApp }
            }
            result
        } catch (cancel: CancellationException) {
            val stopReason = synchronized(lock) { session.stopReason }
            if (stopReason != null && currentCoroutineContext().isActive) {
                val (steps, lastApp) = synchronized(lock) { session.lastStep to session.lastApp }
                SkydiveTaskResult(
                    success = false,
                    stoppedByUser = true,
                    summary = stopReason,
                    stepsTaken = steps,
                    lastApp = lastApp,
                    error = "stopped_by_user",
                )
            } else {
                engineJob.cancel(cancel)
                throw cancel
            }
        } finally {
            synchronized(lock) {
                if (active === session) {
                    active = null
                }
            }
        }
    }

    private suspend fun awaitTouchConfirmation(
        session: ActiveSession,
        request: SkydiveConfirmRequest,
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        synchronized(lock) {
            if (session.stopReason != null) {
                return false
            }
            session.pendingConfirmId = request.id
            session.pendingConfirmDeferred = deferred
        }
        return try {
            deferred.await()
        } finally {
            synchronized(lock) {
                if (session.pendingConfirmId == request.id) {
                    session.pendingConfirmId = null
                    session.pendingConfirmDeferred = null
                }
            }
        }
    }

    private fun updateHudIfCurrent(session: ActiveSession, state: SkydiveHudState) {
        synchronized(lock) {
            if (active !== session && session.stopReason != null) return
            if (session.stopReason != null && state.phase != SkydivePhase.STOPPED) return
            session.lastStep = state.currentStep
        }
        _hudState.value = state
    }

    private fun emitMilestoneIfCurrent(session: ActiveSession, milestone: SkydiveMilestone) {
        val isTerminal = milestone.type == SkydiveMilestoneType.COMPLETED ||
            milestone.type == SkydiveMilestoneType.STOPPED ||
            milestone.type == SkydiveMilestoneType.FAILED ||
            milestone.type == SkydiveMilestoneType.ASK_USER
        val shouldEmit = synchronized(lock) {
            if (isTerminal) {
                if (session.terminalMilestoneEmitted) {
                    false
                } else {
                    session.terminalMilestoneEmitted = true
                    true
                }
            } else {
                session.stopReason == null
            }
        }
        if (shouldEmit) {
            _milestones.tryEmit(milestone)
        }
    }

    private fun drainSteering(session: ActiveSession): String? = synchronized(lock) {
        if (session.steeringQueue.isEmpty()) return null
        val combined = buildList {
            while (session.steeringQueue.isNotEmpty()) {
                add(session.steeringQueue.removeFirst())
            }
        }.joinToString("；")
        combined.takeIf { it.isNotBlank() }
    }

    private fun nextTaskId(): String = "skydive-${taskCounter.incrementAndGet()}"
}
