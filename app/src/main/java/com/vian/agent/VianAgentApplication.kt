package com.vian.agent

import android.app.Application
import com.vian.agent.i18n.AppLocaleController
import com.vian.agent.i18n.localeStoreFor
import com.vian.agent.system.backup.VianConfigBackupManager
import com.vian.agent.system.update.AppUpdates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 应用入口。
 *
 * 首启语言兜底放在这里而不是 `MainActivity.onCreate`：
 * `setApplicationLocales` 触发的是应用级配置变更，放在 Application 阶段写入时
 * 尚无 Activity 存在，语言在首个 Activity 创建前就已确定，Activity 的 onCreate
 * 只跑一次。放在 Activity 里则依赖系统的配置变更时序，语义上更绕。
 */
class VianAgentApplication : Application() {
    /** 进程级持久化协程作用域：设置写入、备份导入导出等关键落盘绝不因切页或退出设置被取消。 */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val updates by lazy { AppUpdates(this) }

    val configBackup by lazy { VianConfigBackupManager(this) }

    override fun onCreate() {
        super.onCreate()
        AppLocaleController(localeStoreFor(this)).ensureDefault()
    }
}
