package com.reau.app.dash

import com.reau.app.dash.protocol.DashCommands
import com.reau.app.dash.protocol.Tlv
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The cards of the entry into the navigation ([DashSession.enterNavMode], at every new link) carry the glyph the live card would send at that instant (ride of
 * 28/11/2026: with a guidance in course, the template's arrival pin 0x3C was on the ring for ~1.8 s at each of three reconnections, until the live card came).
 * A real [DashSession] against [FakeDashPeer] over the loopback, up to READY (the 1 Hz loops start only with the streaming, so every 05 02 received is the entry's
 * own); what is checked is what goes on the wire: the glyph, the distances, and that the order, the number and the title of the entry did not change.
 */
class DashSessionEntryCardsTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private var fakeDash: FakeDashPeer? = null

    @After
    fun tearDown() {
        session?.disconnect()
        scope.cancel()
        fakeDash?.close()
    }

    private fun await(what: String, timeoutMs: Long = 8_000, until: () -> Boolean) {
        val end = System.nanoTime() + timeoutMs * 1_000_000L
        while (!until()) {
            assertTrue("timed out waiting for $what (state ${session?.state?.value})", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    /** What the dash received from a new link, once the entry is over: the TLVs after the handshake, the entry's five cards among them. */
    private fun entry(beforeConnect: (DashSession) -> Unit = {}): List<Tlv> {
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val s = DashSession(scope, socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest) }).also { session = it }
        beforeConnect(s)
        s.connect("DashFake")
        await("the session to be ready") { s.state.value == DashState.READY || s.state.value == DashState.ERROR }
        assertEquals(DashState.READY, s.state.value)
        await("the five cards of the entry") { fake.receivedSinceHandshake().count { it.type == 0x05 && it.sub == 0x02 } >= CARDS }
        return fake.receivedSinceHandshake()
    }

    private fun guide(s: DashSession, maneuver: Int = RIGHT, meters: Int = 90) =
        s.updateNavInfo(maneuver, meters, DashCommands.NAV_UNIT_METERS, 60, DashCommands.NAV_UNIT_KM_TENTHS, etaHHMM = "1845", road = "Rua das Flores", remainingSeconds = 900L)

    private fun List<Tlv>.byte(type: Int, sub: Int) = filter { it.type == type && it.sub == sub }.map { it.value.single().toInt() and 0xFF }

    /** The entry's order as the dash hears it: the title of each card, the flags and the start, in the order they came. */
    private fun order(t: List<Tlv>): List<String> = t.mapNotNull {
        when {
            it.type == 0x05 && it.sub == 0x01 -> "title:" + String(it.value, Charsets.ISO_8859_1).trimEnd('\u0000')
            it.type == 0x06 && it.sub == 0x05 -> "nav:%02X".format(it.value.single().toInt() and 0xFF)
            it.type == 0x05 && it.sub == 0x56 -> "projection:%02X".format(it.value.single().toInt() and 0xFF)
            it.type == 0x06 && it.sub == 0x80 -> "start"
            else -> null
        }
    }

    @Test
    fun `a new link with a guidance in course, no card of the entry has the arrival pin and all carry the maneuver`() {
        val t = entry { guide(it) }
        val glyphs = t.byte(0x05, 0x02)
        assertEquals("five cards, each with its glyph", List(CARDS) { RIGHT }, glyphs)
        assertTrue(DashCommands.NAV_MANEUVER_ARRIVAL_PIN !in glyphs)
    }

    @Test
    fun `the distances of the guidance go in the cards of the entry too, and the title stays the destination's`() {
        val t = entry { guide(it) }
        val units = t.byte(0x05, 0x06)
        assertEquals(List(CARDS) { DashCommands.NAV_UNIT_METERS }, units)
        assertEquals(List(CARDS) { DashCommands.NAV_UNIT_KM_TENTHS }, t.byte(0x05, 0x46))
        assertTrue(order(t).filter { it.startsWith("title:") }.all { it == "title:REau" })
    }

    @Test
    fun `a new link with the ring hidden and a guidance in course, the cards carry the hidden ring`() {
        val t = entry { it.maneuverCircleEnabled = false; guide(it) }
        assertEquals(List(CARDS) { DashCommands.NAV_MANEUVER_NONE }, t.byte(0x05, 0x02))
    }

    @Test
    fun `a new link with the ring hidden and no guidance, the cards carry the hidden ring`() {
        val t = entry { it.maneuverCircleEnabled = false }
        assertEquals(List(CARDS) { DashCommands.NAV_MANEUVER_NONE }, t.byte(0x05, 0x02))
    }

    @Test
    fun `the first link with no guidance is what it always was, the template's pin in the five cards`() {
        val t = entry()
        assertEquals(List(CARDS) { DashCommands.NAV_MANEUVER_ARRIVAL_PIN }, t.byte(0x05, 0x02))
        assertTrue("no total distance with no guidance", t.none { it.type == 0x05 && it.sub == 0x09 })
    }

    @Test
    fun `the order, the number and the flags of the entry are the same with a guidance and without`() {
        val without = order(entry())
        session?.disconnect(); fakeDash?.close()
        val with = order(entry { guide(it) })
        // the first two are the handshake's own burst (05 56 AA, 06 05 AA); then the entry: four cards, the flag, the start, the card that confirms
        val expected = listOf("projection:AA", "nav:AA") + List(4) { listOf("title:REau", "nav:AA") }.flatten() + listOf("projection:55", "start", "title:REau", "nav:55")
        assertEquals(expected, without)
        assertEquals(expected, with)
    }

    private companion object {
        const val CARDS = 5
        const val RIGHT = 0x15
    }
}
