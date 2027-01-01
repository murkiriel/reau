package com.reau.app.ui

import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import com.reau.app.trips.TripRig
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The card "Onde estacionei" is not there with the projection coming up, nor with the dash or the Pod connected (the owner's word of 31/12/2026). */
class TripParkedShownTest {
    private fun shown(state: Projection, nowMs: Long = LATER) = TripParkedLook.shownFromMs(state)?.let { nowMs >= it } == true
    private val dashGone = TripRig.DASH_LOST.copy(dashGoneAtMs = GONE)
    private val podGone = TripRig.POD_LOST.copy(podLostAtMs = GONE)

    @Test
    fun `with the projection off it is there, also while it is being switched off`() {
        assertTrue(shown(Projection(), nowMs = 0))
        assertTrue(shown(Projection(stopping = true), nowMs = 0))
    }

    @Test
    fun `not while it is being switched on, before the panel has connected`() {
        assertFalse(shown(Projection(Phase.PREPARING)))
        assertFalse(shown(Projection(Phase.PREPARING, podMode = true)))
        assertFalse(shown(TripRig.SEARCHING))
        assertFalse(shown(TripRig.POD_SEARCHING))
        assertFalse("a first try that failed is not a panel gone", shown(Projection(Phase.RUNNING, dash = DashLink.DROPPED, dashGoneAtMs = GONE)))
    }

    @Test
    fun `not with the dash or the Pod connected, nor with the Pod on its clock`() {
        assertFalse(shown(TripRig.DASH))
        assertFalse(shown(TripRig.POD))
        assertFalse(shown(TripRig.POD_ON_CLOCK))
        assertFalse(shown(TripRig.POD_ON_CLOCK.copy(podLostAtMs = GONE)))
    }

    @Test
    fun `again once the panel that had connected has been gone for half a minute, so that a short loss does not make it blink`() {
        assertEquals(30_000L, TripParkedLook.PANEL_GONE_MS)
        for (lost in listOf(dashGone, dashGone.copy(dash = DashLink.CONNECTING), podGone, podGone.copy(pod = PodLink.SCANNING))) {
            assertEquals(GONE + 30_000, TripParkedLook.shownFromMs(lost))
            assertFalse(shown(lost, nowMs = GONE + 29_999))
            assertTrue(shown(lost, nowMs = GONE + 30_000))
        }
        assertNull("with no word of when it went", TripParkedLook.shownFromMs(TripRig.DASH_LOST.copy(dashGoneAtMs = null)))
    }

    @Test
    fun `there with the server for the browser alone, and the wallpaper mode goes by its dash`() {
        for (phase in listOf(Phase.PREPARING, Phase.RUNNING)) {
            assertTrue(shown(Projection(phase, networkServer = true), nowMs = 0))
            assertFalse(shown(Projection(phase, card = true)))
            assertFalse(shown(Projection(phase, card = true, dash = DashLink.READY, dashWasReady = true)))
        }
        assertFalse("the Pod has its panel whatever the server", shown(TripRig.POD.copy(networkServer = true)))
    }

    @Test
    fun `each mode goes by its own panel`() {
        assertFalse(shown(TripRig.POD_SEARCHING.copy(dashWasReady = true, dashGoneAtMs = GONE)))
        assertFalse(shown(TripRig.SEARCHING.copy(podWasReady = true, podLostAtMs = GONE)))
    }

    @Test
    fun `hidden, the card is not in the screen at all, so its GPS and compass stop with it`() {
        val card = source()
        assertTrue("val due = parkedDue(state.projection)\n    if (state.parkedOn && (due || held != null)) {\n        key(side, moto?.number) {" in card)
        assertTrue("            onPauseOrDispose {\n                clock.cancel()\n                watch.stop()\n" in card)
        assertTrue("the screen is drawn again when its time comes", "delay((from - MonotonicClock.nowMs()).coerceAtLeast(0))\n            value = from\n" in card)
    }

    @Test
    fun `a card that still has an answer to give stays, and says it also when it goes`() {
        val card = source()
        assertTrue("var held by rememberSaveable { mutableStateOf<Boolean?>(null) }\n    val side = held ?: pod\n" in card)
        assertTrue("{ held = side.takeIf { _ -> it } }" in card)
        assertTrue("LaunchedEffect(update.owes) { onHold(update.owes) }\n" in card)
        assertTrue("return ParkedUpdating(wait.looking, wait.looking || wait.interrupted) {" in card)
        assertTrue("says.launch { snackbar.showSnackbar(words.getValue(how)) }\n" in card)
        assertTrue("val says = rememberCoroutineScope()\n" in card)
    }

    private fun source() = File("src/main/java/com/reau/app/ui/TripHomeCard.kt").readText()

    private companion object {
        const val GONE = 1_000_000L
        const val LATER = GONE + 3_600_000
    }
}
