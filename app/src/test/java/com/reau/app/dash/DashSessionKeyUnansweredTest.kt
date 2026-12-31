package com.reau.app.dash

import com.reau.app.data.RideDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A dash that takes the session key and then says nothing about it (ride log of 22/12/2026: about 30 s without a picture) is sent the same packet again after
 * [DashSession.KEY_SILENT_WAIT_MS], at most [DashSession.MAX_KEY_AGAIN] times, shared with the resend of a public key offered again. A confirmation that comes in the
 * usual time changes nothing. A real [DashSession] against [FakeDashPeer] over the loopback.
 */
class DashSessionKeyUnansweredTest {
    @get:Rule val phonePorts = PhonePortsRule()
    @get:Rule val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L })
    private val session = DashSession(scope, socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest) })
    private val failures = CopyOnWriteArrayList<String>()
    private val log by lazy { folder.newFile("ride.log") }

    @Before
    fun setUp() {
        RideDiagnostics.testOnlyReset()
        RideDiagnostics.testOnlySetFile(log)
    }

    @After
    fun tearDown() {
        session.disconnect()
        scope.cancel()
        fake.close()
        RideDiagnostics.testOnlyReset()
    }

    private fun await(what: String, until: () -> Boolean) {
        val end = System.nanoTime() + 12_000 * 1_000_000L
        while (!until()) {
            assertTrue("timed out waiting for $what (state ${session.state.value}, $failures)", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    private fun keys() = fake.received.filter { it.type == 0x08 && it.sub == 0x00 }.map { it.value }

    private fun resendLines(): List<String> {
        RideDiagnostics.logAndWait("end", "marker", timeoutMs = 10_000)
        return log.readLines().filter { "session key sent again" in it }
    }

    private fun connect() {
        session.onError = { failures += it }
        session.connect("RE_AB12_345678")
    }

    private fun gapsMs() = fake.arrivalsMs(0x08, 0x00).zipWithNext { a, b -> b - a }

    @Test
    fun `with the insisting off, a silent dash is sent the key once, as before`() {
        session.keyInsist = { false }
        fake.ignoreSessionKeys = true
        connect()
        await("the key") { keys().isNotEmpty() }
        Thread.sleep(WAIT_MS * 2 + 700)
        assertEquals(1, keys().size)
        assertEquals(emptyList<String>(), resendLines())
        assertEquals(DashState.AUTHENTICATING, session.state.value)
    }

    @Test
    fun `with the insisting off, a public key offered again still sends it again`() {
        session.keyInsist = { false }
        fake.loseSessionKeys = 1
        connect()
        await("the session to be ready") { session.state.value == DashState.READY }
        assertEquals(2, keys().size)
        assertTrue("on the offer's wait, not the silence's: ${gapsMs()}", gapsMs().single() < WAIT_MS - 500)
    }

    @Test
    fun `while the key waits, the heartbeats go on and every packet takes the next sequence number`() {
        fake.swallowSessionKeys = 1
        connect()
        await("the session to be ready") { session.state.value == DashState.READY }
        val (first, again) = fake.arrivalsMs(0x08, 0x00)
        val beats = fake.arrivalsMs(0x06, 0x06).count { it in (first + 1) until again }
        assertTrue("status and clock during the wait: $beats", beats >= 1)
        val seqs = fake.sequenceNumbers.toList()
        assertEquals(seqs.toString(), emptyList<Pair<Int, Int>>(), seqs.zipWithNext().filter { (a, b) -> b != (a + 1) % 256 })
    }

    @Test
    fun `a key the dash rejected is not sent again when the dash then says nothing`() {
        fake.rejectFirstKey = true
        fake.silentAfterRejection = true
        connect()
        await("the key") { keys().isNotEmpty() }
        Thread.sleep(WAIT_MS + 1_000)
        assertEquals(1, keys().size)
        assertEquals(emptyList<String>(), resendLines())
    }

    @Test
    fun `a slow dash that refuses after the copy went is not sent the refused key again`() {
        fake.ignoreSessionKeys = true
        connect()
        await("the copy") { keys().size == 2 }
        val refused = keys()[0]
        fake.rejectNow()
        await("a new key") { keys().size == 3 }
        Thread.sleep(WAIT_MS + 700)
        assertEquals("the refused one went twice and no more", 2, keys().count { it.contentEquals(refused) })
    }

    @Test
    fun `a second confirmation, with the video on, starts nothing again`() {
        fake.swallowSessionKeys = 1
        connect()
        await("the session to be ready") { session.state.value == DashState.READY }
        session.startStreaming()
        await("the stream") { session.state.value == DashState.STREAMING }
        Thread.sleep(500)
        val greetings = fake.countOf(0x08, 0x04)
        // The navigation's entry opens with this one, sent once per entry and by nothing else (the projection flag is said again every 2 s, so it does not tell).
        val entries = fake.countOf(0x05, 0x2E)
        assertEquals(1, entries)
        fake.confirm()
        Thread.sleep(1_000)
        assertEquals(DashState.STREAMING, session.state.value)
        assertEquals("no new greeting", greetings, fake.countOf(0x08, 0x04))
        assertEquals("no new entry in the navigation", entries, fake.countOf(0x05, 0x2E))
        assertEquals(2, keys().size)
        assertTrue(failures.toString(), failures.isEmpty())
    }

    @Test
    fun `a swallowed key goes again, the same one, after the wait, and the session comes up`() {
        fake.swallowSessionKeys = 1
        connect()
        await("the session to be ready") { session.state.value == DashState.READY }
        assertEquals(2, keys().size)
        assertArrayEquals("the same packet", keys()[0], keys()[1])
        assertTrue("not before the wait: ${gapsMs()}", gapsMs().single() >= WAIT_MS - 100)
        assertTrue("not long after it: ${gapsMs()}", gapsMs().single() < WAIT_MS + 1_500)
        assertEquals(resendLines().toString(), 1, resendLines().size)
        assertTrue(resendLines().single(), "no answer 3000ms after the session key: session key sent again (1/2)" in resendLines().single())
        assertTrue(failures.toString(), failures.isEmpty())
    }

    @Test
    fun `a dash that stays silent is sent the key only so many times`() {
        fake.ignoreSessionKeys = true
        connect()
        await("the key the last time") { keys().size == 1 + DashSession.MAX_KEY_AGAIN }
        Thread.sleep(WAIT_MS + 700)
        assertEquals(1 + DashSession.MAX_KEY_AGAIN, keys().size)
        assertTrue("each one after the wait: ${gapsMs()}", gapsMs().all { it >= WAIT_MS - 100 })
        keys().forEach { assertArrayEquals(keys()[0], it) }
    }

    @Test
    fun `a confirmation in the usual time sends nothing more`() {
        fake.confirmAfterMs = WAIT_MS - 700
        connect()
        await("the session to be ready") { session.state.value == DashState.READY }
        Thread.sleep(WAIT_MS)
        assertEquals(1, keys().size)
        assertEquals(emptyList<String>(), resendLines())
    }

    @Test
    fun `a confirmation that comes late, after the key went again, still counts`() {
        fake.confirmAfterMs = WAIT_MS + 1_000
        connect()
        await("the session to be ready") { session.state.value == DashState.READY }
        assertEquals(2, keys().size)
        // The second copy is confirmed too, later: nothing happens to the session that is up.
        Thread.sleep(WAIT_MS + 700)
        assertEquals(2, keys().size)
        assertEquals(DashState.READY, session.state.value)
        assertTrue(failures.toString(), failures.isEmpty())
    }

    @Test
    fun `an offer right after the key went again for silence does not send it twice`() {
        fake.ignoreSessionKeys = true
        connect()
        await("the key again") { keys().size == 2 }
        fake.offerPubkeyAgain()
        await("the key for the offer") { keys().size == 3 }
        assertTrue("an offer waits from the last send: ${gapsMs()}", gapsMs()[1] >= DashSession.KEY_ANSWER_WAIT_MS - 100)
        assertTrue("and does not wait for the silence: ${gapsMs()}", gapsMs()[1] < WAIT_MS - 500)
        fake.offerPubkeyAgain()
        Thread.sleep(WAIT_MS + 700)
        assertEquals("one count for both reasons", 1 + DashSession.MAX_KEY_AGAIN, keys().size)
    }

    private companion object {
        const val WAIT_MS = 3_000L
    }
}
