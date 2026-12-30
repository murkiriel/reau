package com.reau.app.dash

import com.reau.app.dash.nav.DashManeuverGlyphs
import com.reau.app.dash.protocol.DashCommands
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/**
 * When the card of a new maneuver that waits for its distance leaves for the dash ([DashSession.updateNavInfo]'s keepMs): a real [DashSession] streaming to [FakeDashPeer] over the loopback. What the
 * card says while it waits, and for how long, is DashManeuverDistanceTest's.
 *
 * The session's clock is the machine's, the one its delays go by, so a wait and the job that ends it agree however long the machine stops in between; and what must not go before a moment is told by
 * when it came, never by how fast this thread looks.
 */
class DashSessionKeptCardTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private var fakeDash: FakeDashPeer? = null

    /** How far the session's clock is ahead of the machine's: only a test that takes a whole wait as gone moves it. */
    private val ahead = AtomicLong(0L)

    private fun now() = System.nanoTime() / 1_000_000L + ahead.get()

    @After
    fun tearDown() {
        session?.disconnect()
        scope.cancel()
        fakeDash?.close()
    }

    private fun await(what: String, timeoutMs: Long = 20_000, until: () -> Boolean) {
        val end = System.nanoTime() + timeoutMs * 1_000_000L
        while (!until()) {
            assertTrue("timed out waiting for $what (state ${session?.state?.value})", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    /** [routeCardMs] is the pace of the loops of the card and the packet: long, what is seen is what the session sends out of them. */
    private fun streaming(routeCardMs: Long = LONG_LOOP_MS): Pair<DashSession, FakeDashPeer> {
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val s = DashSession(
            scope, socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest) }, clockMs = ::now,
            // The reinforcement every lap (1 ms): the loops say what they have at each turn, and the 4 Hz flag is the clock of the test. The fake dash says nothing once the stream goes: however long
            // that lasts on a slow machine, it is no lost link.
            timing = DashSession.Timing(routeCardMs = routeCardMs, reaffirmMs = 1L, rxWatchdogMs = LONG_LOOP_MS),
        ).also { session = it }
        guide(s, LEFT, 0)
        s.connect("DashFake")
        await("the session to be ready") { s.state.value == DashState.READY || s.state.value == DashState.ERROR }
        assertEquals(DashState.READY, s.state.value)
        val started = now()
        s.startStreaming()
        fake.ackIdrFrame()
        await("the dash's ack") { s.firstFrameConfirmed }
        guide(s, LEFT, 0)
        // The first lap of the two loops is over, the card's and the packet's (with long ones, the next is a minute away).
        await("the turn left") { fake.countOf(0x05, 0x04) > 0 && fake.arrivalsMs(0x05, 0x08).last() >= started }
        flags(fake, 3)
        return s to fake
    }

    private fun glyphs(fake: FakeDashPeer) = fake.received.filter { it.type == 0x05 && it.sub == 0x02 }.map { it.value.single().toInt() and 0xFF }

    /** The metres of every nav packet (the route card has none), in order. */
    private fun metres(fake: FakeDashPeer) = fake.received.filter { it.type == 0x05 && it.sub == 0x04 }.map { (it.value[0].toInt() and 0xFF shl 8) or (it.value[1].toInt() and 0xFF) }

    /** The street of every nav packet that says one, in order. */
    private fun streets(fake: FakeDashPeer) = fake.received.filter { it.type == 0x05 && it.sub == 0x01 }.map { String(it.value, Charsets.ISO_8859_1).trimEnd('\u0000') }

    private fun guide(s: DashSession, maneuver: Int, meters: Int, keepMs: Long = 0L, road: String = "") =
        s.updateNavInfo(maneuver, meters, DashCommands.NAV_UNIT_METERS, 60, DashCommands.NAV_UNIT_KM_TENTHS, road = road, nowMs = now(), keepMs = keepMs)

    /** The time of [n] of the 4 Hz flags, for what was sent to be on the wire. */
    private fun flags(fake: FakeDashPeer, n: Int) {
        val before = fake.countOf(0x05, 0x56)
        await("$n flags") { fake.countOf(0x05, 0x56) >= before + n }
    }

    /** The wait that ends at [end] is over, and what a job still set for then would send has come. */
    private fun past(end: Long) = await("the end of the wait") { now() > end + 300 }

    @Test
    fun `the card that waited goes at once when its distance comes, one card and one packet`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        guide(s, RIGHT, 0, keepMs = 60_000)
        flags(fake, 3)
        assertEquals("nothing goes for a maneuver that waits", before, glyphs(fake).size)
        guide(s, RIGHT, 150)
        await("the turn right") { glyphs(fake).size >= before + 2 }
        flags(fake, 3)
        assertEquals("the card and the packet, once", listOf(RIGHT, RIGHT), glyphs(fake).drop(before))
        assertEquals(150, metres(fake).last())
    }

    @Test
    fun `when the time is up with no other guidance it goes at once, and once`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        val end = now() + 600
        guide(s, RIGHT, 0, keepMs = 600)
        await("the turn right, from the end of the wait and not from a loop") { glyphs(fake).size >= before + 2 }
        flags(fake, 4)
        assertEquals(listOf(RIGHT, RIGHT), glyphs(fake).drop(before))
        assertTrue("not before", fake.arrivalsMs(0x05, 0x02)[before] >= end)
        assertEquals(0, metres(fake).last())
    }

    @Test
    fun `a distance said again sends the card that waited at once, one card and one packet`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        guide(s, RIGHT, 0, keepMs = 60_000)
        s.onDistanceSettled()
        await("the turn right, long before its time") { glyphs(fake).size >= before + 2 }
        val end = now() + 600
        guide(s, LEFT, 0, keepMs = 600)
        s.onDistanceSettled()
        await("the turn left") { glyphs(fake).size >= before + 4 }
        // The time that one had goes by too, with nothing left to send; and with nothing waiting nothing goes.
        past(end)
        s.onDistanceSettled()
        flags(fake, 4)
        assertEquals(listOf(RIGHT, RIGHT, LEFT, LEFT), glyphs(fake).drop(before))
    }

    @Test
    fun `a distance said again after the time ran out sends nothing more`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        guide(s, RIGHT, 0, keepMs = 200)
        await("the turn right, from the end of the wait") { glyphs(fake).size >= before + 2 }
        s.onDistanceSettled()
        flags(fake, 4)
        assertEquals(listOf(RIGHT, RIGHT), glyphs(fake).drop(before))
    }

    @Test
    fun `after the time ran out the distance goes with the loops, like any other`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        guide(s, RIGHT, 0, keepMs = 200)
        await("the turn right, from the end of the wait") { glyphs(fake).size >= before + 2 }
        guide(s, RIGHT, 150)
        flags(fake, 4)
        assertEquals("the card that waited is gone, with nothing left to give way", listOf(RIGHT, RIGHT), glyphs(fake).drop(before))
    }

    @Test
    fun `other guidances during the wait do not make it go twice, nor later`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        guide(s, RIGHT, 0, keepMs = 60_000)
        val end = now() + 1_000
        repeat(3) { guide(s, RIGHT, 0, keepMs = end - now()) }
        await("the turn right, at the time the last ones gave") { glyphs(fake).size >= before + 2 }
        flags(fake, 4)
        assertEquals(listOf(RIGHT, RIGHT), glyphs(fake).drop(before))
        assertTrue("not before", fake.arrivalsMs(0x05, 0x02)[before] >= end)
    }

    @Test
    fun `a recalculation sends its card at once if a turn waited, one after another sends nothing more, and the new route goes at once`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        guide(s, RIGHT, 0, keepMs = 60_000)
        guide(s, COMPASS, 0)
        await("the compass") { glyphs(fake).size >= before + 2 }
        repeat(3) {
            guide(s, RIGHT, 0, keepMs = 60_000)
            guide(s, COMPASS, 0)
        }
        flags(fake, 4)
        assertEquals("the compass is the loops' to repeat", listOf(COMPASS, COMPASS), glyphs(fake).drop(before))
        guide(s, RIGHT, 0, keepMs = 60_000)
        guide(s, LEFT, 900)
        await("the new route") { glyphs(fake).size >= before + 4 }
        flags(fake, 3)
        assertEquals(listOf(COMPASS, COMPASS, LEFT, LEFT), glyphs(fake).drop(before))
        assertEquals(900, metres(fake).last())
    }

    @Test
    fun `the network that goes in the middle of recalculations changes their icon at once, and once`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        fun lap(icon: Int) {
            guide(s, RIGHT, 0, keepMs = 60_000)
            guide(s, icon, 0)
        }
        lap(COMPASS)
        await("the compass") { glyphs(fake).size >= before + 2 }
        lap(COMPASS)
        lap(NO_SIGNAL)
        await("the lost signal") { glyphs(fake).size >= before + 4 }
        repeat(3) { lap(NO_SIGNAL) }
        flags(fake, 4)
        assertEquals(listOf(COMPASS, COMPASS, NO_SIGNAL, NO_SIGNAL), glyphs(fake).drop(before))
    }

    @Test
    fun `a street that is another one between two recalculations goes at once with the icon, and once`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        guide(s, COMPASS, 0, road = "A")
        guide(s, RIGHT, 0, keepMs = 60_000, road = "B")
        guide(s, COMPASS, 0, road = "B")
        await("the compass with the street of the new route") { glyphs(fake).size >= before + 2 }
        guide(s, RIGHT, 0, keepMs = 60_000, road = "B")
        guide(s, COMPASS, 0, road = "B")
        flags(fake, 4)
        assertEquals(listOf(COMPASS, COMPASS), glyphs(fake).drop(before))
        assertEquals("B", streets(fake).last())
    }

    /** At 300 m nothing but the distance is another; at 900 m the maneuver after the next goes too ([com.reau.app.dash.nav.NextManeuverGate]). */
    @Test
    fun `a turn with the arrow of the one before goes at once too when its distance comes`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        guide(s, LEFT, 0, keepMs = 60_000)
        guide(s, LEFT, 300)
        await("the second turn left") { glyphs(fake).size >= before + 2 }
        guide(s, LEFT, 300, keepMs = 60_000)
        guide(s, LEFT, 900)
        await("the third one") { glyphs(fake).size >= before + 4 }
        flags(fake, 3)
        assertEquals(listOf(LEFT, LEFT, LEFT, LEFT), glyphs(fake).drop(before))
        assertEquals(listOf(300, 900), metres(fake).takeLast(2))
    }

    @Test
    fun `while it waits the loops go on with the card before`() {
        val (s, fake) = streaming(routeCardMs = 200)
        val before = glyphs(fake).size
        guide(s, RIGHT, 0, keepMs = 60_000)
        await("ten more cards and packets") { glyphs(fake).size >= before + 10 }
        assertTrue("${glyphs(fake)}", glyphs(fake).drop(before).all { it == LEFT })
        ahead.addAndGet(60_000)
        await("the turn right once the time is up") { glyphs(fake).last() == RIGHT }
    }

    @Test
    fun `with no wait nothing leaves out of the loops' own time`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        guide(s, RIGHT, 90)
        guide(s, RIGHT, 80)
        guide(s, LEFT, 300)
        flags(fake, 4)
        assertEquals(before, glyphs(fake).size)
        // Nor the first maneuver of a route, with no card before it.
        s.clearNavInfo(now())
        guide(s, RIGHT, 90)
        flags(fake, 4)
        assertEquals(before, glyphs(fake).size)
    }

    @Test
    fun `the end of the route drops the card that waited`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        val end = now() + 1_000
        guide(s, RIGHT, 0, keepMs = 1_000)
        s.clearNavInfo(now())
        assumeTrue("the machine stopped for the whole wait", now() < end)
        past(end)
        assertEquals("not even the card with no route leaves before its second", before, glyphs(fake).size)
    }

    @Test
    fun `the rider's exit on the dash holds back the card that waited`() {
        val (s, fake) = streaming()
        val before = glyphs(fake).size
        val end = now() + 1_000
        guide(s, RIGHT, 0, keepMs = 1_000)
        fake.pressButton(0x12)
        await("the projection stopped") { s.projectionPaused }
        assumeTrue("the machine stopped for the whole wait", now() < end)
        past(end)
        assertEquals("no card brings the dash back to the navigation", before, glyphs(fake).size)
        guide(s, RIGHT, 150)
        past(now())
        assertEquals(before, glyphs(fake).size)
    }

    @Test
    fun `a card kept after another one ran out keeps only itself`() {
        fun card(maneuver: Int, meters: Int) =
            DashSession.NavFigures(maneuver, meters, DashCommands.NAV_UNIT_METERS, 60, DashCommands.NAV_UNIT_KM_TENTHS, null, "", 0L, DashCommands.NEXT_MANEUVER_NONE)
        val waited = card(RIGHT, 300).keeping(card(LEFT, 300), nowMs = 0L, keepMs = 100L)
        assertEquals(card(LEFT, 300), waited.at(99L))
        assertEquals(waited, waited.at(100L))
        val next = card(LEFT, 300).keeping(waited, nowMs = 200L, keepMs = 100L)
        assertEquals(card(RIGHT, 300).copy(keptUntilMs = waited.keptUntilMs), next.at(299L))
        assertEquals("with no wait the figures are themselves", card(LEFT, 90), card(LEFT, 90).keeping(waited, nowMs = 50L, keepMs = 0L))
    }

    /** A reader never sees the arrow of one maneuver with the distance or the street of the other, whatever the moment of the wait. */
    @Test
    fun `the figures are read whole while another thread makes them wait and lets them go`() {
        val s = DashSession(scope)
        val stop = AtomicBoolean(false)
        fun say(arrow: Int, meters: Int, road: String, keepMs: Long) =
            s.updateNavInfo(arrow, meters, DashCommands.NAV_UNIT_METERS, 60, DashCommands.NAV_UNIT_KM_TENTHS, road = road, keepMs = keepMs)
        val writer = Thread {
            while (!stop.get()) {
                say(LEFT, 300, "A", 0)
                say(RIGHT, 300, "B", 1)
                say(RIGHT, 900, "B", 0)
                say(LEFT, 900, "A", 1)
            }
        }
        writer.start()
        val torn = mutableListOf<DashSession.NavFigures>()
        var read = 0
        val from = now()
        // At least so many reads, for a machine that takes its time to start the other thread.
        while (now() < from + 300 || read < 1_000 && now() < from + 20_000) {
            val n = s.navNow ?: continue
            read++
            if ((n.maneuver == LEFT) != (n.road == "A") || n.kept?.kept != null) torn += n
        }
        stop.set(true)
        writer.join()
        assertTrue("$read read, figures of two maneuvers in one: ${torn.firstOrNull()}", read > 0 && torn.isEmpty())
    }

    private companion object {
        const val LONG_LOOP_MS = 60_000L
        const val LEFT = DashManeuverGlyphs.TURN_LEFT
        const val RIGHT = DashManeuverGlyphs.TURN_RIGHT
        const val COMPASS = DashManeuverGlyphs.RECALCULATING
        const val NO_SIGNAL = DashManeuverGlyphs.SIGNAL_LOST
    }
}
