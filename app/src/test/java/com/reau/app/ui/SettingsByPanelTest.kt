package com.reau.app.ui

import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.settings.Advanced
import com.reau.app.settings.REauSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The settings by panel (the owner's decisions of 11/12/2026 and 13/12/2026, `pod-tela-cheia-estudo.md` A.1): in the dash mode the settings screen has exactly the groups and lines it always had, in the same
 * order; in the pod mode the lines and groups that are only the dash's are not there, the experimental ones are all there (the dash's dimmed), the voice's group takes the place of the joystick's, and the
 * network server is left as it is (it comes back to the pod in another branch). The lists are written out in full: a line that moves from one mode to the other fails here.
 */
class SettingsByPanelTest {
    private val s = REauSettings()
    private val src = File("src/main")
    private fun strings(folder: String) = File(src, "res/$folder/strings.xml").readText()
    private fun text(folder: String, name: String) = Regex("""<string name="$name">([^<]*)</string>""").find(strings(folder))?.groupValues?.get(1)

    @Test
    fun `the dash mode draws the groups it always drew, in the order it always did`() {
        assertEquals(
            listOf(
                SettingsSection.NOW_STRIP, SettingsSection.PANEL_TYPE, SettingsSection.SCREEN_KEEP, SettingsSection.LANGUAGE, SettingsSection.MAP,
                SettingsSection.HOME, SettingsSection.ON_DASH, SettingsSection.JOYSTICK, SettingsSection.VIDEO_PROFILES, SettingsSection.ADVANCED, SettingsSection.DEBUG,
                SettingsSection.BACKUP,
                SettingsSection.UPDATE,
            ),
            SettingsSection.of(pod = false),
        )
    }

    @Test
    fun `the pod mode has no lock mode and encoder, no joystick, no video profiles and no wallpaper, and has the voice`() {
        assertEquals(
            listOf(
                SettingsSection.NOW_STRIP, SettingsSection.PANEL_TYPE, SettingsSection.LANGUAGE, SettingsSection.MAP, SettingsSection.HOME, SettingsSection.ON_DASH,
                SettingsSection.VOICE, SettingsSection.ADVANCED, SettingsSection.DEBUG, SettingsSection.BACKUP, SettingsSection.UPDATE,
            ),
            SettingsSection.of(pod = true),
        )
        // The order of the groups both modes have is the same: the pod's list is the dash's with some groups out.
        // The voice's group is the pod's alone, in the place the joystick's group has in the dash's list.
        val common = SettingsSection.of(true).filter { it != SettingsSection.VOICE }
        assertEquals(SettingsSection.of(false).filter { it in common }, common)
        val pod = SettingsSection.of(true)
        assertEquals("right after the lines of the panel and before the group Avançado", SettingsSection.ON_DASH to SettingsSection.ADVANCED, pod[pod.indexOf(SettingsSection.VOICE) - 1] to pod[pod.indexOf(SettingsSection.VOICE) + 1])
        // The voice's group is the pod's (its session passes the voice to Android Auto behind the switch): in the dash mode the same switch is in the joystick's group.
        assertTrue(SettingsSection.VOICE in SettingsSection.of(true))
        assertFalse(SettingsSection.VOICE in SettingsSection.of(false))
        assertEquals(Serves.POD, SettingsSection.VOICE.serves)
    }

    @Test
    fun `the screen draws the groups of the mode in the order of that list, and the dash mode's call is the one with no mode`() {
        val screen = File(src, "java/com/reau/app/ui/SettingsScreen.kt").readText()
        assertTrue(screen.contains("for (section in SettingsSection.of(pod)) {"))
        val calls = listOf(
            "NowStrip(pod)", "PanelTypeGroup(settings, change, projectionOn, moto)", "ScreenKeepGroup(settings, change)",
            "LanguageGroup(actions.onLanguage)", "MapGroup(settings, change)", "HomeGroup(settings, change)", "OnDashGroup(settings, change, pod)", "JoystickGroup(settings, change, onOpenJoystick)",
            "VoiceGroup(settings, change)", "VideoProfilesGroup(settings, change)", "AdvancedGroup(settings, change, pod = pod)",
            "DebugGroup(settings, change, actions, say, pod)", "BackupGroup(onOpenBackup)", "UpdateGroup(settings, change)",
        )
        val at = calls.map { screen.indexOf("-> $it") }
        assertTrue("every group is called, in the order of the sections: $at", at.all { it >= 0 } && at == at.sorted())
        assertEquals("a section for each call", calls.size, SettingsSection.entries.size)
        assertTrue("the dash is the default of the screen", screen.contains("pod: Boolean = false,"))
    }

    @Test
    fun `the group of the dash's lines has them all in the dash mode and four in the pod mode`() {
        assertEquals(
            listOf(
                "dash_phone_status", "dash_caller", "dash_music", "dash_album_art", "dash_maneuver_ring", "dash_volume_card", "dash_call_card", "driving_side", "no_dash_stop",
                "spoken_alerts",
            ),
            onDashRows(s, {}, pod = false).map { it.tag },
        )
        assertEquals(listOf("dash_caller", "driving_side", "no_dash_stop", "spoken_alerts"), onDashRows(s, {}, pod = true).map { it.tag })
        // The two lines the pod shares have the words that fit it (not "on the dash", not the alerts of a dash that goes), and the dash mode keeps the old words.
        val screen = File(src, "java/com/reau/app/ui/SettingsScreen.kt").readText()
        assertTrue(screen.contains("stringResource(PodCardsLook.callerTitle(pod)), s.dashCaller,"))
        assertTrue(screen.contains("sub = stringResource(PodCardsLook.callerSub(pod)),"))
        assertTrue(screen.contains("if (pod) R.string.spoken_alerts_pod else R.string.spoken_alerts, s.spokenAlerts,"))
        assertTrue(screen.contains("val title = if (pod) R.string.group_on_pod else R.string.group_on_dash"))
    }

    @Test
    fun `the main screen's group has the switch of where the bike was left, in both modes, and says what it needs with the trips off`() {
        val group = File(src, "java/com/reau/app/ui/SettingsHome.kt").readText()
        assertTrue("title, s.parkedPlace, { change(s.copy(parkedPlace = it)) }, \"parked_place\", now = true," in group)
        assertTrue("if (s.recordsTrips) R.string.parked_switch_sub else R.string.parked_switch_needs" in group)
        assertEquals(Serves.BOTH, SettingsSection.HOME.serves)
    }

    @Test
    fun `the voice group has the one line, the same setting the joystick's group calls Gemini`() {
        assertEquals(listOf("gemini"), voiceRows(s, {}).map { it.tag })
        assertTrue("the pod's line: its session passes the voice to Android Auto", voiceRows(s, {}).all { it.serves == Serves.POD })
        assertTrue(voiceRows(s, {}).all { it.serves.shownIn(true) && !it.serves.shownIn(false) })
        assertFalse("a line not wired is drawn in no mode", Serves.LATER.shownIn(true) || Serves.LATER.shownIn(false))
        assertTrue(Serves.BOTH.shownIn(true) && Serves.BOTH.shownIn(false))
        assertTrue(Serves.DASH.shownIn(false) && !Serves.DASH.shownIn(true))
        assertTrue(Serves.POD.shownIn(true) && !Serves.POD.shownIn(false))
        // The dash mode keeps its line where and as it was: in the joystick's group, with "by the joystick" (the voice group is not drawn there).
        val screen = File(src, "java/com/reau/app/ui/SettingsScreen.kt").readText()
        assertTrue(screen.contains("{ SettingSwitch(R.string.gemini_title, R.string.by_joystick_sub, R.string.gemini, s.gemini, \"gemini\") { change(s.copy(gemini = it)) } },"))
        assertTrue(screen.replace(Regex("\\s+"), " ").contains("R.string.voice_gemini_title, voiceSub(s.gemini, helmet, microphoneGranted), R.string.voice_gemini_info, s.gemini, \"gemini\""))
    }

    @Test
    fun `the lines of the group Avançado are all there in both modes, the dash's dimmed in the pod mode, the trials among them (the identity is plain)`() {
        val tags = listOf(
            "present_as_google_head_unit", "android_auto_vehicle", "map_crop_always",
            "resume_after_kill", "quiet_reaction",
        ) + Advanced.TRIALS
        assertEquals(tags, advancedRows(s, {}, debugBuild = true, pod = false).map { it.tag })
        assertEquals(tags, advancedRows(s, {}, debugBuild = true, pod = true).map { it.tag })
        assertEquals(
            mapOf("present_as_google_head_unit" to Serves.BOTH, "android_auto_vehicle" to Serves.BOTH, "map_crop_always" to Serves.DASH, "resume_after_kill" to Serves.BOTH, "quiet_reaction" to Serves.DASH) + Advanced.TRIALS.associateWith { Serves.DASH },
            advancedRows(s, {}, debugBuild = true, pod = true).associate { it.tag to it.serves },
        )
        val release = listOf("present_as_google_head_unit", "android_auto_vehicle", "map_crop_always")
        assertEquals("a release has the identity and the vehicle", release,
            advancedRows(s, {}, debugBuild = false, pod = true).map { it.tag })
    }

    @Test
    fun `an experimental line is plain in the dash mode, and in the pod mode says both panels or is dimmed and cannot be switched`() {
        val code = File(src, "java/com/reau/app/ui/AdvancedSection.kt").readText()
        assertTrue(code.contains("fun mode(serves: Serves) = if (!pod) ExperimentalMode.PLAIN else if (serves == Serves.DASH) ExperimentalMode.DASH_ONLY else ExperimentalMode.BOTH"))
        val switch = File(src, "java/com/reau/app/ui/SettingsDebug.kt").readText()
        assertTrue(switch.contains("ExperimentalMode.PLAIN -> stringResource(sub)"))
        assertTrue(switch.contains("ExperimentalMode.BOTH -> stringResource(R.string.experimental_both)"))
        // The dimmed line keeps its own line, with "Only on the Tripper Dash" under it, and drops the chip.
        assertTrue(switch.contains("ExperimentalMode.DASH_ONLY -> stringResource(sub) + \"\\n\" + stringResource(R.string.experimental_only_dash)"))
        assertTrue(switch.contains("now = now && mode != ExperimentalMode.DASH_ONLY"))
        assertTrue(switch.contains("enabled = mode != ExperimentalMode.DASH_ONLY"))
        val rows = File(src, "java/com/reau/app/ui/components/SettingsRows.kt").readText()
        assertTrue(rows.contains("Modifier.alpha(DISABLED_ALPHA)") && rows.contains("toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)"))
        // The note under the group is only in the pod mode.
        assertTrue(code.contains("if (pod && rows.any { it.serves == Serves.DASH }) {\n                Text(\n                    stringResource(R.string.experimental_dim_note)"))
    }

    @Test
    fun `the recordings of the debug group are both in the dash mode, and in the pod mode only the session's, which the pod's sides record`() {
        assertEquals(listOf("record_video", "record_sessions"), recordingRows(s, {}, pod = false).map { it.tag })
        assertEquals("the video sent to the dash is the dash's; the session's recording is both panels'", listOf("record_sessions"), recordingRows(s, {}, pod = true).map { it.tag })
        assertEquals(
            mapOf("record_video" to Serves.DASH, "record_sessions" to Serves.BOTH),
            recordingRows(s, {}, pod = false).associate { it.tag to it.serves },
        )
    }

    @Test
    fun `the lock mode's button and the wallpaper's are the dash's, and nothing changes in the dash mode`() {
        val stopped = Projection()
        val running = stopped.copy(phase = Phase.RUNNING, dash = DashLink.READY)
        assertTrue("the wallpaper button, stopped, dash mode", ModeButtonsLook.cardShown(stopped, pod = false))
        assertFalse("not in the pod mode", ModeButtonsLook.cardShown(stopped, pod = true))
        assertFalse("not while stopping", ModeButtonsLook.cardShown(stopped.copy(stopping = true), pod = false))
        assertFalse("not with the projection on", ModeButtonsLook.cardShown(running, pod = false))
        assertTrue("the lock button, with the lock mode on and the dash ready", ModeButtonsLook.lockShown(running, lockModeOn = true, pod = false))
        assertFalse("not in the pod mode", ModeButtonsLook.lockShown(running, lockModeOn = true, pod = true))
        assertFalse("not with the lock mode off", ModeButtonsLook.lockShown(running, lockModeOn = false, pod = false))
        assertFalse("not with the dash not ready", ModeButtonsLook.lockShown(running.copy(dash = DashLink.OFF), lockModeOn = true, pod = false))
        val code = File(src, "java/com/reau/app/ui/MainModeButtons.kt").readText()
        assertTrue(code.contains("if (ModeButtonsLook.cardShown(p, pod)) {") && code.contains("if (ModeButtonsLook.lockShown(p, lockModeOn, pod)) {"))
        assertTrue(File(src, "java/com/reau/app/ui/MainScreen.kt").readText().contains("ModeButtons(p, state.lockModeOn, extras, PodLook.podSide(p, state.podInUse))"))
    }

    @Test
    fun `the weather screen is a reading in the pod mode, with no switch and no line of what the dash was sent`() {
        assertTrue(WeatherLook.switchShown(pod = false))
        assertFalse(WeatherLook.switchShown(pod = true))
        assertTrue(WeatherLook.sentShown(pod = false))
        assertFalse(WeatherLook.sentShown(pod = true))
        assertTrue("the dash mode waits for the switch", !WeatherLook.reading(enabled = false, pod = false) && WeatherLook.reading(enabled = true, pod = false))
        assertTrue("the pod mode has none to wait for", WeatherLook.reading(enabled = false, pod = true))
        val code = File(src, "java/com/reau/app/ui/WeatherScreen.kt").readText()
        assertTrue(code.contains("if (WeatherLook.switchShown(pod)) add { WeatherSwitch(enabled, onToggle) }") && code.contains("if (WeatherLook.sentShown(pod)) add { SentRow("))
        assertTrue(code.contains("val reading = WeatherLook.reading(enabled, pod)") && code.contains("if (reading && snapshot != null && now != null) {"))
    }

    @Test
    fun `the dash's DPI is in the fit panel, which the pod mode never draws, and the pod has its own density`() {
        val activity = File(src, "java/com/reau/app/MainActivity.kt").readText()
        assertTrue("the pod's Android Auto screen is its own, with no fit panel", activity.contains("if (pod) return com.reau.app.ui.PodAndroidAutoScreen(onBack, settings.podOrientation, settings.noDashStopMinutes)"))
        assertTrue(File(src, "java/com/reau/app/ui/FitPanel.kt").readText().contains("private fun DensityChoice("))
        assertFalse("the pod's screen does not draw the fit", File(src, "java/com/reau/app/ui/PodAndroidAutoScreen.kt").readText().contains("FitPanel"))
        assertTrue("the pod's density is its own setting", REauSettings::class.java.declaredFields.any { it.name == "podDensity" })
    }

    @Test
    fun `the network server is left as it was, in both modes`() {
        // The pod mode gets the network server back in another branch (pod-rede, which changes the badge's rule): this branch adds no rule of the server, so the files it created or changed
        // never name the badge's rule or the server's screen and switch.
        val touched = listOf(
            "Serves.kt", "ExperimentalMode.kt", "AdvancedSection.kt", "ModeButtonsLook.kt", "WeatherLook.kt", "WeatherScreen.kt", "Help.kt", "HelpScreen.kt", "HelpSheet.kt",
            "SettingsScreen.kt", "SettingsDebug.kt", "SettingsNoDashStop.kt", "MainModeButtons.kt", "PermissionsScreen.kt", "PodAndroidAutoScreen.kt",
        )
        for (name in touched) {
            val body = File(src, "java/com/reau/app/ui/$name").readText()
            for (word in listOf("serverBadgeShown", "ServerBadge", "ServerScreen", "WebSection", "networkServer", "webView")) assertFalse("$name names $word", body.contains(word))
        }
    }

    @Test
    fun `the new texts of the settings are in the four languages and say the new words`() {
        val keys = listOf(
            "group_on_pod", "group_voice", "voice_gemini_title", "voice_gemini_sub", "voice_gemini_sub_no_helmet", "voice_gemini_sub_no_permission", "voice_gemini_info", "caller_sub_pod", "caller_title_pod", "spoken_alerts_pod", "experimental_only_dash",
            "experimental_both", "experimental_dim_note",
        )
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            for (key in keys) {
                val body = text(folder, key)
                assertTrue("$folder/$key", !body.isNullOrBlank())
                if (folder != "values") assertNotEquals("$folder/$key is the English text", text("values", key), body)
            }
        }
        assertEquals("Voz do Android Auto (Gemini)", text("values-pt", "voice_gemini_title"))
        assertEquals("Android Auto voice (Gemini)", text("values", "voice_gemini_title"))
        assertEquals("Voz", text("values-pt", "group_voice"))
        assertEquals("Só no Tripper Dash", text("values-pt", "experimental_only_dash"))
        assertEquals("Vale nos dois painéis", text("values-pt", "experimental_both"))
        assertEquals("As apagadas não valem para o Tripper Pod.", text("values-pt", "experimental_dim_note"))
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            assertFalse("$folder: no joystick in the voice's texts", listOf("voice_gemini_title", "voice_gemini_sub", "voice_gemini_sub_no_helmet", "voice_gemini_sub_no_permission", "voice_gemini_info").any { text(folder, it)!!.contains("joystick", ignoreCase = true) })
            // The pod's spoken alerts keep the two that happen with no dash: no dash gone or stuck, no Wi-Fi of the phone.
            val spoken = text(folder, "spoken_alerts_pod")!!.lowercase()
            assertFalse("$folder: $spoken", listOf("wi-fi", "wi‑fi", "वाई-फ़ाई").any { spoken.contains(it) })
        }
        val pt = text("values-pt", "spoken_alerts_pod")!!
        assertTrue(pt.contains("celular quente") && pt.contains("bateria baixa") && pt.contains("Pod perdido") && !pt.contains("painel"))
    }
}
