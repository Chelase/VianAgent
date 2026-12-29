package com.vian.agent.system.update

import android.app.job.JobParameters
import android.app.job.JobService
import com.vian.agent.VianAgentApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 后台只读清单，禁止从此处下载 APK 或拉起界面。 */
class UpdateCheckJob : JobService() {
    private val scope = CoroutineScope(Dispatchers.Main)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            try {
                (application as VianAgentApplication).updates.checkInBackground()
            } finally {
                if (isActive) jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
