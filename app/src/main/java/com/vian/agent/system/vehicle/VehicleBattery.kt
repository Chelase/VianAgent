package com.vian.agent.system.vehicle

import com.vian.agent.core.tools.DegradeStatus
import kotlin.math.roundToInt

/**
 * VHAL 动力电池读数。缺失时 [levelPercent] 为 null，原因见 [unavailableStatus] 和 [detail]。
 * EV_BATTERY_LEVEL 按 battery_level_unit 解释，默认单位为 Wh。
 */
data class VehicleBatteryReading(
    val levelPercent: Int?,
    val unavailableStatus: DegradeStatus? = null,
    val detail: String? = null,
) {
    companion object {
        /** 不把量纲不匹配、无效容量和异常读数夹紧成看似可信的 0% 或 100%。 */
        fun percentFromEnergy(levelWh: Double, capacityWh: Double): Int? =
            if (capacityWh.isFinite() && capacityWh > 0 && levelWh in 0.0..capacityWh) {
                (levelWh / capacityWh * 100.0).roundToInt()
            } else {
                null
            }

        /** 百分比口径：厂商直接给 0-100。越界说明口径不对，不夹紧——夹紧会把配置错误演成合理读数。 */
        fun percentFromRawLevel(level: Double): Int? =
            level.takeIf { it in 0.0..100.0 }?.roundToInt()
    }
}

/**
 * 从车辆属性算 SOC。属性名与所需权限都取自 [VehiclePropertyAllowlist]，本类不硬编码厂商差异。
 */
class VehicleBatteryReader(
    private val vehicle: VehicleReader,
    private val allowlist: VehiclePropertyAllowlist,
) {
    suspend fun read(): VehicleBatteryReading {
        val level = read(LEVEL_PROPERTY)
        val levelValue = (level as? VehicleReading.Number)?.value
            ?: return VehicleBatteryReading(null, statusOf(level), detailOf(LEVEL_PROPERTY, level))

        return when (allowlist.batteryLevelUnit) {
            BatteryLevelUnit.Percent -> VehicleBatteryReading.percentFromRawLevel(levelValue)?.let {
                VehicleBatteryReading(it)
            } ?: VehicleBatteryReading(
                null,
                DegradeStatus.Unsupported,
                "$LEVEL_PROPERTY=$levelValue 不在 0-100 内，battery_level_unit 需要核实",
            )

            BatteryLevelUnit.Wh -> readEnergy(levelValue)
        }
    }

    private suspend fun readEnergy(levelWh: Double): VehicleBatteryReading {
        if (!levelWh.isFinite() || levelWh < 0) {
            return VehicleBatteryReading(null, DegradeStatus.Unsupported, "$LEVEL_PROPERTY 数值异常")
        }
        // 当前容量优先。只有容量不可用时才退回标称容量，不能借换分母掩盖读数矛盾。
        var failure = DegradeStatus.Unsupported
        for (name in CAPACITY_PROPERTIES) {
            val reading = read(name)
            val capacity = (reading as? VehicleReading.Number)?.value
            if (capacity != null && capacity.isFinite() && capacity > 0) {
                val percent = VehicleBatteryReading.percentFromEnergy(levelWh, capacity)
                    ?: return VehicleBatteryReading(null, DegradeStatus.Unsupported, "$LEVEL_PROPERTY 超过电池容量 $name")
                return VehicleBatteryReading(percent)
            }
            if (failure == DegradeStatus.Unsupported || statusOf(reading) == DegradeStatus.PermissionDenied) {
                failure = statusOf(reading)
            }
        }
        return VehicleBatteryReading(null, failure, "缺少有效电池容量，无法换算百分比")
    }

    private suspend fun read(name: String): VehicleReading =
        allowlist.spec(name)
            ?.let { vehicle.read(it) }
            ?: VehicleReading.Missing(DegradeStatus.Unsupported, "$name 不在 allowlist 中")

    private fun statusOf(reading: VehicleReading): DegradeStatus = when (reading) {
        is VehicleReading.Missing -> reading.status
        else -> DegradeStatus.Unsupported
    }

    private fun detailOf(name: String, reading: VehicleReading): String = when (reading) {
        is VehicleReading.Missing -> reading.detail ?: "$name 读不到"
        is VehicleReading.Text -> "$name 返回文本，不是数值"
        is VehicleReading.Number -> "$name 数值异常"
    }

    private companion object {
        const val LEVEL_PROPERTY = "EV_BATTERY_LEVEL"
        val CAPACITY_PROPERTIES = listOf("EV_CURRENT_BATTERY_CAPACITY", "INFO_EV_BATTERY_CAPACITY")
    }
}
