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
 * "Entrada rápida no modo mapa" in a real [DashSession] against [FakeDashPeer] over the loopback, the switch set before the connection. The pauses the entry asks for, read through
 * [DashSession.navEntryDelay] (so with no clock), are 100/100/100/100 ms with it on and 100/500/500/500 with it off; the packets of the entry itself come in the same order either way
 * (the periodic traffic of the session is left out: where it falls depends on how long the entry took); and one test with the real clock sees that the usual pauses do wait.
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

    private fun waitReady(s: DashSession) {
        val end = nowMs() + 15_000
        while (s.state.value != DashState.READY && s.state.value != DashState.ERROR && nowMs() < end) Thread.sleep(10)
        assertEquals(DashState.READY, s.state.value)
    }

    /** One connection with the switch [fast]; the entry's pauses are recorded and not waited ([record]) or really waited, and the entry's packets come back with when each route card was seen. */
    private fun connection(fast: Boolean, record: MutableList<Long>? = null): Pair<List<Tlv>, List<Long>> {
        val fake = FakeDashPeer(clock = ::nowMs).also { fakeDash = it }
        val s = DashSession(scope, socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest) }).also { session = it }
        s.fastNavEntry = { fast }
        if (record != null) s.navEntryDelay = { record += it }
        s.connect("DashFake")
        val arrivals = mutableListOf<Long>()
        val end = nowMs() + 15_000
        while (cards(fake.receivedSinceHandshake()) < CARDS) {
            assertTrue("timed out waiting for the entry's cards (state ${s.state.value})", nowMs() < end)
            while (arrivals.size < cards(fake.receivedSinceHandshake()).coerceAtMost(4)) arrivals += nowMs()
            Thread.sleep(2)
        }
        while (arrivals.size < 4) arrivals += nowMs()
        waitReady(s)
        return fake.receivedSinceHandshake() to arrivals
    }

    /** The entry's own packets in the order the dash heard them: the flags, the cards' titles and the start; the periodic traffic (heartbeat, status) is not part of it. */
    private fun entryOrder(t: List<Tlv>): List<String> = t.mapNotNull {
        when {
            it.type == 0x05 && it.sub == 0x01 -> "title:" + String(it.value, Charsets.ISO_8859_1).trimEnd('\u0000')
            it.type == 0x06 && it.sub == 0x05 -> "nav:%02X".format(it.value.single().toInt() and 0xFF)
            it.type == 0x05 && it.sub == 0x56 -> "projection:%02X".format(it.value.single().toInt() and 0xFF)
            it.type == 0x06 && it.sub == 0x80 -> "start"
            it.type == 0x05 && it.sub == 0x02 -> "card"
            else -> null
        }
    }

    @Test
    fun `with it on the entry asks for four pauses of 100 ms, and with it off for 100, 500, 500 and 500`() {
        val on = mutableListOf<Long>()
        connection(fast = true, record = on)
        assertEquals(listOf(100L, 100L, 100L, 100L), on)
        session?.disconnect(); fakeDash?.close()
        val off = mutableListOf<Long>()
        connection(fast = false, record = off)
        assertEquals(listOf(100L, 500L, 500L, 500L), off)
    }

    @Test
    fun `the order of the entry's packets is the same with it on and off`() {
        val (on, _) = connection(fast = true, record = mutableListOf())
        session?.disconnect(); fakeDash?.close()
        val (off, _) = connection(fast = false, record = mutableListOf())
        // the entry: four cards (each a title and a flag), the projection flag, the start, the card that confirms; before them the handshake's own burst (05 56 AA, 06 05 AA)
        val expected = listOf("projection:AA", "nav:AA") + List(4) { listOf("title:REau", "card", "nav:AA") }.flatten() + listOf("projection:55", "start", "title:REau", "card", "nav:55")
        assertEquals(expected, entryOrder(off))
        assertEquals(expected, entryOrder(on))
        assertEquals(CARDS, cards(on))
    }

    @Test
    fun `smoke, with the real clock - the usual pauses do wait, about 1100 ms from the first card to the fourth`() {
        val (_, arrivals) = connection(fast = false)
        val span = arrivals[3] - arrivals[0]
        assertTrue("first to fourth card in $span ms", span >= 900)
    }

    private companion object {
        const val CARDS = 5
    }
}
