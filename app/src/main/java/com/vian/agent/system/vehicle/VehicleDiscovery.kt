package com.vian.agent.system.vehicle

import android.car.hardware.CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ
import android.car.hardware.CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ_WRITE
import android.car.hardware.CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS
import android.car.hardware.CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE
import java.security.MessageDigest

/** 仅作展示字段的候选。须经独立的仪表比对才能用于常规车况。 */
internal data class VehicleCandidate(
    val id: Int,
    val name: String,
    val field: String,
    val scale: Double = 1.0,
)

/** fingerprint 只作本地配置失效检查。目录不包含厂商全部字段名、任何车辆读数或识别码。 */
internal data class VehicleCatalog(
    val fingerprint: String,
    val candidates: List<VehicleCandidate>,
    val visibleCount: Int,
    val standardNames: Set<String>,
    val isDemo: Boolean,
)

/** 在 Android 边界只复制配置元数据，枚举时不读厂商属性值。 */
internal data class DiscoveryProperty(
    val id: Int,
    val access: Int,
    val global: Boolean,
    val type: Class<*>,
    val changeMode: Int,
    val config: List<Int> = emptyList(),
) {
    fun isCandidateSource(): Boolean {
        if (!global || access != VEHICLE_PROPERTY_ACCESS_READ) return false
        if (changeMode != VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE &&
            changeMode != VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS
        ) return false
        // VHAL 属性编号高 16 位必须同时匹配 VENDOR、GLOBAL 和标量类型。
        return when (id ushr 16) {
            0x2140 -> type == Int::class.javaObjectType
            0x2150 -> type == Long::class.javaObjectType
            0x2160 -> type == Float::class.javaObjectType
            else -> false
        }
    }
}

internal object VehicleDiscovery {
    private val prefix = Regex("^(?:OEM|VENDOR|CAR|VEHICLE)_")
    private val validity = Regex("(^|_)(?:VALID(?:ITY)?|INVALID|STATUS|FAULT|ERROR)(?:_FLAG|_BIT)?(?:_|$)")
    private val unitSuffix = Regex("_(?:PERCENT(?:AGE)?|PCT|KM|M|LITERS?|L|ML)$")
    private val battery = Regex("(?:EV_BATTERY|POWER_BATTERY|HV_BATTERY|TRACTION_BATTERY|BMS|EV)_SOC")
    private val batteryLevel = Regex("(?:EV_BATTERY|POWER_BATTERY|HV_BATTERY|TRACTION_BATTERY|BMS|EV)(?:_LEVEL)?")
    private val fuel = Regex("FUEL(?:_TANK)?_(?:LEVEL|REMAINING|VOLUME)")
    private val percent = setOf("PERCENT", "PERCENTAGE", "PCT")

    /** 只匹配完整名称。没有可靠单位、只有编号或带独立有效位的字段留给专用适配。 */
    private fun classify(id: Int, name: String, guarded: Set<String>): VehicleCandidate? {
        val key = name.replaceFirst(prefix, "")
        val stem = key.replace(unitSuffix, "")
        if (stem in guarded || key in guarded) return null
        val unit = if (stem != key) key.substringAfterLast('_') else ""
        val field = when {
            (battery.matches(stem) && (unit.isEmpty() || unit in percent)) ||
                (batteryLevel.matches(stem) && unit in percent) -> "BATTERY_PERCENT"
            (fuel.matches(stem) || stem == "FUEL") && unit in percent -> "FUEL_PERCENT"
            (fuel.matches(stem) || stem == "FUEL") && unit in setOf("L", "LITER", "LITERS", "ML") -> "FUEL_LITERS"
            unit !in setOf("KM", "M") -> return null
            stem in setOf("TOTAL_ODOMETER", "ODOMETER", "PERF_ODOMETER", "TOTAL_MILEAGE") -> "PERF_ODOMETER"
            stem in setOf("EV_RANGE", "EV_REMAINING_RANGE", "EV_RANGE_REMAINING", "ELECTRIC_RANGE") -> "EV_RANGE_KM"
            stem in setOf("FUEL_RANGE", "FUEL_REMAINING_RANGE", "FUEL_RANGE_REMAINING") -> "FUEL_RANGE_KM"
            stem in setOf("RANGE", "REMAINING_RANGE", "RANGE_REMAINING", "TOTAL_RANGE") -> "RANGE_KM"
            else -> return null
        }
        return VehicleCandidate(id, name, field, if (unit == "M" || unit == "ML") 0.001 else 1.0)
    }

    fun catalog(
        software: String,
        properties: List<DiscoveryProperty>,
        constants: Map<String, Int>,
        allowlist: Set<String>,
        isDemo: Boolean,
    ): VehicleCatalog {
        val names = constants.keys.groupBy { constants.getValue(it) }
        val counts = properties.groupingBy { it.id }.eachCount()
        // 即便有效位自身不可读，也不能绕过它。厂商枚举的有效值含义必须由专用配置定义。
        val guarded = constants.keys.mapNotNull { name ->
            if (!validity.containsMatchIn(name)) return@mapNotNull null
            name.replace(validity, "_").trim('_').replaceFirst(prefix, "").replace(unitSuffix, "")
        }.toSet()
        val standard = sortedSetOf<String>()
        val candidates = mutableListOf<VehicleCandidate>()
        val sorted = properties.sortedBy { it.id }
        val metadata = buildString {
            appendLine("v1|$software|$isDemo")
            for (prop in sorted) {
                appendLine("${prop.id}|${prop.access}|${prop.global}|${prop.type.name}|${prop.changeMode}|${prop.config}")
                if (!prop.global || counts[prop.id] != 1) continue
                val name = names[prop.id]?.singleOrNull() ?: continue
                if (prop.id ushr 28 == 1 && name in allowlist &&
                    (prop.access == VEHICLE_PROPERTY_ACCESS_READ || prop.access == VEHICLE_PROPERTY_ACCESS_READ_WRITE)
                ) {
                    standard += name
                    appendLine(name)
                } else if (prop.isCandidateSource()) {
                    val candidate = classify(prop.id, name, guarded) ?: continue
                    candidates += candidate
                    appendLine("$name|${candidate.field}|${candidate.scale}")
                }
            }
        }
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(metadata.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return VehicleCatalog(fingerprint, candidates.toList(), sorted.size, standard, isDemo)
    }

    /** 变化上报的属性可以长期不变，连续信号只接受过去 5 秒内的样本。 */
    fun decode(
        property: DiscoveryProperty,
        candidate: VehicleCandidate,
        timestamp: Long,
        now: Long,
        status: Int,
        raw: () -> Any?,
    ): Double? {
        if (property.id != candidate.id || !property.isCandidateSource() || timestamp !in 1L..now) return null
        if (property.changeMode == VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS && now - timestamp > 5_000_000_000L) return null
        val reading = decodeVehicleProperty(candidate.name, status, timestamp, now) {
            raw()?.takeIf { property.type.isInstance(it) }
        } as? VehicleReading.Number ?: return null
        val scaled = reading.value * candidate.scale
        if (!scaled.isFinite() || scaled < 0.0) return null
        if ((candidate.field == "BATTERY_PERCENT" || candidate.field == "FUEL_PERCENT") && scaled > 100.0) return null
        return scaled
    }
}
