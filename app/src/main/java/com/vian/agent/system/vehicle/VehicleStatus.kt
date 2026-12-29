package com.vian.agent.system.vehicle

import android.car.VehicleGear
import com.vian.agent.core.tools.DegradeStatus
import kotlin.math.abs
import kotlin.math.roundToInt

/** 静止仅表示本次车速为零，不能据此解除驾驶限制。 */
enum class VehicleMotion { Parked, Moving, Stopped, Unknown }

/**
 * 厂商只读信号。返回 null 表示该车型沿用标准属性，返回 Missing 表示本次读取失败，
 * 此时不能再用标准属性中的占位值补全。
 */
interface VehicleSupplement {
    suspend fun supplemental(name: String): VehicleReading?
}

data class VehicleStatus(
    val battery: VehicleBatteryReading = VehicleBatteryReading(null),
    val fuelLiters: Double? = null,
    val fuelPercent: Int? = null,
    val odometerKm: Double? = null,
    val rangeKm: Double? = null,
    val speedKmh: Double? = null,
    val motion: VehicleMotion = VehicleMotion.Unknown,
    val missing: Map<String, VehicleReading.Missing> = emptyMap(),
    val evRangeKm: Double? = null,
    val fuelRangeKm: Double? = null,
)

/**
 * 首页与 vehicle_basic 共用的车况换算。每次查询独立采样，原始属性与所有派生字段
 * 在同一次查询内共享读数（含失败），不跨查询沿用过期值。
 */
class VehicleStatusReader(
    private val vehicle: VehicleReader,
    private val allowlist: VehiclePropertyAllowlist,
) {
    private val supplement = vehicle as? VehicleSupplement

    internal val units: Map<String, String?> = buildMap {
        allowlist.readable.forEach { spec ->
            put(spec.name, spec.unit)
            when (spec.name) {
                "EV_BATTERY_LEVEL" -> {
                    put(spec.name, if (allowlist.batteryLevelUnit == BatteryLevelUnit.Percent) "%" else "Wh")
                    put("BATTERY_PERCENT", "%")
                }
                "FUEL_LEVEL" -> {
                    put("FUEL_LITERS", "L")
                    put("FUEL_PERCENT", "%")
                }
                "RANGE_REMAINING" -> put("RANGE_KM", "km")
                "PERF_VEHICLE_SPEED" -> {
                    put("SPEED_KMH", "km/h")
                    put("MOTION_STATE", null)
                }
            }
        }
        if (supplement != null) {
            put("BATTERY_PERCENT", "%")
            put("EV_RANGE_KM", "km")
            put("FUEL_RANGE_KM", "km")
        }
    }

    suspend fun readMotion(): VehicleMotion = Sample().motion()

    suspend fun read(): VehicleStatus {
        val sample = Sample()
        val missing = mutableMapOf<String, VehicleReading.Missing>()
        suspend fun number(name: String): Double? {
            val reading = sample.field(name)
            if (reading is VehicleReading.Missing) missing[name] = reading
            return reading.number
        }
        val percent = number("BATTERY_PERCENT")?.toInt()
        val error = missing["BATTERY_PERCENT"]
        val fuelLiters = number("FUEL_LITERS")
        val fuelPercent = number("FUEL_PERCENT")?.toInt()
        val odometer = number("PERF_ODOMETER")
        val range = number("RANGE_KM")
        val evRange = if (supplement != null) number("EV_RANGE_KM") else null
        val fuelRange = if (supplement != null) number("FUEL_RANGE_KM") else null
        // 最后采车速，使快照用于判断驾驶状态时尽量新鲜。
        val speed = number("SPEED_KMH")
        missing["SPEED_KMH"]?.let { missing["MOTION_STATE"] = it }
        return VehicleStatus(
            battery = VehicleBatteryReading(percent, error?.status, error?.detail),
            fuelLiters = fuelLiters,
            fuelPercent = fuelPercent,
            odometerKm = odometer,
            rangeKm = range,
            evRangeKm = evRange,
            fuelRangeKm = fuelRange,
            speedKmh = speed,
            motion = sample.motion(),
            missing = missing,
        )
    }

    internal suspend fun readFields(names: Collection<String>): Map<String, VehicleReading> {
        val sample = Sample()
        return names.associateWith { sample.field(it) }
    }

    private inner class Sample : VehicleReader {
        private val cache = mutableMapOf<String, VehicleReading>()

        override suspend fun read(spec: VehiclePropertySpec): VehicleReading =
            cache.getOrPut(spec.name) { validate(spec.name, vehicle.read(spec)) }

        private suspend fun raw(name: String): VehicleReading =
            allowlist.spec(name)?.let { read(it) } ?: unsupported("$name 不在只读 allowlist 中")

        suspend fun field(name: String): VehicleReading = when (name) {
            "BATTERY_PERCENT" -> supplement?.supplemental(name)?.let {
                validate(name, it).convert { percent -> percent.roundToInt().toDouble() }
            } ?: run {
                val battery = VehicleBatteryReader(this, allowlist).read()
                battery.levelPercent?.let { VehicleReading.Number(it.toDouble()) }
                    ?: VehicleReading.Missing(battery.unavailableStatus ?: DegradeStatus.Unsupported, battery.detail)
            }
            "FUEL_LITERS" -> supplement?.supplemental(name)?.let { validate(name, it) }
                ?: raw("FUEL_LEVEL").convert { it / 1000.0 }
            "FUEL_PERCENT" -> supplement?.supplemental(name)?.let {
                validate(name, it).convert { percent -> percent.roundToInt().toDouble() }
            } ?: fuelPercent()
            "RANGE_KM" -> supplement?.supplemental(name)?.let { validate(name, it) }
                ?: raw("RANGE_REMAINING").convert { it / 1000.0 }
            "EV_RANGE_KM", "FUEL_RANGE_KM" -> supplement?.supplemental(name)?.let { validate(name, it) }
                ?: unsupported("本车未提供 $name")
            "SPEED_KMH" -> raw("PERF_VEHICLE_SPEED").convert { abs(it) * 3.6 }
            "MOTION_STATE" -> when (val motion = motion()) {
                VehicleMotion.Unknown -> raw("PERF_VEHICLE_SPEED")
                else -> VehicleReading.Text(motion.name.lowercase())
            }
            else -> raw(name)
        }

        private suspend fun fuelPercent(): VehicleReading {
            val level = raw("FUEL_LEVEL")
            if (level !is VehicleReading.Number) return level
            val capacity = raw("INFO_FUEL_CAPACITY")
            if (capacity !is VehicleReading.Number) return capacity
            if (level.value > capacity.value) return unsupported("剩余油量超过油箱容量")
            return VehicleReading.Number((level.value / capacity.value * 100.0).roundToInt().toDouble())
        }

        suspend fun motion(): VehicleMotion {
            val speed = raw("PERF_VEHICLE_SPEED").number ?: return VehicleMotion.Unknown
            // 原始速度有方向；倒车、蠕行也算移动。优先于可能滞后的挡位和驻车制动。
            if (speed != 0.0) return VehicleMotion.Moving
            val gear = raw("GEAR_SELECTION").number
            val parked = gear == VehicleGear.GEAR_PARK.toDouble() ||
                (gear == VehicleGear.GEAR_NEUTRAL.toDouble() && raw("PARKING_BRAKE_ON").number == 1.0)
            return if (parked) VehicleMotion.Parked else VehicleMotion.Stopped
        }
    }

    private fun validate(name: String, reading: VehicleReading): VehicleReading {
        if (reading is VehicleReading.Missing) return reading
        val value = reading.number
        val valid = when (name) {
            "BATTERY_PERCENT", "FUEL_PERCENT" -> value != null && value in 0.0..100.0
            "EV_BATTERY_LEVEL" -> value != null && value >= 0 &&
                (allowlist.batteryLevelUnit != BatteryLevelUnit.Percent || value <= 100)
            "PERF_ODOMETER", "RANGE_REMAINING", "FUEL_LEVEL", "FUEL_LITERS", "RANGE_KM", "EV_RANGE_KM", "FUEL_RANGE_KM" ->
                value != null && value >= 0
            "EV_CURRENT_BATTERY_CAPACITY", "INFO_EV_BATTERY_CAPACITY", "INFO_FUEL_CAPACITY" ->
                value != null && value > 0
            "PERF_VEHICLE_SPEED" -> value != null && (value * 3.6).isFinite()
            "GEAR_SELECTION" -> value != null && value >= 0 && value % 1.0 == 0.0
            "PARKING_BRAKE_ON" -> value == 0.0 || value == 1.0
            else -> true
        }
        return if (valid && value?.isFinite() != false) reading else unsupported("$name 数值异常")
    }

    private fun unsupported(detail: String) = VehicleReading.Missing(DegradeStatus.Unsupported, detail)
    private val VehicleReading.number: Double? get() = (this as? VehicleReading.Number)?.value

    private fun VehicleReading.convert(transform: (Double) -> Double): VehicleReading =
        if (this is VehicleReading.Number) VehicleReading.Number(transform(value)) else this
}
