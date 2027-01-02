package com.reau.app.service

import com.reau.app.pod.PodFailure
import com.reau.app.pod.PodRest
import com.reau.app.pod.PodState
import org.junit.Assert.assertEquals
import org.junit.Test

/** The pod session's states as the machine's links. */
class PodLinksTest {
    @Test
    fun `every state of the session is a link, and the pod back on its clock is still ready`() {
        val expected = mapOf(
            PodState.IDLE to PodLink.OFF,
            PodState.SCANNING to PodLink.SCANNING,
            PodState.CONNECTING to PodLink.CONNECTING,
            PodState.HANDSHAKE to PodLink.CONNECTING,
            PodState.PIN_NEEDED to PodLink.PIN_NEEDED,
            PodState.READY to PodLink.READY,
            PodState.STANDBY to PodLink.READY,
            PodState.RETRY_WAIT to PodLink.DROPPED,
            PodState.GAVE_UP to PodLink.GAVE_UP,
            PodState.BLUETOOTH_OFF to PodLink.BLUETOOTH_OFF,
        )
        assertEquals(PodState.entries.toSet(), expected.keys)
        for ((state, link) in expected) assertEquals("$state", link, PodLinks.of(state))
    }

    @Test
    fun `at rest it is the pod that is told, on its clock or gone, and of the link made again only that it is up`() {
        fun told(link: PodLink, gone: Boolean = false) = ProjectionEvent.PodChanged(link, goneAtRest = gone)
        val clock = ProjectionEvent.PodChanged(PodLink.READY, onClock = true)
        // How each state is told with the pod not at rest, on its clock, and gone: the order of PodRest.
        val expected = mapOf(
            PodState.IDLE to listOf(told(PodLink.OFF), told(PodLink.OFF), told(PodLink.OFF)),
            PodState.SCANNING to listOf(told(PodLink.SCANNING), clock, told(PodLink.SCANNING, gone = true)),
            PodState.CONNECTING to listOf(told(PodLink.CONNECTING), clock, told(PodLink.CONNECTING, gone = true)),
            PodState.HANDSHAKE to listOf(told(PodLink.CONNECTING), clock, told(PodLink.CONNECTING, gone = true)),
            PodState.PIN_NEEDED to listOf(told(PodLink.PIN_NEEDED), told(PodLink.PIN_NEEDED, gone = true), told(PodLink.PIN_NEEDED, gone = true)),
            PodState.READY to listOf(told(PodLink.READY), clock.copy(quietLink = true), told(PodLink.READY)),
            PodState.STANDBY to listOf(clock, clock, told(PodLink.SCANNING, gone = true)),
            PodState.RETRY_WAIT to listOf(told(PodLink.DROPPED), told(PodLink.DROPPED, gone = true), told(PodLink.DROPPED, gone = true)),
            PodState.GAVE_UP to listOf(told(PodLink.GAVE_UP), told(PodLink.GAVE_UP, gone = true), told(PodLink.GAVE_UP, gone = true)),
            PodState.BLUETOOTH_OFF to listOf(told(PodLink.BLUETOOTH_OFF), told(PodLink.BLUETOOTH_OFF, gone = true), told(PodLink.BLUETOOTH_OFF, gone = true)),
        )
        assertEquals(PodState.entries.toSet(), expected.keys)
        for ((state, rows) in expected) assertEquals("$state", rows, PodRest.entries.map { PodLinks.change(state, null, it) })
    }

    @Test
    fun `why the session gave up goes with the state that gave up and with no other`() {
        for (state in PodState.entries) for (rest in PodRest.entries) {
            val why = PodFailure.NOT_FOUND.takeIf { state == PodState.GAVE_UP }
            assertEquals("$state $rest", why, PodLinks.change(state, PodFailure.NOT_FOUND, rest).failure)
        }
    }
}
