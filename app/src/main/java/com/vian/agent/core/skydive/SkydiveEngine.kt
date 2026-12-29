package com.vian.agent.core.skydive

import com.vian.agent.core.llm.LlmImage
import com.vian.agent.core.llm.LlmMessage
import com.vian.agent.core.llm.LlmProvider
import com.vian.agent.core.llm.LlmRequest
import com.vian.agent.core.llm.LlmRole
import com.vian.agent.core.llm.LlmStreamChunk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Car Skydive 闭环执行引擎：`Plan -> Observe -> Act -> Verify`。
 *
 * 特点：
 * - 每阶段前检查取消与“车主优先”停机信号，实现毫秒级紧急中止；
 * - 混合感知：Layer-1 语义树优先，节点稀疏或卡滞时按需触发 Layer-2 JPEG + SoM 视觉截图，并自动跳过黑屏帧；
 * - 安全闸：硬禁令直接拦断；需确认操作在行驶中 fail-closed 拦截，驻车时仅接受触屏确认（超时默认拒绝）；
 * - 实时输出 [SkydiveHudState]（驱动悬浮胶囊与视觉标注）与 [SkydiveMilestone]（驱动 MOSS-Live 语音播报）。
 */
class SkydiveEngine(
    private val llmProvider: LlmProvider,
    private val devicePort: SkydiveDevicePort,
    private val config: SkydiveConfig = SkydiveConfig(),
    private val requestConfirmation: suspend (SkydiveConfirmRequest) -> Boolean = { false },
    private val onHudUpdate: (SkydiveHudState) -> Unit = {},
    private val onMilestone: (SkydiveMilestone) -> Unit = {},
    private val consumeSteering: () -> String? = { null },
    private val stopReasonProvider: () -> String? = { null },
    private val restrictedNow: () -> Boolean = { false },
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun run(
        taskId: String,
        goal: String,
        appHint: String? = null,
        isDriveRestricted: Boolean = false,
    ): SkydiveTaskResult {
        val trimmedGoal = goal.trim()
        if (trimmedGoal.isEmpty()) {
            return fail(
                taskId = taskId,
                goal = "",
                step = 0,
                backendLabel = "",
                lastApp = "",
                summary = "任务目标为空，无法启动 Skydive",
                error = "empty_goal",
            )
        }

        checkStopped(taskId, trimmedGoal, 0, "", "")?.let { return it }

        var backendLabel = ""
        emitHud(
            SkydiveHudState(
                phase = SkydivePhase.PLANNING,
                taskId = taskId,
                goal = trimmedGoal,
                currentStep = 0,
                maxSteps = config.maxSteps,
                statusText = "正在检查车机控制通道…",
                canSteer = true,
            ),
        )

        val backend = withTimeoutOrNull(config.stepTimeoutMs) { devicePort.backendInfo() }
            ?: return fail(
                taskId = taskId,
                goal = trimmedGoal,
                step = 0,
                backendLabel = "",
                lastApp = "",
                summary = "检查车机控制通道超时",
                error = "backend_timeout",
            )
        backendLabel = backend.modeLabel
        if (!backend.available) {
            return fail(
                taskId = taskId,
                goal = trimmedGoal,
                step = 0,
                backendLabel = backendLabel,
                lastApp = "",
                summary = "车机控制后端不可用：${backend.detail.ifBlank { backend.modeLabel }}",
                error = "backend_unavailable",
            )
        }

        onMilestone(
            SkydiveMilestone(
                taskId = taskId,
                type = SkydiveMilestoneType.STARTED,
                summary = "开始执行：$trimmedGoal",
                detail = backendLabel,
            ),
        )

        val stuckDetector = SkydiveStuckDetector(config.maxConsecutiveStalls)
        val history = mutableListOf<SkydiveStepRecord>()
        var forceVisionNext = false
        var pendingReflectionHint: String? = null
        var lastApp = ""
        var parseFailures = 0

        for (step in 1..config.maxSteps) {
            checkStopped(taskId, trimmedGoal, step - 1, backendLabel, lastApp)?.let { return it }

            val steering = consumeSteering()?.trim()?.takeIf { it.isNotEmpty() }
            if (steering != null) {
                stuckDetector.reset()
                pendingReflectionHint = null
                emitHud(
                    SkydiveHudState(
                        phase = SkydivePhase.STEERING,
                        taskId = taskId,
                        goal = trimmedGoal,
                        currentStep = step,
                        maxSteps = config.maxSteps,
                        statusText = "已收到新指示：${steering.take(20)}",
                        backendLabel = backendLabel,
                        canSteer = true,
                    ),
                )
                onMilestone(
                    SkydiveMilestone(
                        taskId = taskId,
                        type = SkydiveMilestoneType.STEERED,
                        summary = "按新指示调整：$steering",
                    ),
                )
            }

            // 1. OBSERVE (Layer-1 语义树 + 按需 Layer-2 视觉/SoM)
            emitHud(
                SkydiveHudState(
                    phase = SkydivePhase.OBSERVING,
                    taskId = taskId,
                    goal = trimmedGoal,
                    currentStep = step,
                    maxSteps = config.maxSteps,
                    statusText = "正在查看当前屏幕…",
                    backendLabel = backendLabel,
                    canSteer = true,
                ),
            )

            val wantInitialVision = forceVisionNext && config.enableVisionFallback
            var screen = withTimeoutOrNull(config.stepTimeoutMs) {
                devicePort.inspectScreen(includeScreenshot = wantInitialVision, drawSom = wantInitialVision)
            } ?: return fail(
                taskId = taskId,
                goal = trimmedGoal,
                step = step,
                backendLabel = backendLabel,
                lastApp = lastApp,
                summary = "获取当前屏幕状态超时",
                error = "observe_timeout",
            )
            forceVisionNext = false
            if (screen.topPackage.isNotBlank()) {
                lastApp = screen.topPackage
            }

            // 节点稀疏时自动触发 Layer-2 视觉 + SoM 兜底
            if (
                config.enableVisionFallback &&
                screen.screenshot == null &&
                screen.meaningfulNodeCount() < config.sparseNodeThreshold
            ) {
                val visionScreen = withTimeoutOrNull(config.stepTimeoutMs) {
                    devicePort.inspectScreen(includeScreenshot = true, drawSom = true)
                }
                if (visionScreen != null) {
                    screen = visionScreen
                    if (screen.topPackage.isNotBlank()) lastApp = screen.topPackage
                }
            }

            // 2. STUCK DETECTION
            val stuckAssessment = stuckDetector.recordAndAssess(
                topPackage = screen.topPackage,
                uiSignature = screen.effectiveSignature(),
            )
            when (stuckAssessment) {
                SkydiveStuckDetector.Assessment.Progress -> Unit

                is SkydiveStuckDetector.Assessment.StuckNeedsReflection -> {
                    pendingReflectionHint = listOfNotNull(pendingReflectionHint, stuckAssessment.hint)
                        .distinct()
                        .joinToString("\n")
                    if (stuckAssessment.forceVision && config.enableVisionFallback && screen.screenshot == null) {
                        val visionScreen = withTimeoutOrNull(config.stepTimeoutMs) {
                            devicePort.inspectScreen(includeScreenshot = true, drawSom = true)
                        }
                        if (visionScreen != null) {
                            screen = visionScreen
                        }
                    }
                }

                is SkydiveStuckDetector.Assessment.HardStuckAbort -> {
                    return fail(
                        taskId = taskId,
                        goal = trimmedGoal,
                        step = step - 1,
                        backendLabel = backendLabel,
                        lastApp = lastApp,
                        summary = stuckAssessment.reason,
                        error = "stuck_abort",
                    )
                }
            }

            checkStopped(taskId, trimmedGoal, step, backendLabel, lastApp)?.let { return it }

            // 3. DECIDE (调用多模态/文本 LLM)
            val rawShot = screen.screenshot
            val blackDetected = rawShot?.isLikelyBlack == true
            val usableShot = rawShot?.takeIf { it.isUsable }
            val userPrompt = SkydivePrompt.formatObservation(
                SkydiveObservationContext(
                    goal = trimmedGoal,
                    appHint = appHint,
                    step = step,
                    maxSteps = config.maxSteps,
                    screen = screen,
                    history = history.takeLast(config.maxHistoryEntries),
                    steeringInstruction = steering,
                    reflectionHint = pendingReflectionHint,
                    isDriveRestricted = isDriveRestricted || restrictedNow(),
                    hasScreenshot = usableShot != null,
                    blackScreenDetected = blackDetected,
                ),
            )
            val images = usableShot?.let {
                listOf(LlmImage(mimeType = it.mimeType, base64Data = it.jpegBase64))
            } ?: emptyList()

            val llmOutcome = callLlm(
                LlmRequest(
                    messages = listOf(
                        LlmMessage(LlmRole.System, SkydivePrompt.systemPrompt()),
                        LlmMessage(LlmRole.User, userPrompt, images = images),
                    ),
                    modelOverride = config.modelOverride,
                ),
            )
            checkStopped(taskId, trimmedGoal, step, backendLabel, lastApp)?.let { return it }

            val rawResponse = when (llmOutcome) {
                is LlmCallOutcome.Ok -> llmOutcome.text
                is LlmCallOutcome.TimedOut -> return fail(
                    taskId = taskId,
                    goal = trimmedGoal,
                    step = step,
                    backendLabel = backendLabel,
                    lastApp = lastApp,
                    summary = "模型推理超时，已停止执行",
                    error = "llm_timeout",
                )

                is LlmCallOutcome.Failed -> return fail(
                    taskId = taskId,
                    goal = trimmedGoal,
                    step = step,
                    backendLabel = backendLabel,
                    lastApp = lastApp,
                    summary = "模型推理失败：${llmOutcome.reason}",
                    error = "llm_failed",
                )
            }

            val decision = SkydivePrompt.parseDecision(rawResponse, screen)
            if (decision == null) {
                parseFailures++
                if (parseFailures >= MAX_CONSECUTIVE_PARSE_FAILURES) {
                    return fail(
                        taskId = taskId,
                        goal = trimmedGoal,
                        step = step,
                        backendLabel = backendLabel,
                        lastApp = lastApp,
                        summary = "模型连续返回无法解析的指令，已停止执行",
                        error = "invalid_model_output",
                    )
                }
                pendingReflectionHint = "上一次输出不是合法的动作 JSON，请严格只输出单个包含 action 与 params 的 JSON 对象。"
                continue
            }
            parseFailures = 0

            // 4. HANDLE NON-ACTING DECISIONS
            when (decision) {
                is SkydiveDecision.Finish -> {
                    emitHud(
                        SkydiveHudState(
                            phase = SkydivePhase.COMPLETED,
                            taskId = taskId,
                            goal = trimmedGoal,
                            currentStep = step,
                            maxSteps = config.maxSteps,
                            statusText = decision.summary,
                            backendLabel = backendLabel,
                            canSteer = false,
                        ),
                    )
                    onMilestone(
                        SkydiveMilestone(
                            taskId = taskId,
                            type = SkydiveMilestoneType.COMPLETED,
                            summary = decision.summary,
                        ),
                    )
                    return SkydiveTaskResult(
                        success = true,
                        summary = decision.summary,
                        stepsTaken = step,
                        lastApp = lastApp,
                    )
                }

                is SkydiveDecision.AskUser -> {
                    emitHud(
                        SkydiveHudState(
                            phase = SkydivePhase.COMPLETED,
                            taskId = taskId,
                            goal = trimmedGoal,
                            currentStep = step,
                            maxSteps = config.maxSteps,
                            statusText = decision.prompt,
                            backendLabel = backendLabel,
                            canSteer = false,
                        ),
                    )
                    onMilestone(
                        SkydiveMilestone(
                            taskId = taskId,
                            type = SkydiveMilestoneType.ASK_USER,
                            summary = decision.prompt,
                        ),
                    )
                    return SkydiveTaskResult(
                        success = false,
                        needsUserInput = true,
                        summary = decision.prompt,
                        stepsTaken = step,
                        lastApp = lastApp,
                    )
                }

                is SkydiveDecision.RequestVision -> {
                    if (config.enableVisionFallback && usableShot == null) {
                        forceVisionNext = true
                        pendingReflectionHint = null
                    } else {
                        pendingReflectionHint = "当前已提供截图或视觉兜底不可用，请直接输出具体操作或结束。"
                    }
                    continue
                }

                is SkydiveDecision.Perform -> {
                    // 5. RESOLVE TARGET NODE & COORDINATES
                    val resolvedNode = when (val a = decision.action) {
                        is SkydiveDeviceAction.TapElement -> screen.findNode(a.elementId)
                        is SkydiveDeviceAction.InputText -> a.elementId?.let { screen.findNode(it) }
                        else -> null
                    }
                    if (decision.action is SkydiveDeviceAction.TapElement && resolvedNode == null) {
                        history += SkydiveStepRecord(
                            step = step,
                            actionSummary = "tap_element(${decision.action.elementId})",
                            outcome = "失败：元素不在当前界面",
                            topPackage = screen.topPackage,
                        )
                        pendingReflectionHint = "元素 [${decision.action.elementId}] 不在当前界面中，请从最新列表重新选择或改用坐标。"
                        forceVisionNext = config.enableVisionFallback
                        continue
                    }

                    val resolvedAction = normalizeAction(decision.action, screen)
                    val actionDesc = describeAction(resolvedAction, resolvedNode)
                    val narration = decision.narration.ifBlank { actionDesc }
                    val annotation = buildAnnotation(resolvedAction, resolvedNode, narration)

                    // 6. SAFETY GATE (Hard Block / Drive Fail-Closed / Touch-Only Confirmation)
                    val verdict = withTimeoutOrNull(config.stepTimeoutMs) {
                        devicePort.checkSafety(
                            action = resolvedAction,
                            targetNode = resolvedNode,
                            topPackage = screen.topPackage,
                            isDriveRestricted = isDriveRestricted || restrictedNow(),
                        )
                    } ?: SkydiveSafetyVerdict.Block("安全校验超时（fail-closed）")

                    when (verdict) {
                        SkydiveSafetyVerdict.Allow -> Unit

                        is SkydiveSafetyVerdict.Block -> {
                            return fail(
                                taskId = taskId,
                                goal = trimmedGoal,
                                step = step,
                                backendLabel = backendLabel,
                                lastApp = lastApp,
                                summary = "操作已被安全策略拦截：${verdict.reason}",
                                error = "safety_blocked",
                            )
                        }

                        is SkydiveSafetyVerdict.RequireConfirm -> {
                            if (isDriveRestricted || restrictedNow()) {
                                return fail(
                                    taskId = taskId,
                                    goal = trimmedGoal,
                                    step = step,
                                    backendLabel = backendLabel,
                                    lastApp = lastApp,
                                    summary = "当前无法确认已安全驻车，请驻车后回到 Vian 重试",
                                    error = "drive_restricted",
                                )
                            }
                            val confirmRequest = SkydiveConfirmRequest(
                                id = "$taskId-confirm-$step",
                                actionSummary = verdict.actionSummary.ifBlank { actionDesc },
                                reason = verdict.reason,
                            )
                            emitHud(
                                SkydiveHudState(
                                    phase = SkydivePhase.WAITING_CONFIRMATION,
                                    taskId = taskId,
                                    goal = trimmedGoal,
                                    currentStep = step,
                                    maxSteps = config.maxSteps,
                                    statusText = "等待触屏确认：${confirmRequest.actionSummary}",
                                    annotation = annotation,
                                    pendingConfirm = confirmRequest,
                                    backendLabel = backendLabel,
                                    canSteer = true,
                                ),
                            )
                            onMilestone(
                                SkydiveMilestone(
                                    taskId = taskId,
                                    type = SkydiveMilestoneType.CONFIRM_REQUIRED,
                                    summary = "请在屏幕上点击确认：${confirmRequest.actionSummary}",
                                    detail = confirmRequest.reason,
                                ),
                            )

                            val approved = withTimeoutOrNull(config.confirmationTimeoutMs) {
                                requestConfirmation(confirmRequest)
                            } ?: false

                            checkStopped(taskId, trimmedGoal, step, backendLabel, lastApp)?.let { return it }

                            if (approved && restrictedNow()) {
                                return fail(
                                    taskId = taskId,
                                    goal = trimmedGoal,
                                    step = step,
                                    backendLabel = backendLabel,
                                    lastApp = lastApp,
                                    summary = "驻车状态已变化或不可用，已取消操作",
                                    error = "drive_restricted",
                                )
                            }
                            if (!approved) {
                                emitHud(
                                    SkydiveHudState(
                                        phase = SkydivePhase.STOPPED,
                                        taskId = taskId,
                                        goal = trimmedGoal,
                                        currentStep = step,
                                        maxSteps = config.maxSteps,
                                        statusText = "未获确认，已取消：${confirmRequest.actionSummary}",
                                        backendLabel = backendLabel,
                                        canSteer = false,
                                    ),
                                )
                                onMilestone(
                                    SkydiveMilestone(
                                        taskId = taskId,
                                        type = SkydiveMilestoneType.STOPPED,
                                        summary = "操作未获确认，已取消",
                                        detail = confirmRequest.actionSummary,
                                    ),
                                )
                                return SkydiveTaskResult(
                                    success = false,
                                    stoppedByUser = true,
                                    summary = "未获确认，已取消：${confirmRequest.actionSummary}",
                                    stepsTaken = step,
                                    lastApp = lastApp,
                                    error = "confirmation_denied",
                                )
                            }
                        }
                    }

                    checkStopped(taskId, trimmedGoal, step, backendLabel, lastApp)?.let { return it }

                    // 7. ACT
                    emitHud(
                        SkydiveHudState(
                            phase = SkydivePhase.ACTING,
                            taskId = taskId,
                            goal = trimmedGoal,
                            currentStep = step,
                            maxSteps = config.maxSteps,
                            statusText = narration,
                            annotation = annotation,
                            pendingConfirm = null,
                            backendLabel = backendLabel,
                            canSteer = true,
                        ),
                    )
                    onMilestone(
                        SkydiveMilestone(
                            taskId = taskId,
                            type = SkydiveMilestoneType.PROGRESS,
                            summary = narration,
                            detail = actionDesc,
                        ),
                    )

                    val outcome = withTimeoutOrNull(config.stepTimeoutMs) {
                        devicePort.execute(resolvedAction, resolvedNode)
                    } ?: SkydiveExecutionOutcome(success = false, error = "action_timeout", detail = "执行超时")

                    val outcomeLabel = if (outcome.success) {
                        outcome.detail.ifBlank { "成功" }
                    } else {
                        "失败：${outcome.error ?: outcome.detail.ifBlank { "未知错误" }}"
                    }
                    history += SkydiveStepRecord(
                        step = step,
                        actionSummary = actionDesc,
                        outcome = outcomeLabel,
                        topPackage = screen.topPackage,
                        narration = narration,
                    )

                    if (!outcome.success) {
                        pendingReflectionHint = "上一步「$actionDesc」执行失败（${outcome.error ?: outcome.detail}），请换用其他方式。"
                        forceVisionNext = config.enableVisionFallback
                    } else {
                        pendingReflectionHint = null
                    }

                    // 8. SETTLE DELAY
                    if (resolvedAction !is SkydiveDeviceAction.Wait && config.settleDelayMs > 0L) {
                        delayFn(config.settleDelayMs)
                    }
                }
            }
        }

        return fail(
            taskId = taskId,
            goal = trimmedGoal,
            step = config.maxSteps,
            backendLabel = backendLabel,
            lastApp = lastApp,
            summary = "已达到最大步数（${config.maxSteps}步）仍未完成任务",
            error = "max_steps_exceeded",
        )
    }

    private suspend fun checkStopped(
        taskId: String,
        goal: String,
        step: Int,
        backendLabel: String,
        lastApp: String,
    ): SkydiveTaskResult? {
        currentCoroutineContext().ensureActive()
        val reason = stopReasonProvider() ?: return null
        val summary = reason.ifBlank { "用户已停止操作" }
        onHudUpdate(
            SkydiveHudState(
                phase = SkydivePhase.STOPPED,
                taskId = taskId,
                goal = goal,
                currentStep = step,
                maxSteps = config.maxSteps,
                statusText = summary,
                backendLabel = backendLabel,
                canSteer = false,
            ),
        )
        return SkydiveTaskResult(
            success = false,
            stoppedByUser = true,
            summary = summary,
            stepsTaken = step,
            lastApp = lastApp,
            error = "stopped_by_user",
        )
    }

    private fun emitHud(state: SkydiveHudState) {
        if (stopReasonProvider() != null) return
        onHudUpdate(state)
    }

    private fun fail(
        taskId: String,
        goal: String,
        step: Int,
        backendLabel: String,
        lastApp: String,
        summary: String,
        error: String,
    ): SkydiveTaskResult {
        emitHud(
            SkydiveHudState(
                phase = SkydivePhase.FAILED,
                taskId = taskId,
                goal = goal,
                currentStep = step,
                maxSteps = config.maxSteps,
                statusText = summary,
                lastError = summary,
                backendLabel = backendLabel,
                canSteer = false,
            ),
        )
        onMilestone(
            SkydiveMilestone(
                taskId = taskId,
                type = SkydiveMilestoneType.FAILED,
                summary = summary,
                detail = error,
            ),
        )
        return SkydiveTaskResult(
            success = false,
            summary = summary,
            stepsTaken = step,
            lastApp = lastApp,
            error = error,
        )
    }

    private sealed interface LlmCallOutcome {
        data class Ok(val text: String) : LlmCallOutcome
        data object TimedOut : LlmCallOutcome
        data class Failed(val reason: String) : LlmCallOutcome
    }

    private suspend fun callLlm(request: LlmRequest): LlmCallOutcome {
        val result = withTimeoutOrNull(config.stepTimeoutMs) {
            val buffer = StringBuilder()
            var failure: Throwable? = null
            try {
                llmProvider.stream(request).collect { chunk ->
                    currentCoroutineContext().ensureActive()
                    when (chunk) {
                        is LlmStreamChunk.Text -> buffer.append(chunk.delta)
                        is LlmStreamChunk.ToolCallDelta -> Unit
                        LlmStreamChunk.Done -> Unit
                        is LlmStreamChunk.Failed -> failure = chunk.cause
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                failure = t
            }
            val err = failure
            if (err != null) {
                LlmCallOutcome.Failed(err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName)
            } else {
                LlmCallOutcome.Ok(buffer.toString())
            }
        }
        return result ?: LlmCallOutcome.TimedOut
    }

    private fun normalizeAction(
        action: SkydiveDeviceAction,
        screen: SkydiveScreenState,
    ): SkydiveDeviceAction = when (action) {
        is SkydiveDeviceAction.Tap -> {
            val (px, py) = SkydivePrompt.resolvePoint(
                action.x,
                action.y,
                action.normalized,
                screen.displayWidth,
                screen.displayHeight,
            )
            SkydiveDeviceAction.Tap(x = px, y = py, normalized = false)
        }

        is SkydiveDeviceAction.LongPress -> {
            val (px, py) = SkydivePrompt.resolvePoint(
                action.x,
                action.y,
                action.normalized,
                screen.displayWidth,
                screen.displayHeight,
            )
            SkydiveDeviceAction.LongPress(x = px, y = py, durationMs = action.durationMs, normalized = false)
        }

        is SkydiveDeviceAction.Swipe -> {
            val (x1, y1) = SkydivePrompt.resolvePoint(
                action.x1,
                action.y1,
                action.normalized,
                screen.displayWidth,
                screen.displayHeight,
            )
            val (x2, y2) = SkydivePrompt.resolvePoint(
                action.x2,
                action.y2,
                action.normalized,
                screen.displayWidth,
                screen.displayHeight,
            )
            SkydiveDeviceAction.Swipe(
                x1 = x1,
                y1 = y1,
                x2 = x2,
                y2 = y2,
                durationMs = action.durationMs,
                normalized = false,
            )
        }

        else -> action
    }

    private fun buildAnnotation(
        action: SkydiveDeviceAction,
        targetNode: SkydiveNode?,
        label: String,
    ): SkydiveAnnotation? = when (action) {
        is SkydiveDeviceAction.TapElement -> targetNode?.let {
            if (!it.bounds.isEmpty) {
                SkydiveAnnotation.HighlightBox(bounds = it.bounds, label = label)
            } else {
                null
            }
        }

        is SkydiveDeviceAction.Tap -> SkydiveAnnotation.TapRipple(x = action.x, y = action.y, label = label)
        is SkydiveDeviceAction.LongPress -> SkydiveAnnotation.TapRipple(x = action.x, y = action.y, label = label)
        is SkydiveDeviceAction.Swipe -> SkydiveAnnotation.SwipeVector(
            x1 = action.x1,
            y1 = action.y1,
            x2 = action.x2,
            y2 = action.y2,
            label = label,
        )

        is SkydiveDeviceAction.InputText -> targetNode?.takeIf { !it.bounds.isEmpty }?.let {
            SkydiveAnnotation.HighlightBox(bounds = it.bounds, label = label)
        }

        else -> null
    }

    private fun describeAction(
        action: SkydiveDeviceAction,
        targetNode: SkydiveNode?,
    ): String = when (action) {
        is SkydiveDeviceAction.TapElement -> "点击「${targetNode?.label ?: action.labelHint ?: "#${action.elementId}"}」"
        is SkydiveDeviceAction.Tap -> "点击 (${action.x}, ${action.y})"
        is SkydiveDeviceAction.LongPress -> "长按 (${action.x}, ${action.y})"
        is SkydiveDeviceAction.Swipe -> "滑动 (${action.x1},${action.y1})->(${action.x2},${action.y2})"
        is SkydiveDeviceAction.InputText -> "输入「${action.text.take(16)}」"
        is SkydiveDeviceAction.KeyEvent -> "按键 ${action.key}"
        is SkydiveDeviceAction.LaunchApp -> "打开 ${action.appQuery}"
        is SkydiveDeviceAction.OpenUri -> "打开链接 ${action.uri.take(32)}"
        is SkydiveDeviceAction.MediaControl -> "媒体控制 ${action.command.wire}"
        is SkydiveDeviceAction.Wait -> "等待 ${action.durationMs}ms"
    }

    private companion object {
        const val MAX_CONSECUTIVE_PARSE_FAILURES = 2
    }
}
