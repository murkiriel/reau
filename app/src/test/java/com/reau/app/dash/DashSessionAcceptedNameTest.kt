package com.reau.app.dash

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The advice to check the Wi-Fi name is for a name that may be wrong. A dash that has accepted a key made with it proves it right, also for the connections that come
 * after (ride of 22/12/2026, 10:54: two connections had been accepted, then the key got no answer and the log said "Check SSID"). A real [DashSession] against
 * [FakeDashPeer] over the loopback; each wait that runs out takes the real 15 s.
 */
class DashSessionAcceptedNameTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L })
    private val session = DashSession(scope, socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest) })
    private val failures = CopyOnWriteArrayList<String>()

    @After
    fun tearDown() {
        session.disconnect()
        scope.cancel()
        fake.close()
    }

    private fun await(what: String, until: () -> Boolean) {
        val end = System.nanoTime() + 25_000 * 1_000_000L
        while (!until()) {
            assertTrue("timed out waiting for $what (state ${session.state.value})", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    /** One connection whose key gets no answer, from a dash that otherwise talks (enough packets not to be a quiet one): what it failed with. */
    private fun unanswered(name: String): String {
        val keys = fake.countOf(0x08, 0x00)
        val before = failures.size
        session.connect(name)
        await("the session key") { fake.countOf(0x08, 0x00) > keys }
        repeat(DashSession.FEW_PACKETS) { fake.ackPFrame() }
        await("the wait to run out") { failures.size > before }
        return failures.last()
    }

    @Test
    fun `after the dash accepted the name, a key with no answer does not blame it, and another name is still to be checked`() {
        session.onError = { failures += it }
        session.connect(NAME)
        await("the first key accepted") { session.state.value == DashState.READY }
        session.fail("Lost connection to dash")
        fake.ignoreSessionKeys = true

        val again = unanswered(NAME)
        assertTrue(again, again.startsWith("Auth timed out — the dash answered but did not accept this time"))
        assertFalse(again, "Check SSID" in again)

        assertEquals(
            "Auth timed out — the dash answered but never accepted (no 07 01 01). Check SSID matches 'RE_****99'. ${DashSession.DIGITAL_HINT}",
            unanswered(OTHER),
        )
    }

    private companion object {
        const val NAME = "RE_AB12_345678"
        const val OTHER = "RE_CD34_999999"
    }
}
