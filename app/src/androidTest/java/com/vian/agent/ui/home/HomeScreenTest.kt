package com.vian.agent.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.vian.agent.R
import com.vian.agent.core.tools.DegradeStatus
import com.vian.agent.system.BatterySnapshot
import com.vian.agent.system.NetworkTransport
import com.vian.agent.system.SystemInfo
import com.vian.agent.system.vehicle.VehicleBatteryReading
import com.vian.agent.system.vehicle.VehicleMotion
import com.vian.agent.system.vehicle.VehicleStatus
import com.vian.agent.ui.theme.VianAgentTheme
import com.vian.agent.ui.voice.VoiceUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HomeScreenTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val info = SystemInfo(
        androidVersion = "13", sdkInt = 33, manufacturer = "Maker", brand = "Brand",
        model = "Fixture", device = "Test", isAutomotive = true,
        networkTransport = NetworkTransport.WIFI, battery = BatterySnapshot(81, true),
    )

    @Test
    fun chatAndVoiceAreDistinctActionsWhileParked() {
        val clicks = mutableListOf<String>()
        compose.setContent {
            VianAgentTheme {
                HomeScreen(
                    systemInfo = info,
                    vehicleStatus = VehicleStatus(
                        battery = VehicleBatteryReading(0), fuelLiters = 12.5, fuelPercent = 25,
                        odometerKm = 12345.6, rangeKm = 258.7, speedKmh = 0.0, motion = VehicleMotion.Parked,
                    ),
                    agentName = "Echo",
                    voiceState = VoiceUiState(needsPermission = true),
                    onChatClick = { clicks += "chat" },
                    onVoiceClick = { clicks += "mic" },
                )
            }
        }
        compose.onNodeWithTag("home_screen").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.home_greeting, "Echo")).assertExists()
        compose.onNodeWithText(context.getString(R.string.status_drive_mode_parked)).assertExists()
        compose.onNodeWithText(context.getString(R.string.network_wifi)).assertExists()
        compose.onNodeWithText(context.getString(R.string.home_charging, 81)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.vehicle_percent, 0)).assertExists()
        val fuel = context.getString(
            R.string.vehicle_fuel_combined,
            context.getString(R.string.vehicle_fuel_liters, 12.5),
            context.getString(R.string.vehicle_percent, 25),
        )
        compose.onNodeWithText(fuel).assertExists()
        compose.onNodeWithText(context.getString(R.string.vehicle_distance_km, 12345.6)).assertExists()
        compose.onNodeWithText(context.getString(R.string.vehicle_distance_km, 258.7)).assertExists()
        compose.onNodeWithText(context.getString(R.string.vehicle_speed_kmh, 0.0)).assertExists()
        compose.onNodeWithText(context.getString(R.string.home_mic_permission)).assertExists()
        compose.onNodeWithText(context.getString(R.string.home_open_chat)).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.voice_action_listen))
            .assertIsEnabled().performClick()
        assertEquals(listOf("chat", "mic"), clicks)
    }

    @Test
    fun drivingDisallowsKeyboardAndPermissionRequests() {
        compose.setContent {
            VianAgentTheme(darkTheme = true) {
                HomeScreen(
                    systemInfo = info,
                    driveRestricted = true,
                    vehicleStatus = VehicleStatus(motion = VehicleMotion.Moving),
                    onVehiclePermissionClick = { error("No permission request while restricted") },
                    voiceState = VoiceUiState(needsPermission = true),
                    onChatClick = {},
                    onVoiceClick = {},
                )
            }
        }
        compose.onNodeWithText(context.getString(R.string.drive_mask_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.home_open_chat)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.vehicle_permission_action)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.status_drive_mode_driving)).assertExists()
        compose.onNodeWithText(context.getString(R.string.status_drive_mode_parked)).assertDoesNotExist()
        compose.onNodeWithContentDescription(context.getString(R.string.voice_action_listen)).assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.voice_err_permission)).assertExists()
    }

    @Test
    fun displaysIndependentRangesWithoutInventingTotalOrFuelVolume() {
        compose.setContent {
            VianAgentTheme {
                HomeScreen(
                    systemInfo = info,
                    vehicleStatus = VehicleStatus(evRangeKm = 34.0, fuelRangeKm = 365.0),
                    onChatClick = {},
                    onVoiceClick = {},
                )
            }
        }
        compose.onNodeWithText(context.getString(R.string.vehicle_ev_range)).assertExists()
        compose.onNodeWithText(context.getString(R.string.vehicle_distance_km, 34.0)).assertExists()
        compose.onNodeWithText(context.getString(R.string.vehicle_fuel_range)).assertExists()
        compose.onNodeWithText(context.getString(R.string.vehicle_distance_km, 365.0)).assertExists()
        compose.onNodeWithText(context.getString(R.string.vehicle_range)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.vehicle_distance_km, 399.0)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.vehicle_fuel_liters, 0.0)).assertDoesNotExist()
    }

    @Test
    fun stoppedDoesNotImplyParkedOrUseDeviceBattery() {
        var permissions = 0
        compose.setContent {
            VianAgentTheme {
                HomeScreen(
                    systemInfo = info.copy(battery = BatterySnapshot(100, true)),
                    vehicleStatus = VehicleStatus(
                        motion = VehicleMotion.Stopped,
                        speedKmh = 0.0,
                        battery = VehicleBatteryReading(null, DegradeStatus.PermissionDenied),
                    ),
                    onVehiclePermissionClick = { permissions++ },
                    onChatClick = {},
                    onVoiceClick = {},
                )
            }
        }
        compose.onNodeWithText(context.getString(R.string.status_drive_mode_parked)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.vehicle_stopped)).assertExists()
        compose.onNodeWithText(context.getString(R.string.vehicle_percent, 100)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.home_charging, 100)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.vehicle_access_denied)).assertExists()
        compose.onNodeWithText(context.getString(R.string.vehicle_permission_action)).performScrollTo().performClick()
        assertEquals(1, permissions)
    }

    @Test
    fun unknownStatusesRemainReadableOnNarrowDisplays() {
        compose.setContent {
            VianAgentTheme {
                Box(Modifier.width(320.dp)) {
                    HomeScreen(
                        systemInfo = info,
                        voiceState = VoiceUiState(blockedReasonRes = R.string.voice_err_no_service),
                        onChatClick = {},
                        onVoiceClick = {},
                    )
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.status_drive_mode_parked)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.vehicle_percent, 81)).assertDoesNotExist()
        for (label in listOf(R.string.voice_err_no_service, R.string.status_drive_mode_unknown, R.string.vehicle_odometer)) {
            compose.onNodeWithText(context.getString(label)).performScrollTo().assertIsDisplayed()
        }
    }
}
