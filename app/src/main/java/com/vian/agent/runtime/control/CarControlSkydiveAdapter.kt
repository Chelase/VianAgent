package com.vian.agent.runtime.control

import com.vian.agent.core.control.CarControlBackend
import com.vian.agent.core.control.CapturedScreen
import com.vian.agent.core.control.ControlAction
import com.vian.agent.core.control.ControlActionResult
import com.vian.agent.core.control.ControlBackendStatus
import com.vian.agent.core.control.MediaCommand
import com.vian.agent.core.control.SafetyVerdict
import com.vian.agent.core.control.UiBounds
import com.vian.agent.core.control.UiTreeNode
import com.vian.agent.core.skydive.SkydiveBackendInfo
import com.vian.agent.core.skydive.SkydiveBounds
import com.vian.agent.core.skydive.SkydiveDeviceAction
import com.vian.agent.core.skydive.SkydiveDevicePort
import com.vian.agent.core.skydive.SkydiveExecutionOutcome
import com.vian.agent.core.skydive.SkydiveMediaCommand
import com.vian.agent.core.skydive.SkydiveNode
import com.vian.agent.core.skydive.SkydiveSafetyVerdict
import com.vian.agent.core.skydive.SkydiveScreenState
import com.vian.agent.core.skydive.SkydiveScreenshot
import java.util.Base64
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * 将解耦后的 `core/control` [CarControlBackend] 1:1 适配为 `core/skydive` [SkydiveDevicePort]。
 *
 * 截屏时通过 [onBeforeScreenshot] / [onAfterScreenshot]（`finally` + `NonCancellable`）协调
 * Glass Overlay 短暂隐去视觉标注，确保 `screencap` 永不把自身标注框拍进画面。
 */
class CarControlSkydiveAdapter(
    private val backend: CarControlBackend,
    private val onBeforeScreenshot: (suspend () -> Unit)? = null,
    private val onAfterScreenshot: (suspend () -> Unit)? = null,
    private val allowScreenshots: () -> Boolean = { true },
    private val safeViewportProvider: ((width: Int, height: Int) -> SkydiveBounds?)? = null,
) : SkydiveDevicePort {

    override suspend fun backendInfo(): SkydiveBackendInfo = backend.status().toSkydiveBackendInfo()

    override suspend fun inspectScreen(
        includeScreenshot: Boolean,
        drawSom: Boolean,
    ): SkydiveScreenState {
        val wantScreenshot = includeScreenshot && allowScreenshots()
        val inspection = if (wantScreenshot) {
            onBeforeScreenshot?.invoke()
            try {
                backend.inspectScreen(includeScreenshot = true, drawSom = drawSom)
            } finally {
                withContext(NonCancellable) {
                    onAfterScreenshot?.invoke()
                }
            }
        } else {
            backend.inspectScreen(includeScreenshot = false, drawSom = false)
        }

        val snap = inspection.snapshot
        return SkydiveScreenState(
            topPackage = snap.topPackage,
            topActivity = snap.topActivity,
            displayWidth = snap.displayWidth,
            displayHeight = snap.displayHeight,
            safeViewport = safeViewportProvider?.invoke(snap.displayWidth, snap.displayHeight),
            nodes = snap.nodes.map { it.toSkydiveNode() },
            source = snap.source.name.lowercase(),
            timestampMs = snap.timestampMs,
            signature = snap.signature,
            screenshot = inspection.screenshot?.toSkydiveScreenshot(),
        )
    }

    override suspend fun checkSafety(
        action: SkydiveDeviceAction,
        targetNode: SkydiveNode?,
        topPackage: String,
        isDriveRestricted: Boolean,
    ): SkydiveSafetyVerdict {
        val verdict = backend.checkSafety(
            action = action.toControlAction(targetNode),
            targetNode = targetNode?.toUiTreeNode(),
            topPackage = topPackage.ifBlank { null },
            isDriveRestricted = isDriveRestricted,
        )
        return verdict.toSkydiveSafetyVerdict()
    }

    override suspend fun execute(
        action: SkydiveDeviceAction,
        resolvedTarget: SkydiveNode?,
    ): SkydiveExecutionOutcome {
        val result = backend.execute(action.toControlAction(resolvedTarget))
        return result.toSkydiveOutcome()
    }

    companion object {
        internal fun ControlBackendStatus.toSkydiveBackendInfo(): SkydiveBackendInfo =
            SkydiveBackendInfo(
                available = isAvailable,
                modeLabel = label,
                detail = detail,
                adbReady = adbConnected,
                accessibilityReady = accessibilityConnected,
                overlayReady = overlayGranted,
            )

        internal fun UiBounds.toSkydiveBounds(): SkydiveBounds =
            SkydiveBounds(left = left, top = top, right = right, bottom = bottom)

        internal fun SkydiveBounds.toUiBounds(): UiBounds =
            UiBounds(left = left, top = top, right = right, bottom = bottom)

        internal fun UiTreeNode.toSkydiveNode(): SkydiveNode = SkydiveNode(
            id = id,
            className = className,
            packageName = packageName,
            text = text,
            contentDesc = contentDesc,
            resourceId = resourceId,
            bounds = bounds.toSkydiveBounds(),
            clickable = clickable,
            editable = editable,
            scrollable = scrollable,
            checkable = checkable,
            checked = checked,
            enabled = enabled,
            focused = focused,
        )

        internal fun SkydiveNode.toUiTreeNode(): UiTreeNode = UiTreeNode(
            id = id,
            className = className,
            packageName = packageName,
            text = text,
            contentDesc = contentDesc,
            resourceId = resourceId,
            bounds = bounds.toUiBounds(),
            clickable = clickable,
            editable = editable,
            scrollable = scrollable,
            checkable = checkable,
            checked = checked,
            enabled = enabled,
            focused = focused,
        )

        internal fun CapturedScreen.toSkydiveScreenshot(): SkydiveScreenshot = SkydiveScreenshot(
            jpegBase64 = if (jpegBytes.isNotEmpty()) Base64.getEncoder().encodeToString(jpegBytes) else "",
            width = width,
            height = height,
            mimeType = "image/jpeg",
            isLikelyBlack = isLikelyBlack,
            somAnnotated = somAnnotated,
        )

        internal fun SkydiveMediaCommand.toControlMediaCommand(): MediaCommand = when (this) {
            SkydiveMediaCommand.PLAY_PAUSE -> MediaCommand.PLAY_PAUSE
            SkydiveMediaCommand.PLAY -> MediaCommand.PLAY
            SkydiveMediaCommand.PAUSE -> MediaCommand.PAUSE
            SkydiveMediaCommand.NEXT -> MediaCommand.NEXT
            SkydiveMediaCommand.PREVIOUS -> MediaCommand.PREVIOUS
            SkydiveMediaCommand.MUTE -> MediaCommand.MUTE
            SkydiveMediaCommand.VOLUME_UP -> MediaCommand.VOLUME_UP
            SkydiveMediaCommand.VOLUME_DOWN -> MediaCommand.VOLUME_DOWN
            SkydiveMediaCommand.VOLUME_SET -> MediaCommand.VOLUME_SET
        }

        internal fun SkydiveDeviceAction.toControlAction(resolvedTarget: SkydiveNode? = null): ControlAction {
            val targetLabel = resolvedTarget?.label.orEmpty()
            return when (this) {
                is SkydiveDeviceAction.TapElement -> ControlAction.TapElement(
                    elementId = elementId,
                    label = labelHint?.takeIf { it.isNotBlank() } ?: targetLabel,
                )

                is SkydiveDeviceAction.Tap -> ControlAction.Tap(
                    x = x,
                    y = y,
                    label = targetLabel,
                )

                is SkydiveDeviceAction.LongPress -> ControlAction.LongPress(
                    x = x,
                    y = y,
                    durationMs = durationMs,
                    label = targetLabel,
                )

                is SkydiveDeviceAction.Swipe -> ControlAction.Swipe(
                    x1 = x1,
                    y1 = y1,
                    x2 = x2,
                    y2 = y2,
                    durationMs = durationMs,
                )

                is SkydiveDeviceAction.InputText -> ControlAction.InputText(
                    text = text,
                    elementId = elementId,
                    clearExisting = clearFirst,
                    submit = submit,
                )

                is SkydiveDeviceAction.KeyEvent -> ControlAction.KeyEvent(
                    keyNameOrCode = key,
                )

                is SkydiveDeviceAction.LaunchApp -> ControlAction.LaunchApp(
                    queryOrPackage = appQuery,
                )

                is SkydiveDeviceAction.OpenUri -> ControlAction.OpenUri(
                    uri = uri,
                )

                is SkydiveDeviceAction.MediaControl -> ControlAction.MediaControl(
                    command = command.toControlMediaCommand(),
                    volumeLevel = volume,
                )

                is SkydiveDeviceAction.Wait -> ControlAction.Wait(
                    durationMs = durationMs,
                )
            }
        }

        internal fun SafetyVerdict.toSkydiveSafetyVerdict(): SkydiveSafetyVerdict = when (this) {
            SafetyVerdict.Allow -> SkydiveSafetyVerdict.Allow
            is SafetyVerdict.RequireConfirm -> SkydiveSafetyVerdict.RequireConfirm(reason = reason)
            is SafetyVerdict.Block -> SkydiveSafetyVerdict.Block(reason = reason)
        }

        internal fun ControlActionResult.toSkydiveOutcome(): SkydiveExecutionOutcome =
            SkydiveExecutionOutcome(
                success = success,
                detail = summary,
                error = error,
            )
    }
}
