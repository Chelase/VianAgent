package com.vian.agent.ui.state

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.vian.agent.system.SystemInfo
import com.vian.agent.system.SystemInfoProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 刷新首页网络等系统信息。车况统一由宿主提供，页面不再单独建立车辆连接。 */
@Composable
fun rememberSystemSnapshot(provider: SystemInfoProvider, initial: SystemInfo): SystemInfo {
    var snapshot by remember(provider) { mutableStateOf(initial) }
    LaunchedEffect(provider) {
        while (true) {
            snapshot = withContext(Dispatchers.IO) { provider.collect() }
            delay(5_000)
        }
    }
    return snapshot
}
