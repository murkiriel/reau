package com.reau.app.service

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
}
