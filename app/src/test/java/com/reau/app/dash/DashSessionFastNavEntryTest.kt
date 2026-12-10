package com.reau.app.dash

import com.reau.app.dash.protocol.Tlv
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Entrada rápida no modo mapa" on the wire (09/12/2026): a real [DashSession] against [FakeDashPeer] over the loopback, the switch set before the connection. The four route cards of the
 * entry come 100 ms apart with it on (about 300 ms from the first to the fourth) and 100, 500 and 500 ms apart with it off (about 1.1 s), and the order of everything the dash receives is
 * the same either way: only the pauses change.
 */
class DashSessionFastNavEntryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private var fakeDash: FakeDashPeer? = null

    @After
    fun tearDown() {
        session?.disconnect()
        scope.cancel()
        fakeDash?.close()
    }

    private fun nowMs() = System.nanoTime() / 1_000_000L

    private fun cards(t: List<Tlv>) = t.count { it.type == 0x05 && it.sub == 0x02 }

    /** The dash's view of one connection: the TLVs after the handshake, and when each of the first four route cards came (polled every 2 ms). */
    private fun connection(fast: Boolean): Pair<List<Tlv>, List<Long>> {
        val fake = FakeDashPeer(clock = ::nowMs).also { fakeDash = it }
        val s = DashSession(scope, socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest) }).also { session = it }
        s.fastNavEntry = { fast }
        s.connect("DashFake")
        val arrivals = mutableListOf<Long>()
        val end = nowMs() + 15_000
        while (cards(fake.receivedSinceHandshake()) < CARDS) {
            assertTrue("timed out waiting for the entry's cards (state ${s.state.value})", nowMs() < end)
            while (arrivals.size < cards(fake.receivedSinceHandshake()).coerceAtMost(4)) arrivals += nowMs()
            Thread.sleep(2)
        }
        while (arrivals.size < 4) arrivals += nowMs()
        val ready = nowMs() + 8_000
        while (s.state.value != DashState.READY && s.state.value != DashState.ERROR && nowMs() < ready) Thread.sleep(10)
        assertEquals(DashState.READY, s.state.value)
        return fake.receivedSinceHandshake() to arrivals
    }

    /** What the dash hears, in order, whatever the pauses: each TLV's type and sub, as the handshake and the entry send them. */
    private fun order(t: List<Tlv>) = t.map { it.type to it.sub }

    @Test
    fun `with it on the four route cards come about 100 ms apart, and with it off 100, 500 and 500 ms apart`() {
        val (_, fast) = connection(fast = true)
        val fastSpan = fast[3] - fast[0]
        assertTrue("fast: first to fourth card in $fastSpan ms", fastSpan in 150..700)
        session?.disconnect(); fakeDash?.close()
        val (_, normal) = connection(fast = false)
        val normalSpan = normal[3] - normal[0]
        assertTrue("normal: first to fourth card in $normalSpan ms", normalSpan >= 1_000)
        assertTrue("the short entry saves at least 600 ms: $normalSpan against $fastSpan", normalSpan - fastSpan >= 600)
    }

    @Test
    fun `the order and the number of the packets are the same with it on and off`() {
        val (on, _) = connection(fast = true)
        session?.disconnect(); fakeDash?.close()
        val (off, _) = connection(fast = false)
        assertEquals(order(off), order(on))
        assertEquals(CARDS, cards(on))
    }

    private companion object {
        const val CARDS = 5
    }
}
