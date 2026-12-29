package com.vian.agent.system.vehicle

import android.car.VehicleGear
import com.vian.agent.core.tools.DegradeStatus
import com.vian.agent.system.vehicle.SgmwSignal.*

/** SGMW F511C 的只读扩展。必须同时核对车机本身的同名常量，不能跨车型盲读 id。 */
internal enum class SgmwSignal(val id: Int) {
    POWER_BATTERY_SOC(559939647),
    BATTERY_SOC(559939602),
    EV_REMAINING_ODOMETER(559939673),
    FUEL_VEHICLE_REMAINING_ODOMETER(559939694),
    VEHICLE_ODOMETER(559939738),
    VEHICLE_ODOMETER_VALIDITY(557842587),
    DISPLAYED_VEHICLE_SPEED(559939745),
    VEHICLE_SPEED_AVERAGE_DRIVEN_ABS(559940320),
    VEHICLE_SPEED_AVERAGE_DRIVEN_VALIDITY_ABS(557843173),
    VEHICLE_ACTUAL_GEAR_STATUS(557842502),
    VEHICLE_ACTUAL_GEAR_STATUS_VALIDITY(557842531),
    ELECTRIC_PARK_BRAKE_STATUS(557843178),
}

/** 仅在标准服务返回演示车辆时使用。真实 SOC 以百分比直出，绝不伪装成标准 Wh。 */
internal class SgmwVehicleReader(
    private val standard: VehicleReader,
    private val isDemo: suspend () -> Boolean,
    private val signal: suspend (SgmwSignal) -> VehicleReading,
) : VehicleReader, VehicleSupplement {
    constructor(reader: AndroidVehicleReader) : this(reader, reader::isDemoVehicle, reader::readSgmw)

    override suspend fun supplemental(name: String): VehicleReading? {
        if (!isDemo()) return null
        return when (name) {
            "BATTERY_PERCENT" -> {
                val soc = signal(POWER_BATTERY_SOC)
                if (soc is VehicleReading.Missing && soc.status == DegradeStatus.Unsupported) {
                    signal(BATTERY_SOC)
                } else soc
            }
            "EV_RANGE_KM" -> signal(EV_REMAINING_ODOMETER)
            "FUEL_RANGE_KM" -> signal(FUEL_VEHICLE_REMAINING_ODOMETER)
            else -> null
        }
    }

    override suspend fun read(spec: VehiclePropertySpec): VehicleReading {
        if (!isDemo()) return standard.read(spec)
        return when (spec.name) {
            "PERF_ODOMETER" -> validated(VEHICLE_ODOMETER, VEHICLE_ODOMETER_VALIDITY)
            "PERF_VEHICLE_SPEED" -> speed()
            "GEAR_SELECTION" -> validated(VEHICLE_ACTUAL_GEAR_STATUS, VEHICLE_ACTUAL_GEAR_STATUS_VALIDITY)
                .mapNumber {
                    // SGMW VehicleActualGearStatusEnumTable 与 VehicleGear 的值不同。
                    when (it) {
                        10.0 -> VehicleGear.GEAR_PARK
                        11.0, 12.0 -> VehicleGear.GEAR_DRIVE
                        13.0 -> VehicleGear.GEAR_NEUTRAL
                        14.0 -> VehicleGear.GEAR_REVERSE
                        else -> null
                    }?.toDouble()
                }
            "PARKING_BRAKE_ON" -> signal(ELECTRIC_PARK_BRAKE_STATUS).mapNumber {
                // RELEASED / LOCKED。锁止中、解除中和未知均不是稳定状态。
                when (it) {
                    1.0 -> 0.0
                    2.0 -> 1.0
                    else -> null
                }
            }
            else -> standard.read(spec)
        }
    }

    private suspend fun speed(): VehicleReading {
        // 仪表车速可能取整。零速时再核验 ABS 车速，防止蠕行误判为驻车。
        val display = signal(DISPLAYED_VEHICLE_SPEED)
        val kmh = when {
            display is VehicleReading.Number && display.value > 0.0 -> display
            display is VehicleReading.Missing && display.status == DegradeStatus.PermissionDenied -> display
            else -> validated(VEHICLE_SPEED_AVERAGE_DRIVEN_ABS, VEHICLE_SPEED_AVERAGE_DRIVEN_VALIDITY_ABS)
        }
        return kmh.mapNumber { it.takeIf { v -> v >= 0.0 }?.div(3.6) }
    }

    private suspend fun validated(value: SgmwSignal, validity: SgmwSignal): VehicleReading {
        val state = signal(validity)
        if (state is VehicleReading.Missing) return state
        // 各信号的 ValidityEnumTable 都定义为 0 = VALID，1 = INVALID。
        if (state !is VehicleReading.Number || state.value != 0.0) return invalid(value.name)
        return signal(value)
    }

    private inline fun VehicleReading.mapNumber(transform: (Double) -> Double?): VehicleReading {
        if (this is VehicleReading.Missing) return this
        if (this !is VehicleReading.Number || !value.isFinite()) return invalid()
        return transform(value)?.let { VehicleReading.Number(it) } ?: invalid()
    }

    private fun invalid(name: String = "SGMW") =
        VehicleReading.Missing(DegradeStatus.NoVhal, "$name 信号无效或处于切换中")
}
