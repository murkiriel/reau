package com.reau.app.ui

import com.reau.app.service.Phase
import com.reau.app.service.Projection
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
    fun `it is on the main screen, put off after a projection and after the terms, and an answer alone is kept`() {
        val main = File("src/main/java/com/reau/app/MainScreens.kt").readText()
        assertTrue("seen whatever screen is on show", "val tripNotice = com.reau.app.ui.rememberTripNotice(live.projection)\n    if (nav.inAndroidAuto)" in main.replace("\r", ""))
        assertTrue("nav.kept.SaveableStateProvider(MAIN_SCREEN) { main() }\n        com.reau.app.ui.TripNoticeOnMain(tripNotice, live)\n" in main)
        val activity = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue("termsAccepted = true; com.reau.app.ui.TripNoticeLook.afterTerms = true\n" in activity)
        val notice = File("src/main/java/com/reau/app/ui/TripNotice.kt").readText()
        assertTrue("val wanted = !settings.tripHistoryAnswered && !state.putOff && state.idle\n" in notice)
        assertEquals("from the two buttons alone", listOf("onAnswer(true)", "onAnswer(false)"), Regex("""onAnswer\((true|false)\)""").findAll(notice).map { it.value }.toList())
        assertTrue("leaving it answers nothing", "TripNotice(onDismiss = { state.putOff() }, onAnswer = { yes ->\n" in notice)
    }
}
