package com.vian.agent.core.skydive

/**
 * 界面卡死与循环振荡检测器。
 *
 * 按 `(topPackage, uiSignature)` 追踪近期观测指纹：
 * - 连续两次观测完全一致（unchanged 2x）-> 触发反思并强制视觉截图兜底；
 * - 出现 `A -> B -> A` 往返振荡 -> 触发反思并建议换路/返回；
 * - 连续停滞次数达到 [maxConsecutiveStalls] -> 硬中止，避免车机上死循环误点。
 */
class SkydiveStuckDetector(
    private val maxConsecutiveStalls: Int = 3,
) {
    init {
        require(maxConsecutiveStalls >= 1) { "maxConsecutiveStalls must be >= 1" }
    }

    sealed interface Assessment {
        data object Progress : Assessment
        data class StuckNeedsReflection(
            val hint: String,
            val forceVision: Boolean = true,
            val stallCount: Int,
        ) : Assessment

        data class HardStuckAbort(
            val reason: String,
            val stallCount: Int,
        ) : Assessment
    }

    private data class Fingerprint(
        val topPackage: String,
        val uiSignature: String,
    )

    private val history = ArrayDeque<Fingerprint>()
    private var consecutiveStalls = 0

    fun reset() {
        history.clear()
        consecutiveStalls = 0
    }

    fun recordAndAssess(topPackage: String, uiSignature: String): Assessment {
        val current = Fingerprint(topPackage.trim(), uiSignature.trim())
        val previous = history.lastOrNull()
        val beforePrevious = if (history.size >= 2) history[history.size - 2] else null

        val stallKind = when {
            previous != null && previous == current -> StallKind.UNCHANGED
            beforePrevious != null && beforePrevious == current && previous != current -> StallKind.OSCILLATING
            else -> null
        }

        history.addLast(current)
        while (history.size > MAX_HISTORY) {
            history.removeFirst()
        }

        if (stallKind == null) {
            consecutiveStalls = 0
            return Assessment.Progress
        }

        consecutiveStalls++
        if (consecutiveStalls >= maxConsecutiveStalls) {
            val reason = when (stallKind) {
                StallKind.UNCHANGED -> "界面连续 $consecutiveStalls 步未发生变化，已自动停止避免死循环"
                StallKind.OSCILLATING -> "检测到界面在页面间反复振荡（$consecutiveStalls 次），已自动停止"
            }
            return Assessment.HardStuckAbort(reason = reason, stallCount = consecutiveStalls)
        }

        val hint = when (stallKind) {
            StallKind.UNCHANGED ->
                "上一步操作后界面未发生变化（连续第 $consecutiveStalls 次停滞）。请改用截图视觉坐标、滚动列表、返回上一页或使用快捷动作重试，不要重复相同点击。"

            StallKind.OSCILLATING ->
                "检测到界面在两个状态间来回跳转（A↔B 振荡，第 $consecutiveStalls 次）。请改变策略：直接 launch_app、返回上一页、滚动或使用 ask_user 询问车主。"
        }
        return Assessment.StuckNeedsReflection(
            hint = hint,
            forceVision = true,
            stallCount = consecutiveStalls,
        )
    }

    private enum class StallKind {
        UNCHANGED,
        OSCILLATING,
    }

    private companion object {
        const val MAX_HISTORY = 12
    }
}
