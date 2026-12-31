package com.reau.app.ui

import androidx.lifecycle.Lifecycle
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.settings.REauSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The notice of the trips goes up only when nothing else has the screen, never with the panel, and nothing is recorded by leaving it. */
class TripNoticeTest {
    private val quiet = TripNoticeLook.Screen(resumed = true, taken = false, overlayOpen = false, panelAsking = false, lockNotice = false)

    @Test
    fun `it waits for whatever else has the screen`() {
        assertTrue(TripNoticeLook.free(quiet))
        for (busy in listOf(quiet.copy(resumed = false), quiet.copy(taken = true), quiet.copy(overlayOpen = true), quiet.copy(panelAsking = true), quiet.copy(lockNotice = true))) {
            assertFalse(busy.toString(), TripNoticeLook.free(busy))
        }
    }

    @Test
    fun `it is for a phone that is not projecting`() {
        assertTrue(TripNoticeLook.idle(Projection()))
        for (phase in Phase.entries.filter { it != Phase.STOPPED }) assertFalse(phase.name, TripNoticeLook.idle(Projection(phase)))
    }

    @Test
    fun `each button keeps its own answer, and a yes alone asks for the location, when it is missing`() {
        for (yes in listOf(true, false)) {
            val kept = TripNoticeLook.answered(REauSettings(), yes)
            assertEquals(yes to true, kept.tripHistory to kept.tripHistoryAnswered)
            assertEquals(yes, kept.recordsTrips)
        }
        assertTrue(TripNoticeLook.asksLocation(yes = true, granted = false))
        assertFalse(TripNoticeLook.asksLocation(yes = true, granted = true))
        assertFalse(TripNoticeLook.asksLocation(yes = false, granted = false))
    }

    @Test
    fun `left with no answer it comes back after the app is left, and a turn of the screen is no leaving`() {
        assertTrue(TripNoticeLook.leftApp(Lifecycle.Event.ON_STOP, turning = false))
        assertFalse(TripNoticeLook.leftApp(Lifecycle.Event.ON_STOP, turning = true))
        for (event in Lifecycle.Event.entries.filter { it != Lifecycle.Event.ON_STOP }) assertFalse(event.name, TripNoticeLook.leftApp(event, turning = false))
    }

    @Test
    fun `it is on the main screen, at the first opening too, and an answer alone is kept`() {
        val main = File("src/main/java/com/reau/app/MainScreens.kt").readText()
        assertTrue("seen whatever screen is on show", "val tripNotice = com.reau.app.ui.rememberTripNotice(live.projection)\n    if (nav.inAndroidAuto)" in main.replace("\r", ""))
        assertTrue("nav.kept.SaveableStateProvider(MAIN_SCREEN) { main() }\n        com.reau.app.ui.TripNoticeOnMain(tripNotice, live)\n" in main)
        assertFalse("the accepting of the terms puts nothing off", "afterTerms" in File("src/main/java/com/reau/app/MainActivity.kt").readText())
        val notice = File("src/main/java/com/reau/app/ui/TripNotice.kt").readText()
        assertTrue("it begins not put off", "val later = rememberSaveable { mutableStateOf(false) }\n" in notice)
        assertTrue("a projection lets it come back", "SideEffect { if (!state.idle) later.value = false }\n" in notice)
        assertTrue("so does leaving the app", "if (TripNoticeLook.leftApp(event, activity?.isChangingConfigurations == true)) later.value = false" in notice)
        assertTrue("val wanted = state.offered && !settings.tripHistoryAnswered && !state.putOff && state.idle && file == null\n" in notice)
        assertTrue("and not over the page of an opened file", "val file by TripOpen.state.collectAsStateWithLifecycle()\n" in notice)
        assertTrue("live.saveSettings(TripNoticeLook.answered(settings, yes))\n" in notice)
        assertTrue("if (TripNoticeLook.asksLocation(yes, granted)) activity.askRuntime(StartAsks.LOCATION)\n" in notice)
        assertEquals("from the two buttons alone", listOf("onAnswer(true)", "onAnswer(false)"), Regex("""onAnswer\((true|false)\)""").findAll(notice).map { it.value }.toList())
        assertTrue("REau's theme, which no screen gives it", "internal fun TripNotice(onAnswer: (Boolean) -> Unit, onDismiss: () -> Unit) = LockModeNoticeTheme {\n" in notice)
        assertTrue("leaving it answers nothing", "TripNotice(onDismiss = { state.putOff() }, onAnswer = { yes ->\n" in notice)
    }

    @Test
    fun `it is for an update up to 0_6_0 alone, by the numbers of the version`() {
        for (version in listOf("0.5.0", "0.5.9-dev+26.12.31-10.00", "0.6.0", "0.6.0-dev+27.01.02-09.00", "0.6")) assertTrue(version, TripNoticeLook.offered(bornNew = false, version))
        for (version in listOf("0.6.1", "0.7.0", "0.10.0", "1.0.0", "0.6.1-dev+27.01.02-09.00")) assertFalse(version, TripNoticeLook.offered(bornNew = false, version))
        assertFalse("never for a new install", TripNoticeLook.offered(bornNew = true, "0.6.0"))
        val notice = File("src/main/java/com/reau/app/ui/TripNotice.kt").readText()
        assertTrue("TripNoticeLook.offered(InstallStore.open(context).bornNew(), BuildConfig.VERSION_NAME)" in notice)
        val activity = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue("the recorder is told at the accept", "termsAccepted = true; settingsVersion++; com.reau.app.ui.tripsFromTerms(this)\n" in activity)
        assertTrue("TripWatch.follow(context, SettingsStore.open(context).load())" in notice)
    }
}
