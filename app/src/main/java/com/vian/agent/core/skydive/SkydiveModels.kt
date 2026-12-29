package com.vian.agent.core.skydive

/** Car Skydive 闭环引擎运行参数。 */
data class SkydiveConfig(
    val maxSteps: Int = 12,
    val settleDelayMs: Long = 450L,
    val stepTimeoutMs: Long = 15_000L,
    val confirmationTimeoutMs: Long = 20_000L,
    val maxConsecutiveStalls: Int = 3,
    val enableVisionFallback: Boolean = true,
    val sparseNodeThreshold: Int = 4,
    val maxHistoryEntries: Int = 8,
    val modelOverride: String? = null,
)

/** Skydive HUD 与任务状态机阶段。 */
enum class SkydivePhase {
    IDLE,
    PLANNING,
    OBSERVING,
    ACTING,
    WAITING_CONFIRMATION,
    STEERING,
    COMPLETED,
    STOPPED,
    FAILED,
    ;

    val isActive: Boolean
        get() = this == PLANNING ||
            this == OBSERVING ||
            this == ACTING ||
            this == WAITING_CONFIRMATION ||
            this == STEERING
}

/** 投射到 Skydive Glass Overlay 上的实时视觉标注。 */
sealed interface SkydiveAnnotation {
    data class HighlightBox(val bounds: SkydiveBounds, val label: String = "") : SkydiveAnnotation
    data class TapRipple(val x: Int, val y: Int, val label: String = "") : SkydiveAnnotation
    data class SwipeVector(
        val x1: Int,
        val y1: Int,
        val x2: Int,
        val y2: Int,
        val label: String = "",
    ) : SkydiveAnnotation
}

/** 仅允许触屏点击确认的敏感操作请求（不接受语音“好的”直接放行）。 */
data class SkydiveConfirmRequest(
    val id: String,
    val actionSummary: String,
    val reason: String,
)

/** 驱动 Glass Overlay 与悬浮状态胶囊的完整 HUD 快照。 */
data class SkydiveHudState(
    val phase: SkydivePhase = SkydivePhase.IDLE,
    val taskId: String = "",
    val goal: String = "",
    val currentStep: Int = 0,
    val maxSteps: Int = 12,
    val statusText: String = "",
    val annotation: SkydiveAnnotation? = null,
    val pendingConfirm: SkydiveConfirmRequest? = null,
    val lastError: String? = null,
    val backendLabel: String = "",
    val canSteer: Boolean = false,
)

enum class SkydiveMilestoneType {
    STARTED,
    PROGRESS,
    CONFIRM_REQUIRED,
    STEERED,
    ASK_USER,
    COMPLETED,
    STOPPED,
    FAILED,
}

/** 推送给 MOSS-Live 或对话流的里程碑事件，用于实时语音播报进度。 */
data class SkydiveMilestone(
    val taskId: String,
    val type: SkydiveMilestoneType,
    val summary: String,
    val detail: String = "",
)

/** 单次 Skydive 任务的最终执行结果。 */
data class SkydiveTaskResult(
    val success: Boolean,
    val stoppedByUser: Boolean = false,
    val needsUserInput: Boolean = false,
    val summary: String,
    val stepsTaken: Int = 0,
    val lastApp: String = "",
    val error: String? = null,
)

/** 供模型回顾的近期单步执行记录。 */
data class SkydiveStepRecord(
    val step: Int,
    val actionSummary: String,
    val outcome: String,
    val topPackage: String,
    val narration: String = "",
)
