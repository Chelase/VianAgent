package com.vian.agent.system.control

import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Zero-UI in-process InputMethodService for reliable Unicode / Chinese (CJK) text injection
 * into WebViews, map search bars, and custom car OEM views where `ACTION_SET_TEXT` or
 * `adb shell input text` fails.
 *
 * Exposes ONLY an in-process static suspend bridge (no exported broadcast receiver).
 * Activated transiently via Local ADB `ime set`, and the user's prior IME is always restored.
 */
class VianAdbIme : InputMethodService() {

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onBindInput() {
        super.onBindInput()
        instance = this
        _bound.value = true
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        instance = this
        _bound.value = true
    }

    override fun onUnbindInput() {
        _bound.value = false
        super.onUnbindInput()
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        _bound.value = false
        super.onDestroy()
    }

    override fun onCreateInputView(): View? = null

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return false
    }

    private fun commitTextOnMain(text: String, clearExisting: Boolean, submit: Boolean): Boolean {
        val ic = currentInputConnection ?: return false
        if (clearExisting) {
            ic.performContextMenuAction(android.R.id.selectAll)
            ic.commitText("", 1)
            ic.deleteSurroundingText(1000, 1000)
        }
        val committed = ic.commitText(text, 1)
        if (!committed) return false

        if (submit) {
            val action = (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
            val handled = when (action) {
                EditorInfo.IME_ACTION_SEARCH,
                EditorInfo.IME_ACTION_GO,
                EditorInfo.IME_ACTION_SEND,
                EditorInfo.IME_ACTION_DONE,
                EditorInfo.IME_ACTION_NEXT,
                -> ic.performEditorAction(action)

                else -> ic.performEditorAction(EditorInfo.IME_ACTION_SEARCH) ||
                    ic.performEditorAction(EditorInfo.IME_ACTION_DONE)
            }
            if (!handled) {
                runCatching { sendKeyChar('\n') }
            }
        }
        return true
    }

    companion object {
        private val mainHandler = Handler(Looper.getMainLooper())
        private val _bound = MutableStateFlow(false)
        val bound: StateFlow<Boolean> = _bound.asStateFlow()

        @Volatile
        private var instance: VianAdbIme? = null

        suspend fun waitUntilBound(timeoutMs: Long = 1_500L): Boolean {
            if (_bound.value && instance?.currentInputConnection != null) return true
            return withTimeoutOrNull(timeoutMs) {
                _bound.first { it && instance != null }
                true
            } ?: false
        }

        suspend fun commitText(
            text: String,
            clearExisting: Boolean = false,
            submit: Boolean = false,
            timeoutMs: Long = 2_000L,
        ): Boolean {
            return withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine { cont ->
                    val action = Runnable {
                        val svc = instance
                        val ok = if (svc != null) {
                            runCatching { svc.commitTextOnMain(text, clearExisting, submit) }.getOrDefault(false)
                        } else {
                            false
                        }
                        if (cont.isActive) cont.resume(ok)
                    }
                    if (Looper.myLooper() == Looper.getMainLooper()) {
                        action.run()
                    } else {
                        mainHandler.post(action)
                    }
                }
            } ?: false
        }
    }
}
