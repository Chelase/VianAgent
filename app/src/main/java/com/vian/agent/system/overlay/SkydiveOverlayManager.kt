package com.vian.agent.system.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.moss.MossSessionPhase
import com.vian.agent.core.skydive.SkydiveAnnotation
import com.vian.agent.core.skydive.SkydiveConfirmRequest
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.skydive.SkydivePhase
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 原生 Android `WindowManager` 玻璃悬浮层与控制胶囊管理器（`TYPE_APPLICATION_OVERLAY`）。
 *
 * 采用轻量级原生 `View` + `Canvas` 实现（不在 Service 内嵌 `ComposeView`，规避 AAOS
 * `ViewTreeLifecycleOwner` 缺失导致的崩溃），并在每次挂载前校验 `Settings.canDrawOverlays`，
 * 未授权时平滑静默降级，绝不抛出未捕获异常。
 *
 * - **Window 1（全屏非阻塞标注画布）**：`FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`，绘制发光边栏、
 *   目标元素高亮框、点击波纹准星与滑动矢量箭头；`screencap` 截图前可通过
 *   [setAnnotationsSuppressed] / [hideAnnotationsTemporarily] 瞬时隐藏。
 * - **Window 2（可拖拽悬浮状态胶囊 + 触控确认卡）**：默认停靠顶部安全区（`y = 92dp`，
 *   避开实测 1920x1080 车机顶部 80px 状态栏、左侧 88px 导航栏与底部 88px 空调栏），
 *   所有交互按钮触控高度严格 `>= 72dp`（160dpi 下 `>= 72px`）。
 */
class SkydiveOverlayManager(
    context: Context,
    private val onStopSkydive: () -> Unit,
    private val onConfirmSkydive: (String, Boolean) -> Unit,
    private val onToggleMossMute: () -> Unit,
    private val onStopMossLive: () -> Unit,
) {
    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager: WindowManager? =
        appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    @Volatile
    private var latestSkydive: SkydiveHudState = SkydiveHudState()

    @Volatile
    private var latestMoss: MossLiveUiState = MossLiveUiState()

    @Volatile
    private var annotationsSuppressed: Boolean = false

    private val renderScheduled = AtomicBoolean(false)
    private val renderRunnable = Runnable {
        renderScheduled.set(false)
        applyStateOnMain()
    }

    // Window 1: 全屏非阻塞玻璃标注画布
    private var annotationView: SkydiveAnnotationCanvasView? = null
    private var annotationAttached: Boolean = false

    // Window 2: 可拖拽状态胶囊与敏感操作触控确认卡
    private var pillBundle: FloatingPillBundle? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var pillAttached: Boolean = false
    private var lastHandledConfirmId: String? = null

    /** 检查悬浮窗权限，未授权时返回 false。 */
    fun canDrawOverlay(): Boolean = runCatching {
        Settings.canDrawOverlays(appContext)
    }.getOrDefault(false)

    /** 任意线程安全调用：更新 Skydive HUD 与 MOSS-Live 语音状态并合并调度到主线程刷新。 */
    fun updateState(skydiveState: SkydiveHudState, mossState: MossLiveUiState) {
        latestSkydive = skydiveState
        latestMoss = mossState
        if (renderScheduled.compareAndSet(false, true)) {
            mainHandler.post(renderRunnable)
        }
    }

    /** 截图前瞬时隐藏标注层，避免 `screencap` 拍入叠加框线；等待约 50ms 保证合成帧刷新。 */
    suspend fun setAnnotationsSuppressed(suppressed: Boolean) {
        withContext(Dispatchers.Main) {
            annotationsSuppressed = suppressed
            applyStateOnMain()
        }
        if (suppressed) {
            delay(FRAME_SYNC_DELAY_MS)
        }
    }

    /** [setAnnotationsSuppressed] 的语义化便捷封装：截图前调用。 */
    suspend fun hideAnnotationsTemporarily() {
        setAnnotationsSuppressed(true)
    }

    /** [setAnnotationsSuppressed] 的语义化便捷封装：截图后调用。 */
    suspend fun restoreAnnotations() {
        setAnnotationsSuppressed(false)
    }

    /** 移除所有悬浮窗并停止动画资源（任意线程安全）。 */
    fun dismissAll() {
        latestSkydive = SkydiveHudState()
        latestMoss = MossLiveUiState()
        annotationsSuppressed = false
        mainHandler.removeCallbacks(renderRunnable)
        renderScheduled.set(false)
        if (Looper.myLooper() == Looper.getMainLooper()) {
            detachAllOnMain()
        } else {
            mainHandler.post { detachAllOnMain() }
        }
    }

    private fun applyStateOnMain() {
        if (!canDrawOverlay() || windowManager == null) {
            detachAllOnMain()
            return
        }

        val skydive = latestSkydive
        val moss = latestMoss
        val skydiveActive = skydive.phase.isActive
        val showCanvas = skydiveActive && !annotationsSuppressed
        val showPill = skydiveActive || moss.isSessionActive

        // 1. 更新全屏非阻塞标注层
        if (showCanvas) {
            val view = ensureAnnotationWindowAttached()
            if (view != null) {
                view.visibility = View.VISIBLE
                view.updateState(skydive)
            }
        } else {
            val view = annotationView
            if (view != null && annotationAttached) {
                if (skydiveActive && annotationsSuppressed) {
                    // 仅瞬时隐藏供截图，保留窗口避免重挂载闪烁
                    view.stopAnimation()
                    view.visibility = View.GONE
                    view.invalidate()
                } else {
                    detachAnnotationWindowOnMain()
                }
            }
        }

        // 2. 更新可交互悬浮状态胶囊 + 触控确认卡片
        if (showPill) {
            val bundle = ensurePillWindowAttached()
            if (bundle != null) {
                bundle.bind(skydive, moss)
                clampPillPositionOnMain()
            }
        } else {
            detachPillWindowOnMain()
        }
    }

    private fun ensureAnnotationWindowAttached(): SkydiveAnnotationCanvasView? {
        val wm = windowManager ?: return null
        val existing = annotationView
        if (existing != null && annotationAttached) {
            return existing
        }

        val view = existing ?: SkydiveAnnotationCanvasView(appContext).also { annotationView = it }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }

        val attached = runCatching {
            wm.addView(view, params)
            true
        }.getOrDefault(false)

        annotationAttached = attached
        return if (attached) view else null
    }

    private fun ensurePillWindowAttached(): FloatingPillBundle? {
        val wm = windowManager ?: return null
        val existing = pillBundle
        if (existing != null && pillAttached) {
            return existing
        }

        val bundle = existing ?: createFloatingPillBundle().also { pillBundle = it }
        val params = pillParams ?: WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(DEFAULT_PILL_TOP_DP)
            fitInsetsTypes = 0
        }.also { pillParams = it }

        val attached = runCatching {
            wm.addView(bundle.root, params)
            true
        }.getOrDefault(false)

        pillAttached = attached
        return if (attached) bundle else null
    }

    private fun detachAnnotationWindowOnMain() {
        val wm = windowManager
        val view = annotationView
        view?.stopAnimation()
        if (wm != null && view != null && annotationAttached) {
            runCatching { wm.removeViewImmediate(view) }
        }
        annotationAttached = false
        annotationView = null
    }

    private fun detachPillWindowOnMain() {
        val wm = windowManager
        val bundle = pillBundle
        bundle?.orbView?.stopAnimation()
        if (wm != null && bundle != null && pillAttached) {
            runCatching { wm.removeViewImmediate(bundle.root) }
        }
        pillAttached = false
        pillBundle = null
        lastHandledConfirmId = null
    }

    private fun detachAllOnMain() {
        detachAnnotationWindowOnMain()
        detachPillWindowOnMain()
    }

    private fun clampPillPositionOnMain() {
        val wm = windowManager ?: return
        val bundle = pillBundle ?: return
        val params = pillParams ?: return
        if (!pillAttached) return

        val metricsBounds = wm.currentWindowMetrics.bounds
        val displayW = metricsBounds.width().coerceAtLeast(1)
        val displayH = metricsBounds.height().coerceAtLeast(1)
        val viewW = bundle.root.width
        val viewH = bundle.root.height
        if (viewW <= 0 || viewH <= 0) return

        val safeTop = safeTopInsetPx(displayW, displayH)
        val safeLeft = safeLeftInsetPx(displayW, displayH)
        val safeBottom = safeBottomInsetPx(displayW, displayH)
        val margin = dp(12f)

        val minY = safeTop + margin
        val maxY = (displayH - safeBottom - viewH - margin).coerceAtLeast(minY)
        val minCenterX = safeLeft + margin + viewW / 2
        val maxCenterX = (displayW - margin - viewW / 2).coerceAtLeast(minCenterX)
        val minOffsetX = minCenterX - displayW / 2
        val maxOffsetX = maxCenterX - displayW / 2

        val clampedX = params.x.coerceIn(minOffsetX, maxOffsetX)
        val clampedY = params.y.coerceIn(minY, maxY)
        if (clampedX != params.x || clampedY != params.y) {
            params.x = clampedX
            params.y = clampedY
            runCatching { wm.updateViewLayout(bundle.root, params) }
        }
    }

    private fun createFloatingPillBundle(): FloatingPillBundle {
        val rootBackground = roundedDrawable(
            fillColor = COLOR_GLASS_BG,
            strokeColor = COLOR_GLASS_BORDER_CYAN,
            strokeWidthPx = dp(1.5f),
            radiusPx = dp(24f).toFloat(),
        )

        val root = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            background = rootBackground
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
            elevation = dp(8f).toFloat()
        }

        // 主状态行
        val topRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val orbView = StatusOrbView(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f)).apply {
                marginEnd = dp(14f)
            }
        }

        val textColumn = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(16f)
            }
        }

        val titleView = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(460f)
            minWidth = dp(180f)
        }

        val subtitleView = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(460f)
            visibility = View.GONE
            setPadding(0, dp(2f), 0, 0)
        }

        textColumn.addView(titleView)
        textColumn.addView(subtitleView)

        val buttonMinHeight = touchSafePx(72f)

        val stopSkydiveButton = createPillButton(
            text = "停止",
            fillColor = COLOR_STOP_RED,
            strokeColor = COLOR_STOP_RED_BORDER,
            textColor = Color.WHITE,
            minWidthPx = touchSafePx(104f),
            minHeightPx = buttonMinHeight,
        ).apply {
            visibility = View.GONE
            setOnClickListener { onStopSkydive() }
        }

        val muteMossButton = createPillButton(
            text = "静音",
            fillColor = COLOR_BUTTON_SECONDARY,
            strokeColor = COLOR_BUTTON_SECONDARY_BORDER,
            textColor = COLOR_TEXT_PRIMARY,
            minWidthPx = touchSafePx(96f),
            minHeightPx = buttonMinHeight,
        ).apply {
            visibility = View.GONE
            setOnClickListener { onToggleMossMute() }
        }

        val stopMossButton = createPillButton(
            text = "挂断",
            fillColor = COLOR_HANGUP_RED,
            strokeColor = COLOR_STOP_RED_BORDER,
            textColor = Color.WHITE,
            minWidthPx = touchSafePx(96f),
            minHeightPx = buttonMinHeight,
        ).apply {
            visibility = View.GONE
            setOnClickListener { onStopMossLive() }
        }

        topRow.addView(orbView)
        topRow.addView(textColumn)
        topRow.addView(stopSkydiveButton)
        topRow.addView(muteMossButton)
        topRow.addView(stopMossButton)
        root.addView(topRow)

        // 敏感操作触控确认卡片（仅当 pendingConfirm != null 时展开）
        val confirmDivider = View(appContext).apply {
            setBackgroundColor(COLOR_CONFIRM_BORDER)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1f).coerceAtLeast(1),
            ).apply {
                topMargin = dp(12f)
                bottomMargin = dp(12f)
            }
            visibility = View.GONE
        }

        val confirmCard = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(
                fillColor = COLOR_CONFIRM_BG,
                strokeColor = COLOR_CONFIRM_BORDER,
                strokeWidthPx = dp(1.5f),
                radiusPx = dp(16f).toFloat(),
            )
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            visibility = View.GONE
        }

        val confirmHeader = TextView(appContext).apply {
            text = "敏感操作确认（需手动点击）"
            setTextColor(COLOR_AMBER_BRIGHT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val confirmSummary = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(640f)
            setPadding(0, dp(6f), 0, 0)
        }

        val confirmReason = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(640f)
            setPadding(0, dp(4f), 0, 0)
        }

        val confirmButtonsRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(14f)
            }
        }

        val denyButton = createPillButton(
            text = "取消",
            fillColor = COLOR_BUTTON_SECONDARY,
            strokeColor = COLOR_BUTTON_SECONDARY_BORDER,
            textColor = COLOR_TEXT_PRIMARY,
            minWidthPx = touchSafePx(140f),
            minHeightPx = buttonMinHeight,
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12f)
            }
        }

        val allowButton = createPillButton(
            text = "允许执行",
            fillColor = COLOR_ALLOW_COBALT,
            strokeColor = COLOR_ALLOW_COBALT_BORDER,
            textColor = Color.WHITE,
            minWidthPx = touchSafePx(160f),
            minHeightPx = buttonMinHeight,
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        confirmButtonsRow.addView(denyButton)
        confirmButtonsRow.addView(allowButton)

        confirmCard.addView(confirmHeader)
        confirmCard.addView(confirmSummary)
        confirmCard.addView(confirmReason)
        confirmCard.addView(confirmButtonsRow)

        root.addView(confirmDivider)
        root.addView(confirmCard)

        // 支持平滑拖拽胶囊（在安全视区边界内）
        attachDragListener(root)

        return FloatingPillBundle(
            root = root,
            rootBackground = rootBackground,
            orbView = orbView,
            titleView = titleView,
            subtitleView = subtitleView,
            stopSkydiveButton = stopSkydiveButton,
            muteMossButton = muteMossButton,
            stopMossButton = stopMossButton,
            confirmDivider = confirmDivider,
            confirmCard = confirmCard,
            confirmSummary = confirmSummary,
            confirmReason = confirmReason,
            denyButton = denyButton,
            allowButton = allowButton,
        )
    }

    private fun createPillButton(
        text: String,
        fillColor: Int,
        strokeColor: Int,
        textColor: Int,
        minWidthPx: Int,
        minHeightPx: Int,
    ): TextView = TextView(appContext).apply {
        this.text = text
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        gravity = Gravity.CENTER
        minWidth = minWidthPx
        minHeight = minHeightPx
        setPadding(dp(20f), dp(10f), dp(20f), dp(10f))
        background = roundedDrawable(
            fillColor = fillColor,
            strokeColor = strokeColor,
            strokeWidthPx = dp(1.2f),
            radiusPx = dp(16f).toFloat(),
        )
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            marginStart = dp(10f)
        }
    }

    private fun attachDragListener(target: View) {
        val touchSlop = ViewConfiguration.get(appContext).scaledTouchSlop
        var startRawX = 0f
        var startRawY = 0f
        var startParamX = 0
        var startParamY = 0
        var dragging = false

        target.setOnTouchListener { v, event ->
            val wm = windowManager ?: return@setOnTouchListener false
            val params = pillParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startParamX = params.x
                    startParamY = params.y
                    dragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - startRawX).roundToInt()
                    val dy = (event.rawY - startRawY).roundToInt()
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()) >= touchSlop) {
                        dragging = true
                    }
                    if (dragging && pillAttached) {
                        val bounds = wm.currentWindowMetrics.bounds
                        val displayW = bounds.width().coerceAtLeast(1)
                        val displayH = bounds.height().coerceAtLeast(1)
                        val viewW = v.width.coerceAtLeast(1)
                        val viewH = v.height.coerceAtLeast(1)
                        val safeTop = safeTopInsetPx(displayW, displayH)
                        val safeLeft = safeLeftInsetPx(displayW, displayH)
                        val safeBottom = safeBottomInsetPx(displayW, displayH)
                        val margin = dp(12f)

                        val minY = safeTop + margin
                        val maxY = (displayH - safeBottom - viewH - margin).coerceAtLeast(minY)
                        val minCenterX = safeLeft + margin + viewW / 2
                        val maxCenterX = (displayW - margin - viewW / 2).coerceAtLeast(minCenterX)
                        val minOffsetX = minCenterX - displayW / 2
                        val maxOffsetX = maxCenterX - displayW / 2

                        params.x = (startParamX + dx).coerceIn(minOffsetX, maxOffsetX)
                        params.y = (startParamY + dy).coerceIn(minY, maxY)
                        runCatching { wm.updateViewLayout(v, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        v.performClick()
                    }
                    dragging = false
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    true
                }

                else -> false
            }
        }
    }

    private fun FloatingPillBundle.bind(skydive: SkydiveHudState, moss: MossLiveUiState) {
        val skydiveActive = skydive.phase.isActive
        val mossActive = moss.isSessionActive
        val pendingConfirm: SkydiveConfirmRequest? = skydive.pendingConfirm

        // 边框颜色随状态语义变化
        val borderColor = when {
            pendingConfirm != null -> COLOR_AMBER
            moss.phase == MossSessionPhase.ERROR || skydive.phase == SkydivePhase.FAILED -> COLOR_ROSE
            moss.isAssistantSpeaking -> COLOR_EMERALD
            skydive.phase == SkydivePhase.ACTING -> COLOR_AMBER
            else -> COLOR_GLASS_BORDER_CYAN
        }
        rootBackground.setStroke(dp(1.5f).coerceAtLeast(1), borderColor)

        // 光球颜色与电平脉动
        val orbColor = when {
            moss.phase == MossSessionPhase.ERROR || skydive.phase == SkydivePhase.FAILED -> COLOR_ROSE
            pendingConfirm != null || skydive.phase == SkydivePhase.ACTING -> COLOR_AMBER
            moss.isAssistantSpeaking || skydive.phase == SkydivePhase.STEERING -> COLOR_EMERALD
            moss.isMuted || moss.isSuspendedByFocus -> COLOR_AMBER
            mossActive || skydiveActive -> COLOR_CYAN
            else -> COLOR_SLATE
        }
        val audioLevel = max(moss.inputLevel, moss.outputLevel).coerceIn(0f, 1f)
        orbView.update(
            color = orbColor,
            level = audioLevel,
            animated = skydiveActive || mossActive,
        )

        // 主状态文案
        titleView.text = buildPrimaryStatusLine(skydive, moss)

        // 实时字幕 / 副标题
        val subtitle = buildSubtitleLine(skydive, moss)
        if (subtitle.isNotBlank()) {
            subtitleView.text = subtitle
            subtitleView.visibility = View.VISIBLE
        } else {
            subtitleView.visibility = View.GONE
        }

        // 操作按钮显隐与态更新
        stopSkydiveButton.visibility = if (skydiveActive) View.VISIBLE else View.GONE
        muteMossButton.visibility = if (mossActive) View.VISIBLE else View.GONE
        stopMossButton.visibility = if (mossActive) View.VISIBLE else View.GONE

        if (mossActive) {
            if (moss.isMuted) {
                muteMossButton.text = "开麦"
                muteMossButton.background = roundedDrawable(
                    fillColor = COLOR_MUTED_AMBER_BG,
                    strokeColor = COLOR_AMBER,
                    strokeWidthPx = dp(1.2f),
                    radiusPx = dp(16f).toFloat(),
                )
            } else {
                muteMossButton.text = "静音"
                muteMossButton.background = roundedDrawable(
                    fillColor = COLOR_BUTTON_SECONDARY,
                    strokeColor = COLOR_BUTTON_SECONDARY_BORDER,
                    strokeWidthPx = dp(1.2f),
                    radiusPx = dp(16f).toFloat(),
                )
            }
        }

        // 敏感操作触控确认卡片
        if (pendingConfirm != null) {
            confirmDivider.visibility = View.VISIBLE
            confirmCard.visibility = View.VISIBLE
            confirmSummary.text = pendingConfirm.actionSummary.ifBlank { "敏感操作需要确认" }
            if (pendingConfirm.reason.isNotBlank()) {
                confirmReason.text = pendingConfirm.reason
                confirmReason.visibility = View.VISIBLE
            } else {
                confirmReason.visibility = View.GONE
            }
            val confirmId = pendingConfirm.id
            denyButton.setOnClickListener {
                if (lastHandledConfirmId != confirmId) {
                    lastHandledConfirmId = confirmId
                    onConfirmSkydive(confirmId, false)
                }
            }
            allowButton.setOnClickListener {
                if (lastHandledConfirmId != confirmId) {
                    lastHandledConfirmId = confirmId
                    onConfirmSkydive(confirmId, true)
                }
            }
        } else {
            lastHandledConfirmId = null
            confirmDivider.visibility = View.GONE
            confirmCard.visibility = View.GONE
        }
    }

    private fun buildPrimaryStatusLine(skydive: SkydiveHudState, moss: MossLiveUiState): String {
        if (skydive.phase.isActive) {
            val stepPart = if (skydive.currentStep > 0 && skydive.maxSteps > 0) {
                " ${skydive.currentStep}/${skydive.maxSteps}"
            } else {
                ""
            }
            val detail = skydive.statusText.trim().ifBlank { skydivePhaseLabel(skydive.phase) }
            return "Skydive$stepPart · $detail"
        }
        val mossPhaseLabel = mossPhaseLabel(moss)
        return "MOSS 实时语音 · $mossPhaseLabel"
    }

    private fun buildSubtitleLine(skydive: SkydiveHudState, moss: MossLiveUiState): String {
        if (moss.isSessionActive) {
            if (moss.isAssistantSpeaking && moss.liveAssistantTranscript.isNotBlank()) {
                return "维安：${moss.liveAssistantTranscript.trim()}"
            }
            if (moss.liveUserTranscript.isNotBlank()) {
                return "我：${moss.liveUserTranscript.trim()}"
            }
            if (moss.liveAssistantTranscript.isNotBlank()) {
                return "维安：${moss.liveAssistantTranscript.trim()}"
            }
            if (!moss.activeToolName.isNullOrBlank()) {
                return "正在调用：${moss.activeToolName}"
            }
        }
        if (skydive.phase.isActive && skydive.goal.isNotBlank()) {
            val mossSuffix = if (moss.isSessionActive) " · 语音${mossPhaseLabel(moss)}" else ""
            return "目标：${skydive.goal.trim()}$mossSuffix"
        }
        return moss.errorMessage?.takeIf { it.isNotBlank() }
            ?: moss.statusMessage.trim()
    }

    private fun skydivePhaseLabel(phase: SkydivePhase): String = when (phase) {
        SkydivePhase.IDLE -> "空闲"
        SkydivePhase.PLANNING -> "正在规划"
        SkydivePhase.OBSERVING -> "正在识别屏幕"
        SkydivePhase.ACTING -> "正在执行操作"
        SkydivePhase.WAITING_CONFIRMATION -> "等待手动确认"
        SkydivePhase.STEERING -> "正在接收纠偏"
        SkydivePhase.COMPLETED -> "已完成"
        SkydivePhase.STOPPED -> "已停止"
        SkydivePhase.FAILED -> "执行失败"
    }

    private fun mossPhaseLabel(moss: MossLiveUiState): String = when {
        moss.isSuspendedByFocus -> "焦点暂停"
        moss.isMuted -> "已静音"
        moss.phase == MossSessionPhase.CONNECTING -> "连接中"
        moss.phase == MossSessionPhase.RECONNECTING -> "重连中"
        moss.phase == MossSessionPhase.PAUSED -> "已暂停"
        moss.phase == MossSessionPhase.CLOSING -> "正在断开"
        moss.phase == MossSessionPhase.ERROR -> "连接异常"
        moss.isAssistantSpeaking -> "正在播报"
        moss.isUserSpeaking -> "聆听说话中"
        moss.phase == MossSessionPhase.READY -> "聆听中"
        else -> "待机"
    }

    private fun roundedDrawable(
        fillColor: Int,
        strokeColor: Int,
        strokeWidthPx: Int,
        radiusPx: Float,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(fillColor)
        setStroke(strokeWidthPx.coerceAtLeast(1), strokeColor)
        cornerRadius = radiusPx
    }

    private fun safeTopInsetPx(displayW: Int, displayH: Int): Int =
        if (isAutomotiveLandscapeHeadUnit(displayW, displayH)) dp(OEM_TOP_BAR_DP) else 0

    private fun safeLeftInsetPx(displayW: Int, displayH: Int): Int =
        if (isAutomotiveLandscapeHeadUnit(displayW, displayH)) dp(OEM_LEFT_BAR_DP) else 0

    private fun safeBottomInsetPx(displayW: Int, displayH: Int): Int =
        if (isAutomotiveLandscapeHeadUnit(displayW, displayH)) dp(OEM_BOTTOM_BAR_DP) else 0

    private fun isAutomotiveLandscapeHeadUnit(displayW: Int, displayH: Int): Boolean =
        displayW >= 1400 && displayH >= 800

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            appContext.resources.displayMetrics,
        ).roundToInt()

    private fun touchSafePx(dpValue: Float): Int =
        max(dp(dpValue), dpValue.roundToInt())

    private class FloatingPillBundle(
        val root: LinearLayout,
        val rootBackground: GradientDrawable,
        val orbView: StatusOrbView,
        val titleView: TextView,
        val subtitleView: TextView,
        val stopSkydiveButton: TextView,
        val muteMossButton: TextView,
        val stopMossButton: TextView,
        val confirmDivider: View,
        val confirmCard: LinearLayout,
        val confirmSummary: TextView,
        val confirmReason: TextView,
        val denyButton: TextView,
        val allowButton: TextView,
    )

    /** 胶囊左侧实时音频/状态光球（随 input/output 电平与呼吸周期柔和脉动）。 */
    private inner class StatusOrbView(context: Context) : View(context) {
        private var orbColor: Int = COLOR_CYAN
        private var targetLevel: Float = 0f
        private var smoothedLevel: Float = 0f
        private var phaseProgress: Float = 0f
        private var animator: ValueAnimator? = null

        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2f).toFloat()
        }
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(120, 255, 255, 255)
        }

        fun update(color: Int, level: Float, animated: Boolean) {
            orbColor = color
            targetLevel = level.coerceIn(0f, 1f)
            smoothedLevel = smoothedLevel * 0.65f + targetLevel * 0.35f
            if (animated && ValueAnimator.areAnimatorsEnabled()) {
                ensureAnimationRunning()
            } else {
                stopAnimation()
                invalidate()
            }
        }

        private fun ensureAnimationRunning() {
            if (animator?.isRunning == true) return
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1600L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { anim ->
                    phaseProgress = anim.animatedValue as Float
                    smoothedLevel = smoothedLevel * 0.85f + targetLevel * 0.15f
                    invalidate()
                }
                start()
            }
        }

        fun stopAnimation() {
            animator?.cancel()
            animator = null
        }

        override fun onDetachedFromWindow() {
            stopAnimation()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width * 0.5f
            val cy = height * 0.5f
            val maxR = minOf(cx, cy) - dp(2f)
            if (maxR <= 0f) return

            val breath = 0.5f + 0.5f * sin(phaseProgress * 2.0 * PI).toFloat()
            val energy = (smoothedLevel * 0.7f + breath * 0.3f).coerceIn(0f, 1f)

            val outerR = maxR * (0.68f + 0.30f * energy)
            haloPaint.color = withAlpha(orbColor, (44 + 70 * energy).roundToInt())
            canvas.drawCircle(cx, cy, outerR, haloPaint)

            val ringR = maxR * (0.56f + 0.18f * breath)
            ringPaint.color = withAlpha(orbColor, (120 + 95 * (1f - breath)).roundToInt())
            canvas.drawCircle(cx, cy, ringR, ringPaint)

            val coreR = maxR * (0.40f + 0.12f * smoothedLevel)
            corePaint.color = orbColor
            canvas.drawCircle(cx, cy, coreR, corePaint)

            canvas.drawCircle(cx - coreR * 0.28f, cy - coreR * 0.28f, coreR * 0.24f, highlightPaint)
        }
    }

    /** 全屏非阻塞玻璃标注画布（边框光效 + HighlightBox / TapRipple / SwipeVector）。 */
    private inner class SkydiveAnnotationCanvasView(context: Context) : View(context) {
        private var state: SkydiveHudState = SkydiveHudState()
        private var animProgress: Float = 0f
        private var animator: ValueAnimator? = null

        private val frameGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val frameEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val boxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val boxHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val boxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val vectorGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val vectorLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val arrowFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = COLOR_BADGE_BG
        }
        private val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.5f).toFloat()
        }
        private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                15f,
                appContext.resources.displayMetrics,
            )
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        private val tmpRect = RectF()
        private val badgeRect = RectF()
        private val arrowPath = Path()

        fun updateState(newState: SkydiveHudState) {
            state = newState
            if (newState.phase.isActive && ValueAnimator.areAnimatorsEnabled()) {
                ensureAnimationRunning()
            } else {
                stopAnimation()
            }
            invalidate()
        }

        private fun ensureAnimationRunning() {
            if (animator?.isRunning == true) return
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1500L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { anim ->
                    animProgress = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stopAnimation() {
            animator?.cancel()
            animator = null
        }

        override fun onDetachedFromWindow() {
            stopAnimation()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (width <= 0 || height <= 0 || !state.phase.isActive) return

            val accent = when (state.phase) {
                SkydivePhase.WAITING_CONFIRMATION -> COLOR_AMBER
                SkydivePhase.STEERING -> COLOR_EMERALD
                else -> COLOR_CYAN
            }

            drawLuminousEdgeFrame(canvas, accent)

            when (val annotation = state.annotation) {
                null -> Unit
                is SkydiveAnnotation.HighlightBox -> drawHighlightBox(canvas, annotation, accent)
                is SkydiveAnnotation.TapRipple -> drawTapRipple(canvas, annotation, accent)
                is SkydiveAnnotation.SwipeVector -> drawSwipeVector(canvas, annotation, accent)
            }
        }

        private fun drawLuminousEdgeFrame(canvas: Canvas, accentColor: Int) {
            val safeLeft = safeLeftInsetPx(width, height).toFloat()
            val safeTop = safeTopInsetPx(width, height).toFloat()
            val safeBottom = safeBottomInsetPx(width, height).toFloat()
            val inset = dp(4f).toFloat()
            val breath = 0.65f + 0.35f * sin(animProgress * 2.0 * PI).toFloat()

            tmpRect.set(
                safeLeft + inset,
                safeTop + inset,
                width - inset,
                height - safeBottom - inset,
            )
            val corner = dp(18f).toFloat()

            // 外层柔和光晕
            frameGlowPaint.strokeWidth = dp(12f).toFloat()
            frameGlowPaint.color = withAlpha(accentColor, (36 * breath).roundToInt())
            canvas.drawRoundRect(tmpRect, corner, corner, frameGlowPaint)

            // 中层发光带
            frameGlowPaint.strokeWidth = dp(6f).toFloat()
            frameGlowPaint.color = withAlpha(accentColor, (72 * breath).roundToInt())
            canvas.drawRoundRect(tmpRect, corner, corner, frameGlowPaint)

            // 锐利细边框
            frameEdgePaint.strokeWidth = dp(2.2f).toFloat()
            frameEdgePaint.color = withAlpha(accentColor, (170 + 60 * breath).roundToInt())
            canvas.drawRoundRect(tmpRect, corner, corner, frameEdgePaint)
        }

        private fun drawHighlightBox(
            canvas: Canvas,
            box: SkydiveAnnotation.HighlightBox,
            accentColor: Int,
        ) {
            if (box.bounds.isEmpty) return
            val l = box.bounds.left.toFloat().coerceIn(0f, width.toFloat())
            val t = box.bounds.top.toFloat().coerceIn(0f, height.toFloat())
            val r = box.bounds.right.toFloat().coerceIn(l + 4f, width.toFloat())
            val b = box.bounds.bottom.toFloat().coerceIn(t + 4f, height.toFloat())
            tmpRect.set(l, t, r, b)

            val corner = dp(12f).toFloat()
            val pulse = 0.7f + 0.3f * sin(animProgress * 2.0 * PI).toFloat()

            boxFillPaint.color = withAlpha(accentColor, (24 * pulse).roundToInt())
            canvas.drawRoundRect(tmpRect, corner, corner, boxFillPaint)

            boxHaloPaint.strokeWidth = dp(8f).toFloat()
            boxHaloPaint.color = withAlpha(accentColor, (64 * pulse).roundToInt())
            canvas.drawRoundRect(tmpRect, corner, corner, boxHaloPaint)

            boxStrokePaint.strokeWidth = dp(3f).toFloat()
            boxStrokePaint.color = accentColor
            canvas.drawRoundRect(tmpRect, corner, corner, boxStrokePaint)

            if (box.label.isNotBlank()) {
                val safeTop = safeTopInsetPx(width, height).toFloat()
                val placeBelow = (t - dp(44f)) < (safeTop + dp(12f))
                val anchorY = if (placeBelow) b + dp(10f) else t - dp(10f)
                drawLabelBadge(
                    canvas = canvas,
                    label = box.label,
                    anchorX = (l + r) * 0.5f,
                    anchorY = anchorY,
                    placeBelow = placeBelow,
                    borderColor = accentColor,
                )
            }
        }

        private fun drawTapRipple(
            canvas: Canvas,
            ripple: SkydiveAnnotation.TapRipple,
            accentColor: Int,
        ) {
            val cx = ripple.x.toFloat().coerceIn(0f, width.toFloat())
            val cy = ripple.y.toFloat().coerceIn(0f, height.toFloat())

            // 双同心扩散波纹
            val p1 = animProgress
            val p2 = (animProgress + 0.5f) % 1f
            drawSingleRippleRing(canvas, cx, cy, p1, accentColor)
            drawSingleRippleRing(canvas, cx, cy, p2, accentColor)

            // 十字准星与中心高亮圆点
            val crossOuter = dp(16f).toFloat()
            val crossInner = dp(6f).toFloat()
            ripplePaint.strokeWidth = dp(2.2f).toFloat()
            ripplePaint.color = withAlpha(Color.WHITE, 220)
            canvas.drawLine(cx - crossOuter, cy, cx - crossInner, cy, ripplePaint)
            canvas.drawLine(cx + crossInner, cy, cx + crossOuter, cy, ripplePaint)
            canvas.drawLine(cx, cy - crossOuter, cx, cy - crossInner, ripplePaint)
            canvas.drawLine(cx, cy + crossInner, cx, cy + crossOuter, ripplePaint)

            dotPaint.color = accentColor
            canvas.drawCircle(cx, cy, dp(7f).toFloat(), dotPaint)
            dotPaint.color = Color.WHITE
            canvas.drawCircle(cx, cy, dp(3f).toFloat(), dotPaint)

            if (ripple.label.isNotBlank()) {
                val safeTop = safeTopInsetPx(width, height).toFloat()
                val placeBelow = (cy - dp(68f)) < (safeTop + dp(12f))
                val anchorY = if (placeBelow) cy + dp(34f) else cy - dp(34f)
                drawLabelBadge(
                    canvas = canvas,
                    label = ripple.label,
                    anchorX = cx,
                    anchorY = anchorY,
                    placeBelow = placeBelow,
                    borderColor = accentColor,
                )
            }
        }

        private fun drawSingleRippleRing(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            progress: Float,
            accentColor: Int,
        ) {
            val radius = dp(14f) + dp(46f) * progress
            val alpha = ((1f - progress) * 210f).roundToInt().coerceIn(0, 255)
            ripplePaint.strokeWidth = (dp(3.5f) * (1f - progress * 0.5f)).coerceAtLeast(1.5f)
            ripplePaint.color = withAlpha(accentColor, alpha)
            canvas.drawCircle(cx, cy, radius, ripplePaint)
        }

        private fun drawSwipeVector(
            canvas: Canvas,
            swipe: SkydiveAnnotation.SwipeVector,
            accentColor: Int,
        ) {
            val x1 = swipe.x1.toFloat().coerceIn(0f, width.toFloat())
            val y1 = swipe.y1.toFloat().coerceIn(0f, height.toFloat())
            val x2 = swipe.x2.toFloat().coerceIn(0f, width.toFloat())
            val y2 = swipe.y2.toFloat().coerceIn(0f, height.toFloat())

            // 外层发光轨迹
            vectorGlowPaint.strokeWidth = dp(12f).toFloat()
            vectorGlowPaint.color = withAlpha(accentColor, 72)
            canvas.drawLine(x1, y1, x2, y2, vectorGlowPaint)

            // 主矢量线
            vectorLinePaint.strokeWidth = dp(4f).toFloat()
            vectorLinePaint.color = accentColor
            canvas.drawLine(x1, y1, x2, y2, vectorLinePaint)

            // 起点圆点
            dotPaint.color = withAlpha(accentColor, 200)
            canvas.drawCircle(x1, y1, dp(7f).toFloat(), dotPaint)

            // 流动光点
            val tx = x1 + (x2 - x1) * animProgress
            val ty = y1 + (y2 - y1) * animProgress
            dotPaint.color = Color.WHITE
            canvas.drawCircle(tx, ty, dp(5.5f).toFloat(), dotPaint)

            // 终点方向箭头
            val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
            val headLen = dp(20f).toFloat()
            val headSpread = 0.45
            val ax = (x2 - headLen * cos(angle - headSpread)).toFloat()
            val ay = (y2 - headLen * sin(angle - headSpread)).toFloat()
            val bx = (x2 - headLen * cos(angle + headSpread)).toFloat()
            val by = (y2 - headLen * sin(angle + headSpread)).toFloat()

            arrowPath.reset()
            arrowPath.moveTo(x2, y2)
            arrowPath.lineTo(ax, ay)
            arrowPath.lineTo(bx, by)
            arrowPath.close()
            arrowFillPaint.color = accentColor
            canvas.drawPath(arrowPath, arrowFillPaint)

            if (swipe.label.isNotBlank()) {
                val midX = (x1 + x2) * 0.5f
                val midY = (y1 + y2) * 0.5f
                val safeTop = safeTopInsetPx(width, height).toFloat()
                val placeBelow = (midY - dp(44f)) < (safeTop + dp(12f))
                drawLabelBadge(
                    canvas = canvas,
                    label = swipe.label,
                    anchorX = midX,
                    anchorY = if (placeBelow) midY + dp(16f) else midY - dp(16f),
                    placeBelow = placeBelow,
                    borderColor = accentColor,
                )
            }
        }

        private fun drawLabelBadge(
            canvas: Canvas,
            label: String,
            anchorX: Float,
            anchorY: Float,
            placeBelow: Boolean,
            borderColor: Int,
        ) {
            val trimmed = label.trim().take(28)
            if (trimmed.isEmpty()) return

            val padH = dp(12f).toFloat()
            val padV = dp(7f).toFloat()
            val textW = badgeTextPaint.measureText(trimmed)
            val fm = badgeTextPaint.fontMetrics
            val textH = fm.descent - fm.ascent
            val pillW = textW + padH * 2f
            val pillH = textH + padV * 2f

            val safeLeft = safeLeftInsetPx(width, height).toFloat() + dp(12f)
            val safeRight = (width - dp(12f) - pillW).coerceAtLeast(safeLeft)
            val safeTop = safeTopInsetPx(width, height).toFloat() + dp(12f)
            val safeBottom = (height - safeBottomInsetPx(width, height) - dp(12f) - pillH)
                .coerceAtLeast(safeTop)

            val left = (anchorX - pillW * 0.5f).coerceIn(safeLeft, safeRight)
            val rawTop = if (placeBelow) anchorY else (anchorY - pillH)
            val top = rawTop.coerceIn(safeTop, safeBottom)

            badgeRect.set(left, top, left + pillW, top + pillH)
            val corner = dp(12f).toFloat()
            canvas.drawRoundRect(badgeRect, corner, corner, badgeBgPaint)
            badgeBorderPaint.color = borderColor
            canvas.drawRoundRect(badgeRect, corner, corner, badgeBorderPaint)

            val baseline = top + padV - fm.ascent
            canvas.drawText(trimmed, left + padH, baseline, badgeTextPaint)
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    companion object {
        // 实测 1920x1080 @ 160dpi 车机 OEM 常驻栏尺寸
        private const val OEM_TOP_BAR_DP = 80f
        private const val OEM_LEFT_BAR_DP = 88f
        private const val OEM_BOTTOM_BAR_DP = 88f
        private const val DEFAULT_PILL_TOP_DP = 92f
        private const val FRAME_SYNC_DELAY_MS = 55L

        // 暗色车机磨砂玻璃与语义高亮色（原生 View 层独立着色）
        private val COLOR_GLASS_BG = Color.argb(236, 10, 20, 38)
        private val COLOR_BADGE_BG = Color.argb(232, 11, 21, 40)
        private val COLOR_GLASS_BORDER_CYAN = Color.argb(190, 56, 189, 248)
        private val COLOR_CYAN = Color.rgb(56, 189, 248)
        private val COLOR_EMERALD = Color.rgb(52, 211, 153)
        private val COLOR_AMBER = Color.rgb(245, 158, 11)
        private val COLOR_AMBER_BRIGHT = Color.rgb(252, 211, 77)
        private val COLOR_ROSE = Color.rgb(251, 113, 133)
        private val COLOR_SLATE = Color.rgb(148, 163, 184)
        private val COLOR_TEXT_PRIMARY = Color.rgb(248, 250, 252)
        private val COLOR_TEXT_SECONDARY = Color.rgb(184, 204, 232)
        private val COLOR_STOP_RED = Color.rgb(220, 38, 38)
        private val COLOR_HANGUP_RED = Color.rgb(185, 28, 28)
        private val COLOR_STOP_RED_BORDER = Color.rgb(248, 113, 113)
        private val COLOR_BUTTON_SECONDARY = Color.rgb(30, 44, 70)
        private val COLOR_BUTTON_SECONDARY_BORDER = Color.rgb(71, 95, 138)
        private val COLOR_MUTED_AMBER_BG = Color.argb(220, 92, 58, 12)
        private val COLOR_CONFIRM_BG = Color.argb(140, 66, 46, 6)
        private val COLOR_CONFIRM_BORDER = Color.rgb(245, 158, 11)
        private val COLOR_ALLOW_COBALT = Color.rgb(37, 99, 235)
        private val COLOR_ALLOW_COBALT_BORDER = Color.rgb(147, 197, 253)
    }
}
