package com.vian.agent.core.update

import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class UpdateHistory(
    val enabled: Boolean = true,
    val localVersion: Int = 0,
    val checkedAt: Long = 0L,
    val failed: Boolean = false,
    val available: UpdateManifest? = null,
)

interface UpdateStore {
    suspend fun read(): UpdateHistory
    suspend fun write(history: UpdateHistory)
}

data class UpdateStatus(
    val autoCheckEnabled: Boolean? = null,
    val checking: Boolean = false,
    val outcome: UpdateOutcome? = null,
    val manualFailure: UpdateFailure? = null,
)

/** 前台、后台任务与设置页共享。锁仅保护本地状态，网络等待期间用户仍能关闭自动检查。 */
class UpdateMonitor(
    private val localVersionCode: Int,
    private val automaticSupported: Boolean,
    private val checker: UpdateChecker,
    private val store: UpdateStore,
    private val now: () -> Long = System::currentTimeMillis,
    private val online: () -> Boolean = { true },
) {
    private val lock = Mutex()
    private val status = MutableStateFlow(UpdateStatus())
    val state = status.asStateFlow()
    private var history: UpdateHistory? = null

    suspend fun restore() = lock.withLock {
        if (history != null) return@withLock
        val saved = try {
            store.read()
        } catch (_: IOException) {
            // 读不到开关时暂停自动请求，仍允许手动检查。
            return@withLock
        }
        val offer = saved.available?.let { UpdateDecision.decide(localVersionCode, it) as? UpdateOutcome.Available }
        history = saved.copy(available = offer?.manifest)
        status.update { it.copy(autoCheckEnabled = saved.enabled.takeIf { automaticSupported }, outcome = offer) }
    }

    suspend fun setEnabled(enabled: Boolean) {
        if (!automaticSupported) return
        restore()
        lock.withLock {
            val current = history ?: return
            if (current.enabled == enabled) return
            val next = current.copy(enabled = enabled, checkedAt = 0L)
            try {
                store.write(next)
            } catch (_: IOException) {
                return
            }
            history = next
            status.update { it.copy(autoCheckEnabled = enabled) }
        }
    }

    suspend fun check(manual: Boolean = false) {
        restore()
        lock.withLock {
            if (status.value.checking) return
            if (!manual && (status.value.autoCheckEnabled != true || !due() || !online())) return
            status.update { it.copy(checking = true, manualFailure = null) }
        }
        try {
            val result = checker.check()
            lock.withLock {
                if (!manual && status.value.autoCheckEnabled != true) return
                val failed = result as? UpdateOutcome.Failed
                val retained = status.value.outcome as? UpdateOutcome.Available
                val visible = when {
                    failed == null -> result
                    retained != null -> retained
                    manual -> failed
                    else -> null
                }
                status.update {
                    it.copy(
                        outcome = visible,
                        manualFailure = failed?.failure?.takeIf { manual && retained != null },
                    )
                }
                val next = history?.copy(
                    localVersion = localVersionCode,
                    checkedAt = now(),
                    failed = failed != null,
                    available = (visible as? UpdateOutcome.Available)?.manifest,
                ) ?: return
                history = next
                try {
                    store.write(next)
                } catch (_: IOException) {
                    // 存储暂时不可写，仍保留本次进程的结果与频率限制。
                }
            }
        } finally {
            status.update { it.copy(checking = false) }
        }
    }

    private fun due(): Boolean {
        val last = history ?: return false
        val interval = if (last.failed) 15 * 60_000L else 60 * 60_000L
        return last.localVersion != localVersionCode || last.checkedAt <= 0L ||
            now() - last.checkedAt !in 0L until interval
    }
}
