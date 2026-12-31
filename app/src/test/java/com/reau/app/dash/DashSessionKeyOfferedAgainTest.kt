package com.reau.app.dash

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A dash that offers its public key again instead of confirming the session key is sent the key again (ride log: three offers a second after the key, nothing
 * answered, the wait ran out and the picture took 12 s more). A repeated or late offer sends nothing in a session that is confirmed. A real [DashSession] against
 * [FakeDashPeer] over the loopback.
 */
class DashSessionKeyOfferedAgainTest {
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
        val end = System.nanoTime() + 10_000 * 1_000_000L
        while (!until()) {
            assertTrue("timed out waiting for $what (state ${session.state.value}, $failures)", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    private fun keys() = fake.received.filter { it.type == 0x08 && it.sub == 0x00 }.map { it.value }

    private fun connect() {
        session.onError = { failures += it }
        session.connect("RE_AB12_345678")
    }

    /** Longer than the wait before a key goes again. */
    private fun letTheWaitPass() = Thread.sleep(DashSession.KEY_ANSWER_WAIT_MS + 700)

    @Test
    fun `a key that was lost goes again, the same one, when the dash offers its public key again`() {
        fake.loseSessionKeys = 1
        connect()
        await("the session to be ready") { session.state.value == DashState.READY }
        assertEquals("sent once again for the three offers", 2, keys().size)
        assertArrayEquals("the same packet", keys()[0], keys()[1])
        val (first, again) = fake.arrivalsMs(0x08, 0x00)
        assertTrue("not before the dash had time to confirm: ${again - first} ms", again - first >= DashSession.KEY_ANSWER_WAIT_MS - 100)
        assertTrue(failures.toString(), failures.isEmpty())
    }

    @Test
    fun `a dash that goes on offering is sent the key only so many times`() {
        fake.loseSessionKeys = Int.MAX_VALUE
        connect()
        await("the key the last time") { keys().size == 1 + DashSession.MAX_KEY_AGAIN }
        letTheWaitPass()
        assertEquals(1 + DashSession.MAX_KEY_AGAIN, keys().size)
    }

    @Test
    fun `offers that come with the confirmation send nothing`() {
        fake.offersBeforeConfirm = 3
        connect()
        await("the session to be ready") { session.state.value == DashState.READY }
        letTheWaitPass()
        assertEquals(1, keys().size)
    }

    @Test
    fun `an offer after the dash confirmed sends nothing and the session stays up`() {
        connect()
        await("the session to be ready") { session.state.value == DashState.READY }
        fake.offerPubkeyAgain()
        letTheWaitPass()
        assertEquals(1, keys().size)
        assertEquals(DashState.READY, session.state.value)
        assertTrue(failures.toString(), failures.isEmpty())
    }

    @Test
    fun `a dash that only says nothing about the key is not sent it again before its own, longer wait`() {
        fake.ignoreSessionKeys = true
        connect()
        await("the key") { keys().isNotEmpty() }
        letTheWaitPass()
        assertEquals(1, keys().size)
    }
}
