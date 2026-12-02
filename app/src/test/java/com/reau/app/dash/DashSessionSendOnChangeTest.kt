package com.reau.app.dash

import com.reau.app.dash.protocol.DashCommands
import com.reau.app.util.MonotonicClock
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
 * The switch "send only what changed" ([DashSession]'s `sendOnChange`), on a real session streaming to [FakeDashPeer] over the loopback, as DashSessionCallCardTest does: with it on,
 * only the video is periodic (the projection flag, the status, the route card, the nav packet and the cards go when they change, and all of them again on a new link); with it
 * off, every one goes on its old timer, as before. What is checked is what goes on the wire, and the ride log's line.
 */
class DashSessionSendOnChangeTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private val fakes = mutableListOf<FakeDashPeer>()
    private var current: FakeDashPeer? = null
    private val logFile = java.nio.file.Files.createTempFile("send-on-change", ".log").toFile()

    private companion object {
        /** The reinforcement of every 2 s off: what the tests of the change count is what goes for a change, and only that. The ones of the reinforcement pass [DashSession.Timing] as it is. */
        val CHANGES_ONLY = DashSession.Timing(reaffirmMs = 0L)

        /** The session's wall clock, fixed (10:20:30, far from a turn of the minute): the real clock's turn of the minute changes what the time field shows and makes it go again, in the middle of a count. */
        val FIXED_CLOCK: () -> java.util.Calendar = { java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 1, 10, 20, 30) }
    }

    @After
    fun tearDown() {
        session?.disconnect()
        scope.cancel()
        fakes.forEach { it.close() }
        com.reau.app.data.RideDiagnostics.testOnlyReset()
        logFile.delete()
    }

    private fun await(what: String, timeoutMs: Long = 8_000, until: () -> Boolean) {
        val end = System.nanoTime() + timeoutMs * 1_000_000L
        while (!until()) {
            assertTrue("timed out waiting for $what (state ${session?.state?.value})", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    /** A session of the switch [on] streaming to a fake dash which talks as a real one; [again] connects the same session to a new fake after a disconnect. */
    private fun streaming(on: Boolean, timing: DashSession.Timing = CHANGES_ONLY, prepare: (DashSession) -> Unit = {}): Pair<DashSession, FakeDashPeer> {
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        val s = DashSession(
            scope, sendOnChange = { on }, timing = timing, calendarNow = FIXED_CLOCK, statsEveryMs = 3_600_000L, // the test reads the dash-stats window itself: the session's own line must not close it
            socketFactory = { current!!.let { f -> DashSocket(null, ctrlDest = f.ctrlDest, rtpDest = f.rtpDest) } },
        ).also { session = it }
        // The card with no route without the clock of its ETA, so the idle card is the same all along (a minute's turn would be a real change).
        s.idleCard = DashIdleCard.HIDDEN
        prepare(s)
        return s to connect(s)
    }

    private fun connect(s: DashSession): FakeDashPeer {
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
        return fake
    }

    private fun projectionFlags(f: FakeDashPeer) = f.received.count { it.type == 0x05 && it.sub == 0x56 && it.value.singleOrNull()?.toInt()?.and(0xFF) == 0x55 }
    private fun statuses(f: FakeDashPeer) = f.countOf(0x06, 0x04)
    /** What the dash shows of the phone's (the 05 group: flags, cards, navigation, music), without the four 05 values the status packet itself carries. */
    private fun shown(f: FakeDashPeer) = f.received.count { it.type == 0x05 && it.sub !in listOf(0x4C, 0x2D, 0x1B, 0x21) }
    private fun heartbeatsOf(line: String) = Regex("""heartbeats=(\d+)""").find(line)!!.groupValues[1].toInt()
    private fun routeCards(f: FakeDashPeer) = f.countOf(0x05, 0x08)
    private fun navPackets(f: FakeDashPeer) = f.countOf(0x05, 0x04)

    private fun guide(s: DashSession, meters: Int = 80) =
        s.updateNavInfo(0x14, meters, DashCommands.NAV_UNIT_METERS, 32, DashCommands.NAV_UNIT_KM_TENTHS)

    private fun logged(): List<String> {
        com.reau.app.data.RideDiagnostics.logAndWait("end", "marker", timeoutMs = 10_000)
        return logFile.readLines()
    }

    // ── on: the quiet of a projection with nothing new ──────────────────────

    @Test
    fun `on, with the reinforcement off a projection with nothing new sends nothing for seconds, and the video goes on`() {
        val (s, fake) = streaming(on = true)
        Thread.sleep(1_500)
        val flags = projectionFlags(fake)
        val status = statuses(fake)
        val cards = routeCards(fake)
        val shown = shown(fake)
        s.stats.windowLine(1_000, MonotonicClock.nowMs()) // a new window
        Thread.sleep(2_500)
        val heartbeats = heartbeatsOf(s.stats.windowLine(2_500, MonotonicClock.nowMs()))
        assertEquals("the dash-stats line counts what was sent: nothing", 0, heartbeats)
        assertEquals("the projection flag is a latch", flags, projectionFlags(fake))
        assertEquals("the route card is said when it changes", cards, routeCards(fake))
        assertEquals("and so is the status", status, statuses(fake))
        assertEquals("and nothing of what the dash shows (the 05 group: flags, cards, navigation, music)", shown, shown(fake))
        assertTrue("it was said once at the start", flags in 1..3)
    }

    /** The times (ms from [start]) at which [count] went up, sampled every 20 ms for [forMs]. */
    private fun risesOf(count: () -> Int, forMs: Long): List<Long> {
        val start = System.nanoTime()
        var seen = count()
        val at = mutableListOf<Long>()
        while ((System.nanoTime() - start) / 1_000_000L < forMs) {
            val now = count()
            if (now > seen) at += (System.nanoTime() - start) / 1_000_000L
            seen = now
            Thread.sleep(20)
        }
        return at
    }

    @Test
    fun `on, stopped with the same ring and card, every shown field is said again every 2 s, not every 30, so the dash does not clear it`() {
        // Measured in the dash's behaviour (ride of 01/12/2026): each shown field is cleared about 10 s after it was last received; every 30 s they blinked.
        val (s, fake) = streaming(on = true, timing = DashSession.Timing())
        guide(s)
        await("the nav packet and the card") { navPackets(fake) >= 1 && routeCards(fake) >= 1 }
        Thread.sleep(500)
        val fields = mapOf<String, () -> Int>(
            "05 56 = 0x55 (the flag)" to { projectionFlags(fake) },
            "the status" to { statuses(fake) },
            "the route card (the ring, the title)" to { routeCards(fake) },
            "the nav packet (the maneuver)" to { navPackets(fake) },
            "the time (06 06)" to { fake.countOf(0x06, 0x06) },
        )
        val rises = java.util.concurrent.ConcurrentHashMap<String, List<Long>>()
        val threads = fields.map { (name, count) -> Thread { rises[name] = risesOf(count, 9_000) }.also { it.start() } }
        threads.forEach { it.join() }
        for ((name, at) in rises) {
            // The time (06 06) only says again with the same minute: it is a field of the status's family, repeated as the others.
            assertTrue("$name: said again 3 times at least in 9 s, not once every 30 s: $at", at.size >= 3)
            val gaps = (listOf(0L) + at).zipWithNext { a, b -> b - a }
            assertTrue("$name: never 4.5 s without it, far from the 10 s (a lap is about 2 s; the margin is for a loaded machine): $at", gaps.all { it <= 4_500L })
            assertTrue("$name: and not at every lap either: $at", at.zipWithNext { a, b -> b - a }.all { it >= 1_000L })
        }
        assertTrue(s.state.value == DashState.STREAMING)
    }

    @Test
    fun `on, the repeated ring, card and flag never go while the rider's exit holds the projection, the 05 56 55 least of all`() {
        val (s, fake) = streaming(on = true, timing = DashSession.Timing())
        guide(s)
        await("the flag, the card and the nav packet, once") { projectionFlags(fake) >= 1 && routeCards(fake) >= 1 && navPackets(fake) >= 1 }
        // The reinforcement is on: wait for the flag to be said again, so that it is the loop's own beat that is held back next.
        val flags0 = projectionFlags(fake)
        await("the flag said again by the reinforcement", timeoutMs = 4_000) { projectionFlags(fake) > flags0 }
        fake.pressButton(0x12)
        await("the hold") { s.routeHold.isHeld }
        Thread.sleep(300)
        fun navOn() = fake.received.count { it.type == 0x06 && it.sub == 0x05 && it.value.singleOrNull()?.toInt()?.and(0xFF) == 0x55 }
        val flags = projectionFlags(fake)
        val cards = routeCards(fake)
        val navs = navPackets(fake)
        val on = navOn()
        val status = statuses(fake)
        Thread.sleep(7_000) // three or four rounds of the reinforcement
        guide(s) // Android Auto goes on with the route
        Thread.sleep(2_500)
        assertEquals("no 05 56 55", flags, projectionFlags(fake))
        assertEquals("no route card", cards, routeCards(fake))
        assertEquals("no nav packet", navs, navPackets(fake))
        assertEquals("no 06 05 55", on, navOn())
        assertTrue("the status goes on: ${statuses(fake) - status} in 9.5 s", statuses(fake) - status >= 3)
        assertTrue(s.routeHold.isHeld)
    }

    @Test
    fun `on, with nothing new the status goes every couple of seconds, so the dash never hears a long silence of the phone`() {
        // Measured in the dash's behaviour (30/11/2026): after about 10 s without one command of the phone the dash drops its Wi-Fi, with the video flowing.
        val (_, fake) = streaming(on = true, timing = DashSession.Timing())
        Thread.sleep(1_500)
        val status = statuses(fake)
        Thread.sleep(6_500)
        assertTrue("the status as the keep-alive: ${statuses(fake) - status} in 6.5 s", statuses(fake) - status in 2..4)
    }

    @Test
    fun `on, the status goes on as the keep-alive while the projection is stopped by the rider's exit`() {
        val (s, fake) = streaming(on = true, timing = DashSession.Timing())
        guide(s)
        await("the nav packet") { navPackets(fake) >= 1 }
        fake.pressButton(0x12)
        await("the hold") { s.routeHold.isHeld }
        val status = statuses(fake)
        val flags = projectionFlags(fake)
        Thread.sleep(6_500)
        assertTrue("the status still goes: ${statuses(fake) - status} in 6.5 s", statuses(fake) - status >= 2)
        assertEquals("and nothing says projecting", flags, projectionFlags(fake))
        assertTrue(s.routeHold.isHeld)
    }

    @Test
    fun `on, the weather the burst's own status packet wiped goes again right after the burst, not seconds later`() {
        // Ride of 30/11/2026: at every connection the status with the weather went, the burst's last packet (a status with "no weather", 06 08 = FF) wiped it 0.2 s
        // later, and the dash showed no weather for about 3 s, until the streaming said everything again: the filter held the status as said.
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakes += it; current = it }
        val s = DashSession(
            scope, sendOnChange = { true }, socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest) },
            weatherProvider = { DashCommands.Weather(tempC = 25, icon = 0x05) }, calendarNow = FIXED_CLOCK,
            timing = DashSession.Timing(reaffirmMs = 0L), // no reinforcement here: it would say the weather again by itself, 2 s later
        ).also { session = it }
        s.connect("DashFake")
        await("ready") { s.state.value == DashState.READY }
        fun weathers() = fake.received.filter { it.type == 0x06 && it.sub == 0x08 }.map { it.value.single().toInt() and 0xFF }
        await("the burst's status, with no weather") { DashCommands.WEATHER_NONE in weathers() }
        // Not streaming: nothing but the status after the burst can put the weather back.
        Thread.sleep(600)
        assertEquals("the last word of the phone on the weather is the weather, not the burst's blank: ${weathers()}", 0x05, weathers().last())
    }

    @Test
    fun `the dash that starts to show is told the time again, though it did not change and is not the status`() {
        // The status goes again by itself (the burst, and the reinforcement when it is on), so it cannot tell whether everything is said again when the stream starts: the time can,
        // which the filter holds until its minute changes. The session's wall clock is a fixed one here (10:20:55, 5 s from the turn of the minute), so no turn of the minute can fall in
        // the middle of the test, whenever it runs.
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakes += it; current = it }
        val s = DashSession(
            scope, sendOnChange = { true }, socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest) },
            calendarNow = { java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 1, 10, 20, 55) },
            timing = CHANGES_ONLY, // the reinforcement says the time again every 2 s by itself: this test is about what the start of the show does
        ).also { session = it }
        s.idleCard = DashIdleCard.HIDDEN
        s.connect("DashFake")
        await("ready") { s.state.value == DashState.READY }
        fun times() = fake.countOf(0x06, 0x06)
        await("the burst's time and the loop's first") { times() >= 2 }
        Thread.sleep(2_300)
        val before = times()
        assertEquals("held as said while nothing shows: two turns of the loop add no time", 2, before)
        s.startStreaming()
        fake.ackIdrFrame()
        await("the time again, for the dash that starts to show", timeoutMs = 4_000) { times() > before }
    }

    @Test
    fun `off, the same projection sends the flag at 4 Hz, the status and the route card every second, as before`() {
        val (s, fake) = streaming(on = false)
        Thread.sleep(1_000)
        val flags = projectionFlags(fake)
        val status = statuses(fake)
        val cards = routeCards(fake)
        s.stats.windowLine(1_000, MonotonicClock.nowMs()) // a new window
        Thread.sleep(2_500)
        val line = s.stats.windowLine(2_500, MonotonicClock.nowMs())
        assertTrue("the dash-stats line counts every heartbeat, as before: $line", heartbeatsOf(line) >= 8)
        assertTrue("flag: ${projectionFlags(fake) - flags} in 2.5 s", projectionFlags(fake) - flags >= 8)
        assertTrue("status: ${statuses(fake) - status} in 2.5 s", statuses(fake) - status >= 2)
        assertTrue("route card: ${routeCards(fake) - cards} in 2.5 s", routeCards(fake) - cards >= 2)
    }

    @Test
    fun `the log says whether the session sends only what changed`() {
        streaming(on = true)
        assertTrue(logged().any { it.contains("dash") && it.endsWith("send-on-change on") })
        session?.disconnect()
        val (_, _) = streaming(on = false)
        assertTrue(logged().any { it.endsWith("send-on-change off") })
    }

    @Test
    fun `the data of the bike is not asked again on a timer with the switch on, the burst asked once`() {
        val src = java.io.File("src/main/java/com/reau/app/dash/DashSession.kt").readText()
        assertTrue("if (!change.enabled && dataRefreshDue(n, _state.value)) {" in src)
        val (_, fake) = streaming(on = true)
        assertEquals("the burst's ask and nothing else", 1, fake.countOf(0x0A, 0x02))
    }

    @Test
    fun `on, what did not change is said again after the reaffirmation's time, the flag, the status and the route card, never the bike's data`() {
        // 0.7 s here so the test is short (the 1 Hz loops then say it at each turn, the 4 Hz one at every third); 30 s in the app (SendOnChangeTest).
        val (_, fake) = streaming(on = true, timing = DashSession.Timing(reaffirmMs = 700L))
        Thread.sleep(1_500)
        val flags = projectionFlags(fake)
        val status = statuses(fake)
        val cards = routeCards(fake)
        Thread.sleep(3_200)
        assertTrue("flag: ${projectionFlags(fake) - flags} in 3.2 s, not 4 a second", projectionFlags(fake) - flags in 2..6)
        assertTrue("status: ${statuses(fake) - status} in 3.2 s", statuses(fake) - status >= 2)
        assertTrue("route card: ${routeCards(fake) - cards} in 3.2 s", routeCards(fake) - cards >= 2)
        assertEquals("the burst's ask of the bike's data and nothing else", 1, fake.countOf(0x0A, 0x02))
    }

    // ── on: what changes goes, once ─────────────────────────────────────────

    @Test
    fun `a call going out once and a change of its state once more, the name never every second`() {
        // No reinforcement here: the test counts the status that goes for the call, and only that.
        val (s, fake) = streaming(on = true, timing = DashSession.Timing(reaffirmMs = 0L))
        Thread.sleep(500)
        s.showCaller("Ana")
        await("the name") { fake.countOf(0x05, 0x22) >= 1 }
        Thread.sleep(1_500)
        val status = statuses(fake)
        Thread.sleep(2_300)
        assertEquals("the name once", 1, fake.countOf(0x05, 0x22))
        assertEquals("the status said the call once, in the next second, and nothing since", status, statuses(fake))
        s.showCaller("Ana", inCall = true)
        await("the new state") { fake.countOf(0x05, 0x22) >= 2 }
        Thread.sleep(1_500)
        assertEquals("the second state once", 2, fake.countOf(0x05, 0x22))
        s.clearCaller()
        Thread.sleep(500)
        s.showCaller("Ana", inCall = true) // the very state and name the dash was last told: after a clear it is new again
        await("a next call is a first one") { fake.countOf(0x05, 0x22) >= 3 }
    }

    @Test
    fun `the music card goes whole once, the pause alone, the next song's text alone`() {
        val (s, fake) = streaming(on = true)
        Thread.sleep(500)
        s.updateNowPlaying("Song", "Album", "Artist", playing = true)
        await("the card") { fake.countOf(0x05, 0x0D) >= 1 }
        Thread.sleep(2_300)
        assertEquals("the text once", 1, fake.countOf(0x05, 0x0D))
        assertEquals("the light on once", 1, fake.received.count { it.type == 0x05 && it.sub == 0x17 && it.value.singleOrNull()?.toInt()?.and(0xFF) == 0x55 })
        s.updateNowPlaying("Song", "Album", "Artist", playing = true)
        Thread.sleep(1_300)
        assertEquals("the same song again says nothing", 1, fake.countOf(0x05, 0x0D))
        val plays = fake.countOf(0x05, 0x19)
        s.updateNowPlaying("Song", "Album", "Artist", playing = false)
        await("the pause") { fake.countOf(0x05, 0x19) > plays }
        Thread.sleep(1_300)
        assertEquals("the pause is the play state alone", 1, fake.countOf(0x05, 0x0D))
        assertEquals(plays + 1, fake.countOf(0x05, 0x19))
        s.updateNowPlaying("Other", "Album", "Artist", playing = false)
        await("the new text") { fake.countOf(0x05, 0x0D) >= 2 }
        Thread.sleep(1_300)
        assertEquals(2, fake.countOf(0x05, 0x0D))
    }

    @Test
    fun `a music card that goes away and comes back shows whole, every packet again`() {
        val (s, fake) = streaming(on = true)
        s.updateNowPlaying("Song", "Album", "Artist", playing = true)
        await("the card") { fake.countOf(0x05, 0x0D) >= 1 }
        fun lights(value: Int) = fake.received.count { it.type == 0x05 && it.sub == 0x17 && it.value.singleOrNull()?.toInt()?.and(0xFF) == value }
        val burstsOff = lights(0xAA) // the initial burst says "no song" once
        s.musicCardAllowed = false
        await("the clear") { lights(0xAA) > burstsOff }
        s.musicCardAllowed = true
        await("the text again") { fake.countOf(0x05, 0x0D) >= 2 }
        await("the play state again") { fake.countOf(0x05, 0x19) >= 2 }
        await("the cover's flag again") { fake.countOf(0x05, 0x58) >= 2 }
        assertEquals("the light is on again too", 2, lights(0x55))
    }

    @Test
    fun `the nav packet goes when the guidance changes, not every second, and again for a guidance after none`() {
        val (s, fake) = streaming(on = true)
        guide(s)
        await("the nav packet") { navPackets(fake) >= 1 }
        Thread.sleep(2_300)
        assertEquals("one, while it says the same", 1, navPackets(fake))
        guide(s, meters = 60)
        await("the change") { navPackets(fake) >= 2 }
        Thread.sleep(1_300)
        assertEquals(2, navPackets(fake))
        s.clearNavInfo()
        Thread.sleep(1_300)
        guide(s, meters = 60)
        await("the same guidance after none is new to the dash") { navPackets(fake) >= 3 }
    }

    @Test
    fun `the route card goes when its title does, an action's name and then the street again`() {
        val (s, fake) = streaming(on = true)
        Thread.sleep(1_200)
        val cards = routeCards(fake)
        assertTrue(s.echoAction("Zoom +"))
        await("the card with the name") { routeCards(fake) > cards }
        val named = routeCards(fake)
        await("the card back to the title when the name runs out", timeoutMs = ActionEcho.SHOW_MS + 4_000) { routeCards(fake) > named }
        val back = routeCards(fake)
        Thread.sleep(2_500)
        assertEquals("the title is held by the dash, the card is not repeated", back, routeCards(fake))
    }

    @Test
    fun `a volume step puts the status on the wire at once, and the same status again says nothing`() {
        var level = 3
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakes += it; current = it }
        val s = DashSession(
            scope, sendOnChange = { true }, socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest) },
            phoneStatusProvider = { DashCommands.PhoneStatus(80, charging = false, gpsOn = true, signalPresent = true, musicLevel = level) }, calendarNow = FIXED_CLOCK,
            timing = DashSession.Timing(reaffirmMs = 0L), // no reinforcement here: the test counts the status that goes for a change, and only that
        ).also { session = it }
        s.idleCard = DashIdleCard.HIDDEN
        s.connect("DashFake")
        await("ready") { s.state.value == DashState.READY }
        s.startStreaming()
        fake.ackIdrFrame()
        await("the ack") { s.firstFrameConfirmed }
        Thread.sleep(1_500)
        val status = statuses(fake)
        s.sendStatusNow()
        Thread.sleep(500)
        assertEquals("the same volume: nothing to say", status, statuses(fake))
        level = 4
        s.sendStatusNow()
        await("the new level at once") { statuses(fake) > status }
        Thread.sleep(1_500)
        assertEquals("said once, the loop's next second adds nothing", status + 1, statuses(fake))
    }

    @Test
    fun `a press that shows the maneuver ring sends the card at once with the answer, and the next second adds no second card`() {
        val (s, fake) = streaming(on = true) { it.maneuverCircleEnabled = false }
        guide(s)
        await("the guidance card") { navPackets(fake) >= 1 }
        Thread.sleep(1_300)
        val cards = routeCards(fake)
        fake.pressButton(0x13)
        await("the card with the ring") { routeCards(fake) > cards }
        Thread.sleep(2_000)
        assertEquals("the card of the press, once", cards + 1, routeCards(fake))
    }

    @Test
    fun `a press that changes the ring but not what the card says sends no card`() {
        // With no guidance and the card with no route hidden, the ring on or off draws the same card: nothing is new to the dash.
        val (_, fake) = streaming(on = true) { it.maneuverCircleEnabled = false }
        Thread.sleep(1_500)
        val cards = routeCards(fake)
        fake.pressButton(0x13)
        Thread.sleep(2_500)
        assertEquals("the same card, not said again", cards, routeCards(fake))
    }

    // ── on: a new link says everything again ────────────────────────────────

    @Test
    fun `a reconnection says the projection flag, the status and the route card to the new dash, even with nothing changed`() {
        val (s, first) = streaming(on = true)
        guide(s)
        s.updateNowPlaying("Song", "Album", "Artist")
        await("the first dash has it all") { navPackets(first) >= 1 && first.countOf(0x05, 0x0D) >= 1 }
        s.disconnect()
        val second = connect(s)
        guide(s) // a disconnect ends the guidance; Android Auto's goes on and says the same thing again
        await("the nav packet to the new dash") { navPackets(second) >= 1 }
        await("the music card to the new dash") { second.countOf(0x05, 0x0D) >= 1 }
        await("the route card to the new dash") { routeCards(second) >= 2 }
        await("the status to the new dash, after the burst's and the first turn's") { statuses(second) >= 3 }
        // Waited for, not read at once: since the status goes again right after the burst, the third status can come before the stream's flag does.
        await("the flag: the nav entry's and the stream's") { projectionFlags(second) >= 2 }
    }

    @Test
    fun `the dash's own exit from the navigation makes the next card and nav packet new to it`() {
        val (s, fake) = streaming(on = true)
        guide(s)
        await("the card and the packet") { navPackets(fake) >= 1 && s.change.holds(SendOnChange.ROUTE_CARD) && s.change.holds(SendOnChange.NAV) }
        fake.pressButton(0x12)
        await("the hold") { s.routeHold.isHeld }
        assertFalse("the card is not held as sent after the navigation off", s.change.holds(SendOnChange.ROUTE_CARD))
        assertFalse(s.change.holds(SendOnChange.NAV))
        val packets = navPackets(fake)
        val inactiveAt = MonotonicClock.nowMs()
        s.clearNavInfo(inactiveAt)
        s.updateNavInfo(0x14, 80, DashCommands.NAV_UNIT_METERS, 32, DashCommands.NAV_UNIT_KM_TENTHS, nowMs = inactiveAt + RouteHold.NEW_GUIDANCE_AFTER_MS)
        await("the same guidance after the exit brings the nav packet back") { navPackets(fake) > packets }
    }

    // ── off: the old behaviour, exactly ─────────────────────────────────────

    @Test
    fun `off, a call's name goes every second and the data of the bike is not touched by the switch`() {
        val (s, fake) = streaming(on = false)
        s.showCaller("Ana")
        await("the name") { fake.countOf(0x05, 0x22) >= 1 }
        Thread.sleep(2_300)
        assertTrue("the name every second: ${fake.countOf(0x05, 0x22)}", fake.countOf(0x05, 0x22) >= 3)
        assertFalse(s.change.enabled)
        assertFalse("nothing is held with the switch off", s.change.holds(SendOnChange.STATUS))
    }

    @Test
    fun `off, a press that shows the maneuver ring sends the card with the answer and the second's card follows, as before`() {
        val (s, fake) = streaming(on = false) { it.maneuverCircleEnabled = false }
        guide(s)
        await("the guidance card") { navPackets(fake) >= 1 }
        Thread.sleep(1_300)
        val cards = routeCards(fake)
        fake.pressButton(0x13)
        await("the card with the ring") { routeCards(fake) > cards }
        Thread.sleep(2_000)
        assertTrue("the press's and the seconds': ${routeCards(fake) - cards}", routeCards(fake) - cards >= 3)
    }

    @Test
    fun `the loops keep the clock and the data of the bike on their old timers with the switch off, and by the minute and once with it on`() {
        val src = java.io.File("src/main/java/com/reau/app/dash/DashSession.kt").readText()
        assertTrue(src, "if (runCatching { sendStatus(sock, status) }.getOrDefault(true)) stats.heartbeat()" in src)
        assertTrue(src, "                sendClock(sock, n)\n" in src)
        assertTrue(src, "change.attempt(SendOnChange.CLOCK, DashCommands.clockShown(now)) {\n                runCatching { sock.send(DashCommands.timeSync(now)) }.getOrDefault(false)" in src)
        assertTrue(src, "} else if (tick % 30 == 0) {\n            runCatching { sock.send(DashCommands.timeSync()) }" in src)
        assertTrue(src, "        if (change.enabled) {\n            val now = calendarNow()" in src)
    }

    @Test
    fun `off, the nav packet goes every second`() {
        val (s, fake) = streaming(on = false)
        guide(s)
        await("the nav packet") { navPackets(fake) >= 1 }
        Thread.sleep(2_300)
        assertTrue("${navPackets(fake)}", navPackets(fake) >= 3)
    }
}
