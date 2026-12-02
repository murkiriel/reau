package com.reau.app.dash

import com.reau.app.dash.protocol.DashCommands
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 0.3.100's "send only what changed" ([SendOnChange]) against what the 0.4.0 sends and the 0.3.100 did not know (0.4.1, 28/11/2026), on a real session streaming to
 * [FakeDashPeer] as DashSessionSendOnChangeTest does: the time left and the arrival time smoothed by the [com.reau.app.dash.nav.ArrivalSmoother] go only when what the dash
 * shows changes, and the music card with a name in another alphabet goes once, as the 0.4.0 writes it for the dash. What the 0.4.0 shows on the video (the battery pill), on the phone
 * (the low battery's notice, the hint of the destination) or does in the service (the resume) never goes through the filter: [SendOnChangeJoinIsWiredTest].
 */
class DashSessionSendOnChangeJoinTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private val fakes = mutableListOf<FakeDashPeer>()
    private var current: FakeDashPeer? = null

    @After
    fun tearDown() {
        session?.disconnect()
        scope.cancel()
        fakes.forEach { it.close() }
    }

    private fun await(what: String, timeoutMs: Long = 8_000, until: () -> Boolean) {
        val end = System.nanoTime() + timeoutMs * 1_000_000L
        while (!until()) {
            assertTrue("timed out waiting for $what (state ${session?.state?.value})", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    private fun streaming(on: Boolean): Pair<DashSession, FakeDashPeer> {
        val s = DashSession(
            scope, sendOnChange = { on }, statsEveryMs = 3_600_000L,
            calendarNow = { java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 1, 10, 20, 30) }, // a real minute's turn would send the time again in the middle of a count
            timing = DashSession.Timing(reaffirmMs = 0L), // what changes, only: the reinforcement of every 2 s would add cards that these tests count
            socketFactory = { current!!.let { f -> DashSocket(null, ctrlDest = f.ctrlDest, rtpDest = f.rtpDest) } },
        ).also { session = it }
        s.idleCard = DashIdleCard.HIDDEN
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakes += it; current = it }
        s.connect("DashFake")
        await("the session to be ready") { s.state.value == DashState.READY || s.state.value == DashState.ERROR }
        assertEquals(DashState.READY, s.state.value)
        s.startStreaming()
        fake.ackIdrFrame()
        await("the dash's ack") { s.firstFrameConfirmed }
        scope.launch {
            while (isActive && current === fake) {
                fake.ackPFrame()
                delay(300)
            }
        }
        return s to fake
    }

    /** The route card (05 08), which carries the arrival time and the time left. */
    private fun routeCards(f: FakeDashPeer) = f.countOf(0x05, 0x08)

    private fun guide(s: DashSession, eta: String, remainingS: Long) =
        s.updateNavInfo(0x14, 80, DashCommands.NAV_UNIT_METERS, 32, DashCommands.NAV_UNIT_KM_TENTHS, etaHHMM = eta, remainingSeconds = remainingS)

    @Test
    fun `on, the arrival time and the time left flickering by a minute send nothing new, a real change of the arrival sends one route card`() {
        val (s, fake) = streaming(on = true)
        guide(s, "06:59", 7 * 60L)
        await("the route card") { routeCards(fake) >= 1 }
        Thread.sleep(1_200)
        val before = routeCards(fake)
        // The ride of 25/11/2026: 06:59, 07:00 for a second, 06:59 again; 7 min, 8 min, 7 min. The smoother holds them, so the packet says the same.
        repeat(4) { i ->
            guide(s, if (i % 2 == 0) "07:00" else "06:59", if (i % 2 == 0) 8 * 60L else 7 * 60L)
            Thread.sleep(400)
        }
        Thread.sleep(1_200)
        assertEquals("the flicker held by the smoother is not a change for the dash", before, routeCards(fake))
        guide(s, "07:03", 11 * 60L) // a recalculation: three minutes more, shown at once
        await("the real change") { routeCards(fake) > before }
        Thread.sleep(1_300)
        assertEquals("once", before + 1, routeCards(fake))
    }

    @Test
    fun `off, the same flicker goes on the old timer, a route card every second, as in 0_4_0`() {
        val (s, fake) = streaming(on = false)
        guide(s, "06:59", 7 * 60L)
        await("the route card") { routeCards(fake) >= 1 }
        val before = routeCards(fake)
        repeat(6) { i ->
            guide(s, if (i % 2 == 0) "07:00" else "06:59", 7 * 60L)
            Thread.sleep(400)
        }
        assertTrue("every second: ${routeCards(fake) - before} in 2.4 s", routeCards(fake) - before >= 2)
    }

    @Test
    fun `on, a song with a name in another alphabet goes once as the 0_4_0 writes it for the dash, and the same song again says nothing`() {
        val (s, fake) = streaming(on = true)
        s.updateNowPlaying("चाँदनी चौक", "दिल्ली", "कोई", playing = true)
        await("the card") { fake.countOf(0x05, 0x0D) >= 1 }
        val text = fake.received.first { it.type == 0x05 && it.sub == 0x0D }.value
        val built = DashCommands.nowPlaying("चाँदनी चौक", "दिल्ली", "कोई")
        assertTrue("the packet is the 0.4.0's, built for the dash", (0..built.size - text.size).any { at -> text.indices.all { built[at + it] == text[it] } })
        Thread.sleep(1_300)
        s.updateNowPlaying("चाँदनी चौक", "दिल्ली", "कोई", playing = true)
        Thread.sleep(1_300)
        assertEquals("the same song, written the same, is not a change", 1, fake.countOf(0x05, 0x0D))
        s.updateNowPlaying("नई दिल्ली", "दिल्ली", "कोई", playing = true)
        await("another song") { fake.countOf(0x05, 0x0D) >= 2 }
        Thread.sleep(1_300)
        assertEquals(2, fake.countOf(0x05, 0x0D))
        assertFalse(fake.countOf(0x05, 0x0D) > 2)
    }
}
