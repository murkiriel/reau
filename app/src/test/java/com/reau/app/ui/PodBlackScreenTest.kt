package com.reau.app.ui

import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.pod.PodRoute
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the Pod mode's full screen says of a picture that is gone. */
class PodBlackScreenTest {
    private val up = Projection(phase = Phase.RUNNING, podMode = true, androidAuto = AaLinkState.ACTIVE, pod = PodLink.READY)

    @Test
    fun `a live session says nothing, even one that sends no frames for now`() {
        assertNull(podBlack(up, gone = true))
        assertNull("silent, but the home screen does not say so yet", podBlack(up.copy(aaNoVideo = true), gone = false))
    }

    @Test
    fun `Android Auto away is said only once it has lasted, in the words of its link`() {
        for (state in AaLinkState.entries.filter { it != AaLinkState.ACTIVE }) {
            val away = up.copy(androidAuto = state)
            assertNull("$state: a quick reconnect", podBlack(away, gone = false))
            assertEquals("$state", PodBlack(ScreenText.androidAuto(state), named = true), podBlack(away, gone = true))
        }
        val repair = up.copy(androidAuto = AaLinkState.DROPPED, aaRepair = true)
        assertEquals(PodBlack(R.string.headline_android_auto_repair), podBlack(repair, gone = true))
        assertNull(podBlack(repair, gone = false))
    }

    @Test
    fun `the home screen's no picture is said at once`() {
        val black = up.copy(aaNoVideo = true, podVideoSure = true, podBlackSeen = true)
        assertEquals(PodBlack(R.string.headline_android_auto_no_video), podBlack(black, gone = false))
    }

    @Test
    fun `with no running Pod mode there is nothing to say`() {
        val away = up.copy(androidAuto = AaLinkState.DROPPED)
        assertNull(podBlack(away.copy(phase = Phase.STOPPED), gone = true))
        assertNull(podBlack(away.copy(phase = Phase.PREPARING), gone = true))
        assertNull(podBlack(away.copy(podMode = false), gone = true))
    }

    @Test
    fun `it takes the place of the waiting route and of the reserve picture, after the position`() {
        fun up(disobeyed: Boolean, black: Boolean) =
            podNotice(disobeyed, rotationClosed = false, fallback = true, fallbackClosed = false, route = PodRoute.WAITING_DISTANCE, pod = PodLink.READY, black = black)
        assertEquals(PodNotice.ROTATION, up(disobeyed = true, black = true))
        assertEquals(PodNotice.BLACK, up(disobeyed = false, black = true))
        assertEquals(PodNotice.FALLBACK, up(disobeyed = false, black = false))
        assertEquals(PodNotice.BLACK, podNotice(false, false, false, false, PodRoute.WAITING_DISTANCE, PodLink.READY, black = true))
    }
}
