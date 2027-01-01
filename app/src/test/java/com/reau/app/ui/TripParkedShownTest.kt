package com.reau.app.ui

import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import com.reau.app.trips.TripRig
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The card "Onde estacionei" is not there with the projection coming up, nor with the dash or the Pod connected (the owner's word of 31/12/2026). */
class TripParkedShownTest {
    private fun shown(state: Projection) = TripParkedLook.shown(state)

    @Test
    fun `with the projection off it is there, also while it is being switched off`() {
        assertTrue(shown(Projection()))
        assertTrue(shown(Projection(stopping = true)))
    }

    @Test
    fun `not while it is being switched on, before the panel has connected`() {
        assertFalse(shown(Projection(Phase.PREPARING)))
        assertFalse(shown(Projection(Phase.PREPARING, podMode = true)))
        assertFalse(shown(TripRig.SEARCHING))
        assertFalse(shown(TripRig.POD_SEARCHING))
        assertFalse("a first try that failed is not a panel gone", shown(Projection(Phase.RUNNING, dash = DashLink.DROPPED)))
    }

    @Test
    fun `not with the dash or the Pod connected, nor with the Pod on its clock`() {
        assertFalse(shown(TripRig.DASH))
        assertFalse(shown(TripRig.POD))
        assertFalse(shown(TripRig.POD_ON_CLOCK))
    }

    @Test
    fun `again once the panel that had connected is gone`() {
        assertTrue(shown(TripRig.DASH_LOST))
        assertTrue(shown(TripRig.DASH_LOST.copy(dash = DashLink.CONNECTING)))
        assertTrue(shown(TripRig.POD_LOST))
        assertTrue(shown(TripRig.POD_LOST.copy(pod = PodLink.SCANNING)))
    }

    @Test
    fun `each mode goes by its own panel`() {
        assertFalse(shown(TripRig.POD_SEARCHING.copy(dashWasReady = true)))
        assertFalse(shown(TripRig.SEARCHING.copy(podWasReady = true)))
    }

    @Test
    fun `hidden, the card is not in the screen at all, so its GPS and compass stop with it`() {
        val card = File("src/main/java/com/reau/app/ui/TripHomeCard.kt").readText()
        assertTrue("if (state.parkedOn && TripParkedLook.shown(state.projection)) key(pod) { TripHomeCard(state, extras, snackbar, pod) }\n" in card)
        assertTrue("            onPauseOrDispose {\n                clock.cancel()\n                watch.stop()\n" in card)
    }
}
