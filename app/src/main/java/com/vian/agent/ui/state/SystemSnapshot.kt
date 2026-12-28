package com.vian.agent.ui.state

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.vian.agent.core.tools.DegradeStatus
import com.vian.agent.system.BatterySnapshot
import com.vian.agent.system.SystemInfo
import com.vian.agent.system.SystemInfoProvider
import com.vian.agent.system.vehicle.AndroidVehicleReader
import com.vian.agent.system.vehicle.VehicleBatteryReader
import com.vian.agent.system.vehicle.VehiclePropertyAllowlist
import kotlinx.coroutines.delay

/** 首页使用的实时系统快照；连接和定时任务跟随调用页面释放。 */
data class SystemSnapshot(val info: SystemInfo, val batteryStatus: DegradeStatus? = null)

@Composable
fun rememberSystemSnapshot(provider: SystemInfoProvider, initial: SystemInfo): SystemSnapshot {
    val context = LocalContext.current
    // 等待首次 VHAL 合并，避免先展示车机系统广播的占位电量。
    var snapshot by remember(provider) {
        mutableStateOf(SystemSnapshot(initial.copy(battery = BatterySnapshot(null, null))))
    }
    val vehicle = remember(context) { AndroidVehicleReader(context) }
    val reader = remember(vehicle) { VehicleBatteryReader(vehicle, VehiclePropertyAllowlist.parseAsset(context)) }
    DisposableEffect(vehicle) { onDispose { vehicle.close() } }
    LaunchedEffect(provider, reader) {
        while (true) {
            val collected = provider.collect()
            val battery = reader.read()
            val merged = collected.battery.withVehicleLevel(battery.levelPercent)
            snapshot = SystemSnapshot(
                info = collected.copy(battery = merged),
                batteryStatus = if (merged.levelPercent == null) battery.unavailableStatus else null,
            )
            delay(5_000)
        }
    }
    return snapshot
}
