package com.reau.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.R
import com.reau.app.service.Projection
import com.reau.app.settings.REauSettings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The settings, the help and the main screen by panel (the owner's decisions of 11/12 and 13/12/2026), as the rider sees them: in the dash mode everything that was there is there; in the pod mode the
 * lines that are only the dash's are not drawn, the experimental ones are all there with the dash's dimmed, the voice's group is there, the help lists the common questions and the pod's.
 * (A debug build's test: the experimental group and the debug tools exist in it.)
 */
@RunWith(AndroidJUnit4::class)
class PodModeAjustesAjudaTest {
    @get:Rule val compose = createComposeRule()

    private val actions = SettingsActions({}, {}, {}, {})

    private fun settings(pod: Boolean) = compose.setContent { SettingsScreen(REauSettings(), actions, pod = pod) }

    private fun gone(vararg tags: String) = tags.forEach { compose.onNodeWithTag(it).assertDoesNotExist() }

    private fun there(vararg tags: String) = tags.forEach { compose.onNodeWithTag(it).performScrollTo().assertIsDisplayed() }

    @Test
    fun theDashModeHasEveryGroupItAlwaysHad() {
        settings(pod = false)
        there(
            "group_screen_keep", "group_language", "group_map", "group_on_dash", "group_joystick", "group_video_profiles", "group_advanced", "debug",
        )
        there("lock_mode", "video_encoder", "dash_phone_status", "dash_music", "dash_album_art", "dash_maneuver_ring", "dash_volume_card", "dash_call_card", "no_dash_stop", "spoken_alerts")
        there("open_joystick", "answer_calls", "gemini", "actionEcho", "joystickLegend", "video_pace", "profile_a_locked")
        gone("group_voice", "group_on_pod", "experimental_dim_note", "group_card", "card_now")
        compose.openAdvanced()
        compose.onNodeWithTag("quiet_reaction").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("help_settings").assertIsDisplayed()
    }

    @Test
    fun thePodModeDrawsOnlyWhatServesIt() {
        settings(pod = true)
        there("group_advanced", "group_language", "group_map", "group_on_pod", "debug")
        there("dash_caller", "driving_side", "spoken_alerts", "use_location")
        // The time without the panel before the projection stops serves the Pod too, with words of its own (0.5.0).
        there("no_dash_stop")
        gone(
            "group_screen_keep", "lock_mode", "video_encoder", "group_on_dash", "dash_phone_status", "dash_music", "dash_album_art", "dash_maneuver_ring", "dash_volume_card",
            "dash_call_card", "group_joystick", "open_joystick", "answer_calls", "actionEcho", "joystickLegend", "group_video_profiles",
            "video_pace", "profile_a_locked",
            "group_card", "card_now",
        )
        // The voice's line is the pod's: its session passes the voice to Android Auto behind the switch.
        there("group_voice", "gemini")
        // No question of the settings is for the pod: no "?" in the bar.
        gone("help_settings")
    }

    @Test
    fun thePodModeHasNeitherTrialKeyOfThePodsGroupAndCallsTheCallerSwitchACallAlert() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.setContent { SettingsScreen(REauSettings(tripperPod = true), actions, pod = true) }
        gone("pod_touch_offset", "pod_zero_meters")
        for (n in listOf("NO_OFFSET", "CENTER_OFFSET")) gone("pod_touch_offset_$n")
        there("dash_caller")
        compose.onNodeWithText(context.getString(R.string.caller_title_pod)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.caller_sub_pod)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theDashModeKeepsWhoIsCallingAndOnTheDash() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        settings(pod = false)
        there("dash_caller")
        compose.onNodeWithText(context.getString(R.string.caller_title)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.caller_sub)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.group_on_dash), ignoreCase = true).performScrollTo().assertIsDisplayed()
        gone("pod_touch_offset", "pod_zero_meters")
    }

    @Test
    fun theAdvancedLinesAreAllThereAndTheDashOnesAreDimmed() {
        settings(pod = true)
        // The group starts folded: nothing of it is there until it is tapped.
        gone("resume_after_kill", "experimental_dim_note")
        compose.openAdvanced()
        compose.onNodeWithTag("present_as_google_head_unit").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("resume_after_kill").performScrollTo().assertIsEnabled()
        val dimmed = listOf("quiet_reaction", "key_insist", "trial_video_numbers", "trial_route_place")
        for (tag in dimmed) compose.onNodeWithTag(tag).performScrollTo().assertIsNotEnabled()
        there("experimental_dim_note")
        // The dimmed ones have no "NA HORA" chip (they count for nothing in the pod mode); the one that serves both keeps its own.
        // The chip is inside the row (merged into it), so it is looked for in the unmerged tree.
        val chips = listOf("quiet_reaction_now_chip")
        for (tag in chips) compose.onNodeWithTag(tag, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("resume_after_kill_now_chip", useUnmergedTree = true).assertExists()
    }

    @Test
    fun theDebugToolsOfThePodModeHaveNoDashButton() {
        settings(pod = true)
        compose.openDebug()
        there("debug_fire_phone_hot", "debug_alert_channel", "debug_fault_decoder", "debug_fault_focus", "record_sessions")
        // The Pod's own cases (13/12/2026), in the warnings and in the failures, and the Pod's arrow test (off: no Pod ready here) in the place of the dash's.
        there("debug_fire_pod_lost", "debug_fire_pod_pin_refused", "debug_fire_pod_pin_timeout", "debug_fire_pod_not_found")
        there("debug_fault_pod_lost", "debug_fault_pod_pin_refused", "debug_fault_pod_pin_timeout", "debug_fault_pod_not_found", "debug_pod_arrow_off")
        gone("record_video", "debug_fire_dash_stuck", "debug_fire_no_dash", "debug_arrow", "debug_arrow_off")
    }

    @Test
    fun theDebugToolsOfTheDashModeAreAllThere() {
        settings(pod = false)
        compose.openDebug()
        there("record_video", "record_sessions", "debug_fire_dash_stuck", "debug_fire_phone_hot", "debug_fire_no_dash", "debug_alert_channel", "debug_fault_decoder", "debug_arrow_off")
        gone(
            "debug_fire_pod_lost", "debug_fire_pod_pin_refused", "debug_fire_pod_pin_timeout", "debug_fire_pod_not_found", "debug_fault_pod_lost", "debug_fault_pod_not_found",
            "debug_pod_arrow", "debug_pod_arrow_off",
        )
    }

    @Test
    fun theHelpPageOfThePodListsTheCommonQuestionsAndThePodsOwn() {
        compose.setContent { HelpScreen(onBack = {}, pod = true) }
        there("help_group_home", "help_group_aa", "help_group_permissions")
        gone("help_group_joystick", "help_item_joystick_profile", "help_group_lock", "help_group_settings", "help_item_pocket", "help_item_mask", "help_item_destination", "help_item_waze_zoom")
        there("help_item_pod_pairing", "help_item_pod_pin", "help_item_pod_not_found", "help_item_pod_gave_up", "help_item_helmet", "help_item_destination_pod", "help_item_offline_route_pod", "help_item_pod_bluetooth")
        compose.onNodeWithTag("help_item_destination_pod_row").performScrollTo().performClick()
        there("help_item_destination_pod_answer")
    }

    @Test
    fun theHelpPageOfTheDashHasNothingOfThePod() {
        compose.setContent { HelpScreen(onBack = {}) }
        there("help_group_home", "help_group_aa", "help_group_joystick", "help_group_lock", "help_group_settings", "help_group_permissions", "help_item_pocket", "help_item_destination", "help_item_joystick_profile")
        gone("help_item_pod_pin", "help_item_destination_pod", "help_item_offline_route_pod", "help_item_pod_bluetooth")
    }

    @Test
    fun theWallpaperButtonIsThereStoppedInTheDashModeAndNotInThePodMode() {
        compose.setContent { MainScreen(MainUiState(Projection(), podInUse = false), {}, {}, {}) }
        there("card")
    }

    @Test
    fun theWallpaperButtonIsNotInThePodMode() {
        compose.setContent { MainScreen(MainUiState(Projection(), podInUse = true), {}, {}, {}) }
        gone("card")
    }

    @Test
    fun theWeatherOfThePodModeIsAReadingWithNoSwitch() {
        compose.setContent { WeatherScreen(enabled = true, onToggle = {}, pod = true) {} }
        gone("dash_weather", "weather_sent")
        there("weather_state")
    }

    @Test
    fun theWeatherOfTheDashModeHasTheSwitchAndWhatWasSent() {
        compose.setContent { WeatherScreen(enabled = true, onToggle = {}) {} }
        there("dash_weather", "weather_state", "weather_sent")
    }
}
