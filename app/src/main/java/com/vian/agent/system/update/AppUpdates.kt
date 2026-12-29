package com.vian.agent.system.update

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.vian.agent.core.update.HttpUpdateChecker
import com.vian.agent.core.update.UpdateMonitor
import com.vian.agent.data.store.AppUpdateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 仅正式包自动查询公开清单。任务被车机拒绝或清理时，回前台仍可补查和恢复调度。 */
class AppUpdates(private val app: Context) {
    val version = AppVersionReader.read(app)
    private val monitor = UpdateMonitor(
        localVersionCode = version.versionCode,
        automaticSupported = app.packageName == "com.vian.agent" && version.versionCode > 0,
        checker = HttpUpdateChecker(localVersionCode = { version.versionCode }),
        store = AppUpdateStore(app),
        online = {
            runCatching {
                val manager = app.getSystemService(ConnectivityManager::class.java)
                manager?.getNetworkCapabilities(manager.activeNetwork)
                    ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            }.getOrDefault(false)
        },
    )
    val state = monitor.state

    suspend fun onForeground() = withContext(Dispatchers.IO) {
        monitor.restore()
        syncSchedule()
        monitor.check()
    }

    suspend fun setEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        monitor.setEnabled(enabled)
        syncSchedule()
        if (enabled) monitor.check()
    }

    suspend fun checkManually() = monitor.check(manual = true)

    suspend fun checkInBackground() = withContext(Dispatchers.IO) { monitor.check() }

    @Synchronized
    private fun syncSchedule() {
        runCatching {
            val scheduler = app.getSystemService(JobScheduler::class.java) ?: return
            val pending = scheduler.getPendingJob(JOB_ID)
            when (state.value.autoCheckEnabled) {
                true -> if (pending == null || pending.intervalMillis != INTERVAL) {
                    scheduler.schedule(
                        JobInfo.Builder(JOB_ID, ComponentName(app, UpdateCheckJob::class.java))
                            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                            .setPeriodic(INTERVAL)
                            .setPersisted(true)
                            .build(),
                    )
                }
                false -> if (pending != null) scheduler.cancel(JOB_ID)
                null -> Unit
            }
        }
    }

    private companion object {
        const val JOB_ID = 1701
        const val INTERVAL = 6 * 60 * 60_000L
    }
}
