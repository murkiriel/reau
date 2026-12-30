package com.reau.app.dash

import com.reau.app.dash.nav.DashManeuverGlyphs
import com.reau.app.dash.protocol.DashCommands
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

/**
 * The first card of a route waits up to 300 ms for the first step (ride of 28/11/2026, 18:54:40: Android Auto said "active" at .344 and the right turn at .384; the
 * dash was shown straight on for 0.33 s in between). A real [DashSession] streaming to [FakeDashPeer] over the loopback, with its own clock: the time of the wait
 * is the test's to move, and what is checked is the maneuver of every card and nav packet (05 02) that reaches the dash after the guidance's first state.
 */
class DashSessionFirstStepTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private var fakeDash: FakeDashPeer? = null
    private val now = AtomicLong(10_000L)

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

    /** [routeCardMs] is the pace of the 1 Hz loops: long, what is seen is what the session sends at once (the step, the end of the wait), never what a loop's turn sends. */
    private fun streaming(routeCardMs: Long = 1_000L): Pair<DashSession, FakeDashPeer> {
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val s = DashSession(
            scope, socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest) }, clockMs = { now.get() },
            // The reinforcement every lap (1 ms): the loops say what they have at each turn, and the 4 Hz flag below is the clock of the test.
            timing = DashSession.Timing(routeCardMs = routeCardMs, reaffirmMs = 1L),
        ).also { session = it }
        s.connect("DashFake")
        await("the session to be ready") { s.state.value == DashState.READY || s.state.value == DashState.ERROR }
        assertEquals(DashState.READY, s.state.value)
        s.startStreaming()
        fake.ackIdrFrame()
        await("the dash's ack") { s.firstFrameConfirmed }
        return s to fake
    }

    private fun glyphs(fake: FakeDashPeer) = fake.received.filter { it.type == 0x05 && it.sub == 0x02 }.map { it.value.single().toInt() and 0xFF }

    private fun guide(s: DashSession, maneuver: Int, at: Long) =
        s.updateNavInfo(maneuver, 90, DashCommands.NAV_UNIT_METERS, 60, DashCommands.NAV_UNIT_KM_TENTHS, nowMs = at)

    /** Time for the 1 Hz loops of the cards and the packets to have come round at least once: the 4 Hz flag five times. */
    private fun aSecondGoesBy(fake: FakeDashPeer) {
        fake.ackIdrFrame() // the dash goes on speaking, or the silence watchdog ends the session some seconds after its only word
        val flags = fake.countOf(0x05, 0x56)
        await("a second of the loops", 10_000) { fake.countOf(0x05, 0x56) >= flags + 5 }
    }

    /** A moment of the 4 Hz flag (three of them), for what the loops sent at the start of the streaming to be on the wire. */
    private fun settled(fake: FakeDashPeer) {
        fake.ackIdrFrame() // the dash goes on speaking, or the silence watchdog ends the session some seconds after its only word
        val flags = fake.countOf(0x05, 0x56)
        await("the flag three times") { fake.countOf(0x05, 0x56) >= flags + 3 }
    }

    /**
     * A route begins with no step, and from here the cards wait: how many there are by then. Counted after a moment, since the loops' last card before it leaves with
     * the very flag that [aSecondGoesBy] stops at (four flags to a card), and could still be on its way.
     */
    private fun heldBack(s: DashSession, fake: FakeDashPeer): Int {
        guide(s, DashCommands.NAV_MANEUVER_NONE, now.get())
        settled(fake)
        return glyphs(fake).size
    }

    @Test
    fun `the real start of 28-11, active at 40 344 and the right turn at 40 384, goes with ONE card and ONE packet, both with the right turn, at once`() {
        val (s, fake) = streaming(routeCardMs = LONG_LOOP_MS)
        await("the loops' first card, the dash's idle one") { glyphs(fake).isNotEmpty() }
        settled(fake) // the loops' first pass is over (a long loop: the next is a minute away)
        val before = glyphs(fake).size
        guide(s, DashCommands.NAV_MANEUVER_NONE, now.get())        // ACTIVE, no step yet
        now.addAndGet(40)
        guide(s, DashManeuverGlyphs.TURN_RIGHT, now.get())          // the step, 40 ms later
        await("the card and the packet with the right turn") { glyphs(fake).size >= before + 2 }
        assertEquals("the first card and packet are the right turn, no straight arrow first", listOf(0x15, 0x15), glyphs(fake).drop(before).take(2))
        assertEquals("only those two", before + 2, glyphs(fake).size)
        assertTrue(glyphs(fake).drop(before).none { it == DashManeuverGlyphs.STRAIGHT })
    }

    @Test
    fun `Waze, a route with no turn ahead and no step, gets the straight arrow at once when the 300 ms are over, never nothing`() {
        val (s, fake) = streaming(routeCardMs = LONG_LOOP_MS)
        await("the loops' first card, the dash's idle one") { glyphs(fake).isNotEmpty() }
        settled(fake)
        val before = glyphs(fake).size
        guide(s, DashCommands.NAV_MANEUVER_NONE, now.get())
        now.addAndGet(FirstStepWait.WAIT_MS)
        await("the straight arrow, from the end of the wait and not from a loop") { glyphs(fake).size >= before + 2 }
        assertEquals(listOf(DashManeuverGlyphs.STRAIGHT, DashManeuverGlyphs.STRAIGHT), glyphs(fake).drop(before))
    }

    @Test
    fun `while the 300 ms run the loops send nothing, and when they are over the loops go on with the straight arrow`() {
        val (s, fake) = streaming()
        aSecondGoesBy(fake)
        val before = heldBack(s, fake)
        aSecondGoesBy(fake)
        assertEquals("a second of loops with the clock still", before, glyphs(fake).size)
        now.addAndGet(FirstStepWait.WAIT_MS)
        await("the straight arrow") { glyphs(fake).size > before }
        assertTrue(glyphs(fake).drop(before).all { it == DashManeuverGlyphs.STRAIGHT })
    }

    @Test
    fun `a step in time, with the loops running, is the first card too`() {
        val (s, fake) = streaming()
        aSecondGoesBy(fake)
        val before = heldBack(s, fake)
        aSecondGoesBy(fake)
        now.addAndGet(40)
        guide(s, DashManeuverGlyphs.TURN_RIGHT, now.get())
        await("the right turn") { glyphs(fake).size >= before + 2 }
        assertTrue(glyphs(fake).drop(before).none { it == DashManeuverGlyphs.STRAIGHT })
    }

    @Test
    fun `a new route after another waits again`() {
        val (s, fake) = streaming()
        guide(s, DashManeuverGlyphs.TURN_RIGHT, now.get())
        await("the first route's card") { glyphs(fake).contains(0x15) }
        s.clearNavInfo(now.get())
        aSecondGoesBy(fake)
        now.addAndGet(5_000)
        val before = heldBack(s, fake)                             // the second route's ACTIVE
        aSecondGoesBy(fake)
        assertEquals("the second route's first card waits too", before, glyphs(fake).size)
        now.addAndGet(40)
        guide(s, DashManeuverGlyphs.TURN_LEFT, now.get())
        await("the left turn") { glyphs(fake).size >= before + 2 }
        assertEquals(listOf(0x14, 0x14), glyphs(fake).drop(before).take(2))
    }

    @Test
    fun `in the middle of a route a state with no step changes nothing, the ring keeps the last maneuver and the cards go on`() {
        val (s, fake) = streaming()
        guide(s, DashManeuverGlyphs.TURN_RIGHT, now.get())
        await("the card with the right turn") { glyphs(fake).contains(0x15) }
        val before = glyphs(fake).size
        now.addAndGet(60_000)
        guide(s, DashCommands.NAV_MANEUVER_NONE, now.get())         // the step goes away
        await("the cards go on, no wait", 5_000) { glyphs(fake).size >= before + 2 }
        assertTrue("the last maneuver, never the straight arrow", glyphs(fake).drop(before).all { it == 0x15 })
    }

    private companion object {
        const val LONG_LOOP_MS = 60_000L
    }
}
