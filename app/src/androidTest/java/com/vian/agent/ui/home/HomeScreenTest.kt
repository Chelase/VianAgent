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
import com.vian.agent.system.BatterySnapshot
import com.vian.agent.system.NetworkTransport
import com.vian.agent.system.SystemInfo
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
        compose.onNodeWithText(context.getString(R.string.home_charging, 81)).assertExists()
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
                    voiceState = VoiceUiState(needsPermission = true),
                    onChatClick = {},
                    onVoiceClick = {},
                )
            }
        }
        compose.onNodeWithText(context.getString(R.string.drive_mask_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.home_open_chat)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.status_drive_mode_parked)).assertDoesNotExist()
        compose.onNodeWithContentDescription(context.getString(R.string.voice_action_listen)).assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.voice_err_permission)).assertExists()
    }

    @Test
    fun unknownStatusesRemainReadableOnNarrowDisplays() {
        compose.setContent {
            VianAgentTheme {
                Box(Modifier.width(320.dp)) {
                    HomeScreen(
                        systemInfo = info.copy(battery = BatterySnapshot(null, null)),
                        driveStateKnown = false,
                        voiceState = VoiceUiState(blockedReasonRes = R.string.voice_err_no_service),
                        onChatClick = {},
                        onVoiceClick = {},
                    )
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.status_drive_mode_parked)).assertDoesNotExist()
        for (label in listOf(R.string.voice_err_no_service, R.string.status_drive_mode_unknown, R.string.value_unavailable)) {
            compose.onNodeWithText(context.getString(label)).performScrollTo().assertIsDisplayed()
        }
    }
}
