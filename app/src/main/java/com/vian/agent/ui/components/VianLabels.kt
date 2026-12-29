package com.vian.agent.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.vian.agent.R
import com.vian.agent.core.tools.DegradeStatus
import com.vian.agent.system.BatterySnapshot
import com.vian.agent.system.DriveRestriction
import com.vian.agent.system.DriveUxDiagnostics
import com.vian.agent.system.NetworkTransport
import com.vian.agent.system.vehicle.VehicleMotion
import com.vian.agent.system.vehicle.VehicleStatus

internal data class VehicleLabel(
    val label: String,
    val value: String,
    val tone: VianStatusTone,
)

/**
 * 状态语义 → 本地化文案映射（design.md：文案一律走资源）。
 * 工程师模式与系统面板共用，避免两页各写一套映射。
 */
object VianLabels {
    @Composable
    fun networkLabel(transport: NetworkTransport): String = stringResource(
        when (transport) {
            NetworkTransport.WIFI -> R.string.network_wifi
            NetworkTransport.CELLULAR -> R.string.network_cellular
            NetworkTransport.ETHERNET -> R.string.network_ethernet
            NetworkTransport.OTHER -> R.string.network_other
            NetworkTransport.NONE -> R.string.network_none
            NetworkTransport.UNAVAILABLE -> R.string.network_unavailable
        },
    )

    @Composable
    fun batteryStateLabel(snapshot: BatterySnapshot): String = stringResource(
        when (snapshot.charging) {
            true -> R.string.battery_charging
            false -> R.string.battery_discharging
            null -> R.string.battery_unknown
        },
    )

    /** 首页与工程师页共用读数、单位及缺失原因。受限时只显示运动状态和可用的能源读数。 */
    @Composable
    internal fun vehicleLabels(status: VehicleStatus, restricted: Boolean = false): List<VehicleLabel> {
        val motion = when (status.motion) {
            VehicleMotion.Parked -> R.string.status_drive_mode_parked to VianStatusTone.SUCCESS
            VehicleMotion.Moving -> R.string.status_drive_mode_driving to VianStatusTone.INFO
            VehicleMotion.Stopped -> R.string.vehicle_stopped to VianStatusTone.INFO
            VehicleMotion.Unknown -> R.string.status_drive_mode_unknown to VianStatusTone.WARNING
        }
        val labels = mutableListOf(
            VehicleLabel(stringResource(R.string.status_drive_mode), stringResource(motion.first), motion.second),
        )
        val battery = status.battery.levelPercent
        if (!restricted || battery != null) {
            labels += reading(
                R.string.label_battery_level,
                battery?.let { stringResource(R.string.vehicle_percent, it) },
                status.battery.unavailableStatus,
                low = battery != null && battery <= 20,
            )
        }
        val liters = status.fuelLiters?.let { stringResource(R.string.vehicle_fuel_liters, it) }
        val percent = status.fuelPercent?.let { stringResource(R.string.vehicle_percent, it) }
        if (!restricted || liters != null || percent != null) {
            val fuel = if (liters != null && percent != null && !restricted) {
                stringResource(R.string.vehicle_fuel_combined, liters, percent)
            } else {
                percent ?: liters
            }
            labels += reading(R.string.vehicle_fuel, fuel, status.missing["FUEL_LITERS"]?.status)
        }
        // 厂商提供的纯电、燃油续航各自独立。不能相加或由里程反推油量。
        // 驾驶受限时每种能源最多显示一项读数。
        if (!restricted || battery == null) {
            status.evRangeKm?.let {
                labels += reading(R.string.vehicle_ev_range, stringResource(R.string.vehicle_distance_km, it), null)
            }
        }
        if (!restricted || (liters == null && percent == null)) {
            status.fuelRangeKm?.let {
                labels += reading(R.string.vehicle_fuel_range, stringResource(R.string.vehicle_distance_km, it), null)
            }
        }
        if (!restricted) {
            labels += reading(
                R.string.vehicle_odometer,
                status.odometerKm?.let { stringResource(R.string.vehicle_distance_km, it) },
                status.missing["PERF_ODOMETER"]?.status,
            )
            if (status.rangeKm != null || (status.evRangeKm == null && status.fuelRangeKm == null)) {
                labels += reading(
                    R.string.vehicle_range,
                    status.rangeKm?.let { stringResource(R.string.vehicle_distance_km, it) },
                    status.missing["RANGE_KM"]?.status,
                )
            }
            val speed = status.speedKmh?.let {
                if (it > 0 && it < 0.1) stringResource(R.string.vehicle_speed_crawling)
                else stringResource(R.string.vehicle_speed_kmh, it)
            }
            labels += reading(R.string.vehicle_speed, speed, status.missing["SPEED_KMH"]?.status)
        }
        return labels
    }

    @Composable
    private fun reading(label: Int, value: String?, missing: DegradeStatus?, low: Boolean = false): VehicleLabel {
        val tone = when {
            low || missing == DegradeStatus.PermissionDenied -> VianStatusTone.WARNING
            value == null -> VianStatusTone.NEUTRAL
            else -> VianStatusTone.INFO
        }
        val text = value ?: stringResource(
            when (missing) {
                DegradeStatus.PermissionDenied -> R.string.vehicle_access_denied
                DegradeStatus.NoVhal -> R.string.vehicle_no_signal
                DegradeStatus.Unsupported -> R.string.vehicle_unsupported
                else -> R.string.value_unavailable
            },
        )
        return VehicleLabel(stringResource(label), text, tone)
    }

    @Composable
    fun driveRestrictionLabel(restriction: DriveRestriction): String = stringResource(
        when (restriction) {
            DriveRestriction.RESTRICTED -> R.string.drive_diag_restriction_restricted
            DriveRestriction.UNRESTRICTED -> R.string.drive_diag_restriction_unrestricted
            DriveRestriction.UNKNOWN -> R.string.drive_diag_restriction_unknown
        },
    )

    @Composable
    fun driveFailureLabel(stage: DriveUxDiagnostics.FailureStage): String = stringResource(
        when (stage) {
            DriveUxDiagnostics.FailureStage.CREATE_CAR -> R.string.drive_diag_stage_create_car
            DriveUxDiagnostics.FailureStage.GET_MANAGER -> R.string.drive_diag_stage_get_manager
            DriveUxDiagnostics.FailureStage.REGISTER -> R.string.drive_diag_stage_register
        },
    )
}
