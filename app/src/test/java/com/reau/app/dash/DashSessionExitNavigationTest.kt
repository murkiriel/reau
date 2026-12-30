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
import org.junit.Rule
import org.junit.Test

/**
 * The rider's yes to the dash's own "Exit navigation?" (its 09 00 0x12): since 28/11/2026 the projection to the dash STOPS. REau answers
 * 06 80 0x12, sends 06 05 = 0xAA and 05 56 = 0xAA, and from then on sends no projection flag (05 56 = 0x55), no route card and no nav packet (both carry 06 05 = 0x55)
 * and no video, until a NEW guidance; the session with the dash goes on (its telemetry, its buttons, the status), no watch takes the stop for a failure. The stop
 * belongs to the link it was said on (owner's decision of 29/11/2026, after a ride on which it outlived 15 links and the dash's power cycle): a link that drops and comes
 * back enters the navigation as any link does. A real [DashSession] streaming to [FakeDashPeer] over the loopback, as DashSessionCallCardTest does; what
 * is checked is what goes on the wire, and the ride log's lines.
 */
class DashSessionExitNavigationTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private var fakeDash: FakeDashPeer? = null
    private val logFile = java.nio.file.Files.createTempFile("exit-navigation", ".log").toFile()

    @After
    fun tearDown() {
        session?.disconnect()
        scope.cancel()
        fakeDash?.close()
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

    private val pauses = java.util.concurrent.CopyOnWriteArrayList<Boolean>()

    private fun streaming(
        reaffirmMs: Long = SendOnChange.REFRESH_MS,
        quietMs: Long = RouteHold.DASH_OWN_OPEN_QUIET_MS,
        beforeConnect: (DashSession) -> Unit = {},
    ): Pair<DashSession, FakeDashPeer> {
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        ImageGap.clock.forget()
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val s = DashSession(
            scope, socketFactory = { DashSocket(null, ctrlDest = fakeDash!!.ctrlDest, rtpDest = fakeDash!!.rtpDest) },
            timing = DashSession.Timing(reaffirmMs = reaffirmMs, dashOwnOpenQuietMs = quietMs),
        ).also { session = it }
        s.onProjectionPaused = { pauses += it }
        beforeConnect(s)
        s.connect("DashFake")
        await("the session to be ready") { s.state.value == DashState.READY || s.state.value == DashState.ERROR }
        assertEquals(DashState.READY, s.state.value)
        s.startStreaming()
        fake.ackIdrFrame()
        await("the dash's ack") { s.firstFrameConfirmed }
        scope.launch {
            while (isActive) {
                fake.ackPFrame()
                delay(300)
            }
        }
        return s to fake
    }

    private fun guide(s: DashSession, nowMs: Long = MonotonicClock.nowMs()) =
        s.updateNavInfo(0x14, 80, DashCommands.NAV_UNIT_METERS, 32, DashCommands.NAV_UNIT_KM_TENTHS, nowMs = nowMs)

    /** The cards and packets that put the dash in its navigation: every TLV 06 05 = 0x55 (the route card's and the nav packet's projection flag). */
    private fun navOn(fake: FakeDashPeer) = fake.received.count { it.type == 0x06 && it.sub == 0x05 && it.value.singleOrNull()?.toInt()?.and(0xFF) == 0x55 }

    // A TLV value is a signed Byte: 0xAA reads as -86 through toInt(), so the compare masks it (the first version of this test waited for ever for the 06 05 AA that was on the wire).
    private fun logged(): List<String> {
        com.reau.app.data.RideDiagnostics.logAndWait("end", "marker", timeoutMs = 10_000)
        return logFile.readLines()
    }

    private fun value(tlv: com.reau.app.dash.protocol.Tlv) = tlv.value.singleOrNull()?.toInt()?.and(0xFF)

    /** The projection flag said "on" (05 56 = 0x55): the latch that makes the dash show the projection. */
    private fun projecting(fake: FakeDashPeer) = fake.received.count { it.type == 0x05 && it.sub == 0x56 && value(it) == 0x55 }

    /** Everything that would bring the dash back to the navigation: the flag, the cards' and the packets' 06 05 = 0x55, a maneuver. */
    private fun bringsBack(fake: FakeDashPeer) = projecting(fake) + navOn(fake) + fake.countOf(0x05, 0x02)

    /** A packet of video as the loop would hand it: a single NAL unit of a P-frame. */
    private fun rtp(): ByteArray = ByteArray(40).also { it[0] = 0x80.toByte(); it[1] = 96; it[12] = 0x41 }

    private fun exit(s: DashSession, fake: FakeDashPeer) {
        fake.pressButton(0x12)
        await("the projection stopped") { s.projectionPaused && fake.received.any { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA } }
        Thread.sleep(300)
    }

    @Test
    fun `the answer 06 80 12 goes first, then 06 05 AA and 05 56 AA, the video is told to stop and the log says it`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        val before = fake.received.size
        fake.pressButton(0x12)
        await("the projection off") { fake.received.drop(before).any { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA } }
        val after = fake.received.drop(before)
        val answer = after.indexOfFirst { it.type == 0x06 && it.sub == 0x80 && value(it) == 0x12 }
        val navOff = after.indexOfFirst { it.type == 0x06 && it.sub == 0x05 && value(it) == 0xAA }
        val projectionOff = after.indexOfFirst { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA }
        assertTrue("the 06 80 12 answer, then 06 05 AA, then 05 56 AA: $answer, $navOff, $projectionOff", answer in 0 until navOff && navOff < projectionOff)
        assertTrue(s.routeHold.isHeld && s.projectionPaused)
        await("the video told to stop") { pauses.toList() == listOf(true) }
        assertTrue(logged().any { it.contains("exit navigation: projection stopped: 06 05 AA and 05 56 AA sent, no flag, no card and no video until a new guidance") })
    }

    @Test
    fun `after the exit no flag, no card, no nav packet and no video go, while the session with the dash goes on`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card and the flag") { navOn(fake) >= 2 && projecting(fake) >= 2 }
        s.sendRtp(rtp())
        await("video before the exit") { fake.rtpBytesReceived.get() > 0 }
        exit(s, fake)
        val back = bringsBack(fake)
        val video = fake.rtpBytesReceived.get()
        val packets = fake.packetsReceived.get()
        val until = System.nanoTime() + 2_500_000_000L
        while (System.nanoTime() < until) {
            s.sendRtp(rtp()) // a frame already on its way out of the encoder
            guide(s) // Android Auto goes on with the route
            Thread.sleep(50)
        }
        assertEquals("no 05 56 55, no 06 05 55, no maneuver", back, bringsBack(fake))
        assertEquals("not one byte of video", video, fake.rtpBytesReceived.get())
        assertTrue("the rest goes on (the status, the answers to the dash): ${fake.packetsReceived.get()} packets after $packets", fake.packetsReceived.get() >= packets + 3)
        assertEquals("the session is still the dash's", DashState.STREAMING, s.state.value)
    }

    @Test
    fun `with send-on-change, neither the change nor the reaffirmation says projecting or sends the card while it is stopped`() {
        // The reaffirmation of what did not change, every 30 s on the bike, every 400 ms here: three or more rounds of it pass while the projection is stopped.
        val (s, fake) = streaming(reaffirmMs = 400)
        guide(s)
        await("the latch and the card, said and said again") { projecting(fake) >= 2 && navOn(fake) >= 2 }
        exit(s, fake)
        val back = bringsBack(fake)
        val status = fake.countOf(0x06, 0x08)
        // A change of what the card says, and time for the reaffirmation of every key.
        s.updateNavInfo(0x16, 40, DashCommands.NAV_UNIT_METERS, 30, DashCommands.NAV_UNIT_KM_TENTHS)
        Thread.sleep(2_000)
        assertEquals("nothing that brings the dash back, by change or by the slow reaffirmation", back, bringsBack(fake))
        assertTrue("the reaffirmation itself goes on for what is not the projection's", fake.countOf(0x06, 0x08) > status)
        // And when it opens again everything is said at once, though the dash heard it all before.
        val inactiveAt = MonotonicClock.nowMs()
        s.clearNavInfo(inactiveAt)
        s.updateNavInfo(0x14, 80, DashCommands.NAV_UNIT_METERS, 32, DashCommands.NAV_UNIT_KM_TENTHS, nowMs = inactiveAt + RouteHold.NEW_GUIDANCE_AFTER_MS)
        await("the flag and the card again") { projecting(fake) > 0 && bringsBack(fake) >= back + 3 }
    }

    @Test
    fun `no watch takes the stopped video for a failure, and the stopped time is not time without the picture`() {
        val (s, fake) = streaming { }
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        val summary = com.reau.app.data.RideSummary().also { com.reau.app.data.ProjectionSummary.current = it }
        exit(s, fake)
        // Longer than the RX watchdog (4 s) and with not one frame: the dash goes on talking (its acks stand for its telemetry here), so nothing fails.
        Thread.sleep(5_500)
        assertEquals(DashState.STREAMING, s.state.value)
        val line = summary.line(nowMs = 10_000, marks = 0, noImageMs = ImageGap.clock.totalMs(MonotonicClock.nowMs()))
        assertTrue(line, "watchdogs=0" in line && "drops dash=0" in line && "no image=0s" in line)
        val lines = logged()
        assertFalse(lines.any { "watchdog" in it || "session fail" in it || "link lost" in it || "RTP" in it })
    }

    @Test
    fun `a button of the dash is answered as before and does not open the projection`() {
        val (s, fake) = streaming()
        s.maneuverCircleEnabled = false
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        exit(s, fake)
        val back = bringsBack(fake)
        val heard = mutableListOf<com.reau.app.dash.protocol.DashButtonEvent>()
        s.onButton = { synchronized(heard) { heard += it } }
        val answers = fake.countOf(0x06, 0x80)
        // A media press (it hides the ring, whose answer would carry the card) and a map press.
        for (code in listOf(0x05, 0x01, 0x05)) fake.pressButton(code)
        await("the three answers") { fake.countOf(0x06, 0x80) >= answers + 3 }
        Thread.sleep(1_200)
        assertEquals("the presses reached the joystick's handler", 3, synchronized(heard) { heard.size })
        assertEquals("and brought nothing back", back, bringsBack(fake))
        assertTrue(s.projectionPaused)
        assertEquals("the video was told to stop once, and never to start", listOf(true), pauses.toList())
    }

    @Test
    fun `the guidance Android Auto goes on with does not open it, and neither does a recalculation`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        exit(s, fake)
        val back = bringsBack(fake)
        repeat(3) { guide(s, MonotonicClock.nowMs() + 60_000L * (it + 1)) }
        val inactiveAt = MonotonicClock.nowMs() + 300_000L
        s.clearNavInfo(inactiveAt)
        guide(s, inactiveAt + 7_000)
        Thread.sleep(1_500)
        assertEquals(back, bringsBack(fake))
        assertTrue(s.projectionPaused)
        assertFalse(logged().any { it.contains("projection reopened") })
    }

    @Test
    fun `a new guidance after ten seconds without one opens it at once, flag, card and video, and the log says so`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        exit(s, fake)
        val flags = projecting(fake)
        val cards = navOn(fake)
        val video = fake.rtpBytesReceived.get()
        val inactiveAt = MonotonicClock.nowMs()
        s.clearNavInfo(inactiveAt)
        val mark = fake.received.size
        s.updateNavInfo(0x14, 80, DashCommands.NAV_UNIT_METERS, 32, DashCommands.NAV_UNIT_KM_TENTHS, nowMs = inactiveAt + RouteHold.NEW_GUIDANCE_AFTER_MS)
        await("the flag and the card again") { projecting(fake) > flags && navOn(fake) > cards }
        val after = fake.received.drop(mark)
        val flag = after.indexOfFirst { it.type == 0x05 && it.sub == 0x56 && value(it) == 0x55 }
        val card = after.indexOfFirst { it.type == 0x06 && it.sub == 0x05 && value(it) == 0x55 }
        assertTrue("05 56 55 is reaffirmed before the card: $flag, $card", flag in 0 until card)
        assertFalse(s.routeHold.isHeld || s.projectionPaused)
        assertEquals("the video stopped, then started again", listOf(true, false), pauses.toList())
        s.sendRtp(rtp())
        await("the video goes again") { fake.rtpBytesReceived.get() > video }
        assertTrue(logged().any { it.contains("projection reopened by new guidance") })
        // Projecting again, a link lost is time without the picture again.
        ImageGap.clock.lost(MonotonicClock.nowMs(), heardAgoMs = 0)
        assertTrue(ImageGap.clock.totalMs(MonotonicClock.nowMs() + 1_000) >= 1_000)
    }

    @Test
    fun `an exit with no guidance is ended by the first guidance, at once, and by nothing else`() {
        val (s, fake) = streaming()
        await("the route card") { navOn(fake) >= 2 }
        exit(s, fake)
        val back = bringsBack(fake)
        Thread.sleep(2_500)
        assertEquals("no time limit: nothing comes back by itself", back, bringsBack(fake))
        assertTrue(s.projectionPaused)
        guide(s)
        await("the flag and the card again") { bringsBack(fake) >= back + 2 }
        assertFalse(s.projectionPaused)
        assertTrue(logged().any { it.contains("projection reopened by new guidance") })
    }

    @Test
    fun `the log says the two commands did not go when the send failed, and the projection is stopped all the same`() {
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        val loopback = java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 9)
        val sock = DashSocket(ctrlDest = loopback, rtpDest = loopback)
        try {
            repeat(5) { sock.testOnlySendFailed(java.io.IOException("link down")) }
            val s = DashSession(scope).also { session = it }
            s.exitNavigationConfirmed(sock)
            assertTrue(s.projectionPaused)
            val lines = logged()
            assertTrue(lines.any { it.contains("exit navigation: projection stopped: 06 05 AA and 05 56 AA NOT sent (a send failed)") })
            assertFalse(lines.any { it.contains("AA sent,") })
            assertEquals(DashSession.exitLine(false).replace("NOT sent (a send failed)", "sent"), DashSession.exitLine(true))
        } finally {
            sock.close()
        }
    }

    /** A new link of the same session to a new dash (the machine closed the session and a dash answers the next connection): streaming, with its acks. */
    private fun nextLink(s: DashSession): FakeDashPeer {
        fakeDash?.close()
        val next = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        s.connect("DashFake")
        await("the session to be ready again") { s.state.value == DashState.READY || s.state.value == DashState.ERROR }
        assertEquals(DashState.READY, s.state.value)
        s.startStreaming()
        scope.launch {
            while (isActive) {
                next.ackPFrame()
                delay(300)
            }
        }
        return next
    }

    @Test
    fun `a dash that drops and comes back finds the navigation as on any link, with the flag, the card, the start and the video, and the log says nothing of the exit`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        exit(s, fake)
        assertTrue(s.projectionPaused)
        // The link ends (the machine closes the session to try again) and a new dash answers the next connection.
        s.disconnect()
        assertFalse("the rider's exit belongs to the link it was said on", s.projectionPaused)
        assertFalse(s.routeHold.isHeld)
        // The dash is no longer stopped on purpose: a link lost from here on is time without the picture.
        ImageGap.clock.lost(MonotonicClock.nowMs(), heardAgoMs = 0)
        assertTrue(ImageGap.clock.totalMs(MonotonicClock.nowMs() + 1_000) >= 1_000)
        val back = nextLink(s)
        await("the navigation's start on the new link") { back.received.any { it.type == 0x06 && it.sub == 0x80 && value(it) == 0x0B } }
        // Android Auto goes on with the same route all along.
        guide(s)
        s.sendRtp(rtp())
        await("the flag, the card and the video on the new link") { projecting(back) >= 1 && navOn(back) >= 1 && back.rtpBytesReceived.get() > 0 }
        assertFalse(s.projectionPaused)
        assertEquals(DashState.STREAMING, s.state.value)
        assertFalse(logged().any { it.contains("new link with the projection stopped") })
    }

    @Test
    fun `after an exit the next link sends 05 56 55 and the video with no new guidance to wait for, even when there was none`() {
        val (s, fake) = streaming()
        await("the dash's own state") { fake.received.isNotEmpty() }
        exit(s, fake) // no guidance at the exit: it used to wait for the first one, for ever
        s.disconnect()
        val back = nextLink(s)
        s.sendRtp(rtp())
        await("05 56 55, the navigation's start and the video, with no guidance at all") {
            projecting(back) >= 1 && back.received.any { it.type == 0x06 && it.sub == 0x80 && value(it) == 0x0B } && back.rtpBytesReceived.get() > 0
        }
        assertEquals("no guidance came", null, s.navNow)
        assertFalse(s.projectionPaused)
    }

    @Test
    fun `the dash's 0B, once the quiet time after the exit has passed, opens the projection again, as a new guidance does, and with nothing stopped it does nothing`() {
        // The quiet time is made short here (0.2 s; exit() waits 0.3 s): the real one, 3 s, is proved further down with the clock told.
        val (s, fake) = streaming(quietMs = 200)
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        // Nothing stopped: the button is only a line in the log.
        val before = bringsBack(fake)
        fake.pressButton(0x0B)
        Thread.sleep(600)
        assertFalse(s.projectionPaused)
        assertTrue("nothing was reopened: ${pauses.toList()}", pauses.isEmpty())
        assertFalse(logged().any { it.contains("rider's exit released") })
        assertTrue(bringsBack(fake) >= before) // the periodic card goes on, as ever
        exit(s, fake)
        val flags = projecting(fake)
        val cards = navOn(fake)
        val mark = fake.received.size
        fake.pressButton(0x0B)
        await("the flag and the card again") { projecting(fake) > flags && navOn(fake) > cards }
        val after = fake.received.drop(mark)
        val flag = after.indexOfFirst { it.type == 0x05 && it.sub == 0x56 && value(it) == 0x55 }
        val card = after.indexOfFirst { it.type == 0x06 && it.sub == 0x05 && value(it) == 0x55 }
        assertTrue("05 56 55 before the card: $flag, $card", flag in 0 until card)
        assertFalse(s.projectionPaused)
        // The video is told after the flag and the card went: the receive loop's thread may still be on its way from the wire to the callback.
        await("the video told to start again") { pauses.size >= 2 }
        assertEquals("the video stopped at the exit and opens again as a new stream", listOf(true, false), pauses.toList())
        s.sendRtp(rtp())
        await("the video goes again") { fake.rtpBytesReceived.get() > 0 }
        assertTrue(logged().any { it.contains("rider's exit released: the dash asked to open the navigation") })
        // A second 0B does nothing more.
        val again = pauses.size
        fake.pressButton(0x0B)
        Thread.sleep(400)
        assertEquals(again, pauses.size)
    }

    @Test
    fun `the ride of 29-11, the exit, three links that drop, the dash off for minutes, ends with the navigation and the video on the first link`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        exit(s, fake)
        // Three links, each one gone a moment after it came (the dash dropping them), then the dash off: nothing of the exit is left on any of them.
        var link: FakeDashPeer = fake
        repeat(3) {
            s.disconnect()
            link = nextLink(s)
            await("the navigation on link ${it + 1}") { navOn(link) >= 1 && projecting(link) >= 1 }
            assertFalse("link ${it + 1} is not held", s.projectionPaused)
            Thread.sleep(150)
        }
        s.disconnect() // the dash is switched off: no link for a long while
        assertFalse(s.projectionPaused)
        val first = nextLink(s) // it comes back
        guide(s)
        s.sendRtp(rtp())
        await("the navigation and the video on the first link after the dash was off") { navOn(first) >= 1 && projecting(first) >= 1 && first.rtpBytesReceived.get() > 0 }
        assertFalse(s.projectionPaused)
        assertEquals("the video was told to stop once, at the exit, and never kept stopped by a later link", listOf(true), pauses.toList())
    }

    @Test
    fun `a link that ends with nothing stopped forgets the guidance, and the next link enters the navigation as before`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        s.disconnect()
        assertFalse(s.projectionPaused)
        s.routeHold.hold { true }
        assertTrue("no guidance was left over from before the end of the link", s.routeHold.active(MonotonicClock.nowMs()))
    }

    @Test
    fun `a link lost while the projection is stopped opens no gap of time without the picture, and one lost while projecting does`() {
        val clock = ImageGapClock()
        clock.streaming(1_000)
        clock.pausedByRider(true)
        clock.lost(60_000, heardAgoMs = 500)
        assertEquals("the dash showed its own screen because the rider asked", 0L, clock.totalMs(120_000))
        assertEquals(null, clock.streaming(125_000))
        clock.pausedByRider(false)
        clock.lost(200_000, heardAgoMs = 500)
        assertEquals(10_500L, clock.totalMs(210_000))
        clock.pausedByRider(true)
        clock.forget()
        clock.streaming(1_000)
        clock.lost(5_000, heardAgoMs = 0)
        assertEquals("a new projection starts with nothing stopped", 1_000L, clock.totalMs(6_000))
    }

    private fun ignoredBy0B(): List<Int> = logged().mapNotNull { Regex("""dash's own 0B after the exit ignored \((\d+) ms\)""").find(it)?.groupValues?.get(1)?.toInt() }

    @Test
    fun `the dash's own 0B 1,8 s after the exit is ignored, with the line, and the projection stays stopped`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        val exitedAt = MonotonicClock.nowMs()
        exit(s, fake)
        val back = bringsBack(fake)
        // The one on the wire, a moment after the exit (well within the 3 s)...
        fake.pressButton(0x0B)
        await("the line") { ignoredBy0B().isNotEmpty() }
        // ...and the one the dash's clock sends 1.8 s after it, told with that time.
        assertFalse(s.dashAsksForNavigation(exitedAt + 1_800))
        val told = ignoredBy0B()
        assertEquals(2, told.size)
        assertTrue("the delay is told, counted from the exit: $told", told.last() in (1_800 - (MonotonicClock.nowMs() - exitedAt))..1_800)
        Thread.sleep(600)
        assertTrue(s.projectionPaused && s.routeHold.isHeld)
        assertEquals("nothing that brings the dash back", back, bringsBack(fake))
        assertEquals("the video was told to stop once and never to start", listOf(true), pauses.toList())
        assertFalse(logged().any { it.contains("rider's exit released") || it.contains("projection reopened") })
        // And it did not renew the clock: a guidance that is new still opens it.
        val inactiveAt = MonotonicClock.nowMs()
        s.clearNavInfo(inactiveAt)
        guide(s, inactiveAt + RouteHold.NEW_GUIDANCE_AFTER_MS)
        await("the flag and the card again") { bringsBack(fake) >= back + 2 }
        assertFalse(s.projectionPaused)
    }

    @Test
    fun `the dash's 0B 5 s after the exit reopens the projection, as it did, and 2 s after it does not`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        val exitedAt = MonotonicClock.nowMs()
        exit(s, fake)
        val flags = projecting(fake)
        assertFalse("2 s after the exit is still within the quiet time", s.dashAsksForNavigation(exitedAt + 2_000))
        assertTrue(s.projectionPaused)
        assertTrue(s.dashAsksForNavigation(exitedAt + 5_000))
        await("the flag again") { projecting(fake) > flags }
        assertFalse(s.projectionPaused)
        assertEquals(listOf(true, false), pauses.toList())
        assertTrue(logged().any { it.contains("rider's exit released: the dash asked to open the navigation") })
    }

    @Test
    fun `a new link's own 0B after the authentication changes nothing, neither a reopening nor any other action, and the press goes on to the joystick as the notice it is`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        // The worst case: the link before ended with the exit said, so the new link is the one that must not look as if the exit were still on.
        exit(s, fake)
        s.disconnect()
        val back = nextLink(s)
        val joystick = com.reau.app.aa.JoystickMap()
        val presses = java.util.concurrent.CopyOnWriteArrayList<com.reau.app.aa.JoystickMap.Press>()
        s.onButton = { presses += joystick.press(it, MonotonicClock.nowMs()) }
        await("the navigation on the new link") { navOn(back) >= 1 && projecting(back) >= 1 }
        assertFalse(s.projectionPaused)
        val ringBefore = s.ringVisible
        val ups = back.countOf(0x06, 0x80)
        back.pressButton(0x0B) // 1.8 s after the authentication, from the dash's own clock
        await("the dash's press answered") { back.countOf(0x06, 0x80) > ups }
        await("the press reached the joystick") { presses.isNotEmpty() }
        Thread.sleep(500)
        assertFalse("nothing is stopped, so nothing is reopened", s.dashAsksForNavigation())
        assertEquals("the video was told to stop once, at the exit, and never again", listOf(true), pauses.toList())
        assertFalse(logged().any { it.contains("rider's exit released") || it.contains("projection reopened") || it.contains("0B after the exit") })
        assertTrue("no key, no scroll, no volume, no call, no zoom, no swap to Android Auto or the phone: ${presses.map { it.sent }}", presses.all { it.sent.isEmpty() })
        assertTrue(presses.single().lines.toString(), presses.single().lines.any { "notice" in it })
        assertEquals("no ring change by it", ringBefore, s.ringVisible)
        assertEquals(DashState.STREAMING, s.state.value)
    }

    @Test
    fun `the 0x12 in the map mode with the projection on is the exit, as always`() {
        val (s, fake) = streaming()
        fake.pressButton(0x13) // a zoom: the dash is in its map mode
        fake.pressButton(0x12)
        await("the projection stopped") { s.projectionPaused }
        assertTrue(fake.received.any { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA })
        assertFalse(logged().any { it.contains("0x12 is not an exit") })
    }

    @Test
    fun `the 0x12 in the media mode is the dash's back and stops nothing, and the same 0x12 in the map mode again is the exit`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        val offs = fake.received.count { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA }
        val navOffs = fake.received.count { it.type == 0x06 && it.sub == 0x05 && value(it) == 0xAA }
        fake.pressButton(0x05) // the middle of the media mode: music
        fake.pressButton(0x12)
        await("the line") { logged().any { it.contains("dash's 0x12 is not an exit from the navigation (the dash is in its media mode): nothing stopped") } }
        Thread.sleep(300)
        assertFalse(s.projectionPaused)
        assertEquals("not a byte of the exit went", offs, fake.received.count { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA })
        assertEquals(navOffs, fake.received.count { it.type == 0x06 && it.sub == 0x05 && value(it) == 0xAA })
        assertTrue("the answer to the press went all the same", fake.received.count { it.type == 0x06 && it.sub == 0x80 && value(it) == 0x12 } >= 1)
        assertTrue("the video was not told to stop", pauses.isEmpty())
        // The back left the media mode: the next 0x12 is the exit's yes.
        fake.pressButton(0x12)
        await("the projection stopped") { s.projectionPaused }
    }

    @Test
    fun `the middle 0x18 takes the dash to the media mode and its 0x12 is no exit, and with the middle pressed again it is`() {
        val (s, fake) = streaming()
        fake.pressButton(0x18)
        fake.pressButton(0x12)
        await("the line") { logged().any { it.contains("(the dash is in its media mode)") } }
        assertFalse(s.projectionPaused)
        // The back left the media mode (the map mode now); the middle again goes to the media mode, and once more brings the map mode back.
        fake.pressButton(0x18)
        fake.pressButton(0x18)
        fake.pressButton(0x12)
        await("the exit, with the mode switched back") { s.projectionPaused }
    }

    @Test
    fun `a new link starts in the dash's map mode, so its 0x12 is the exit whatever mode the link before ended in`() {
        val (s, fake) = streaming()
        fake.pressButton(0x05) // the link ends with the dash in its media mode
        // The mode itself, not the answer on the wire: the answer leaves before the session notes the mode, so a disconnect after the answer alone could come first (the
        // mutation of this test lived through it once, on a loaded machine of the CI, 06/12/2026).
        await("the session in the dash's media mode") { s.testOnlyPanelInMedia() }
        s.disconnect()
        val back = nextLink(s)
        await("the navigation on the new link") { navOn(back) >= 1 }
        assertFalse("the new link starts in the map mode", s.testOnlyPanelInMedia())
        assertEquals(DashState.STREAMING, s.state.value)
        back.pressButton(0x12)
        await("the projection stopped on the new link") { s.projectionPaused }
        assertFalse(logged().any { it.contains("media mode") })
    }

    @Test
    fun `the 0x12 on the dash's analog screen stops nothing`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        val offs = fake.received.count { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA }
        fake.showScreen(0x55)
        await("the line of the screen") { logged().any { it.contains("dash screen: analog") } }
        fake.pressButton(0x12)
        await("the line") { logged().any { it.contains("(the dash shows its analog screen): nothing stopped") } }
        Thread.sleep(300)
        assertFalse(s.projectionPaused)
        assertEquals(offs, fake.received.count { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA })
        // Back on its digital screen the yes is the exit again.
        fake.showScreen(0xAA)
        await("the digital screen") { logged().any { it.contains("dash screen: digital") } }
        fake.pressButton(0x12)
        await("the projection stopped") { s.projectionPaused }
    }

    @Test
    fun `the 0x12 with the projection already stopped by the exit sends nothing and keeps the first exit's clock`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        val exitedAt = MonotonicClock.nowMs()
        exit(s, fake)
        val navOffs = fake.received.count { it.type == 0x06 && it.sub == 0x05 && value(it) == 0xAA }
        val projectionOffs = fake.received.count { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA }
        fake.pressButton(0x12)
        await("the line") { logged().any { it.contains("(the projection is already stopped by the exit): nothing stopped") } }
        Thread.sleep(300)
        assertEquals(navOffs, fake.received.count { it.type == 0x06 && it.sub == 0x05 && value(it) == 0xAA })
        assertEquals(projectionOffs, fake.received.count { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA })
        assertEquals("the video was told to stop once", listOf(true), pauses.toList())
        assertEquals("one exit line, not two", 1, logged().count { it.contains("exit navigation: projection stopped") })
        // The quiet time still counts from the first exit.
        assertTrue(s.dashAsksForNavigation(exitedAt + 3_000 + 1_000))
    }

    @Test
    fun `the 0x12 with the session not streaming stops nothing`() {
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        val loopback = java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 9)
        val sock = DashSocket(ctrlDest = loopback, rtpDest = loopback)
        try {
            val s = DashSession(scope).also { session = it } // idle: no link
            assertFalse(s.backFromDash(sock))
            assertFalse(s.projectionPaused)
            assertTrue(logged().any { it.contains("dash's 0x12 is not an exit from the navigation (the session is not streaming): nothing stopped") })
        } finally {
            sock.close()
        }
    }

    @Test
    fun `the 0x12 while the picture is being recovered stops nothing`() {
        val (s, fake) = streaming()
        guide(s)
        await("the route card") { navOn(fake) >= 2 }
        assertTrue(s.recoveryNavigationOff())
        fake.pressButton(0x12)
        await("the line") { logged().any { it.contains("(the picture is being recovered): nothing stopped") } }
        assertFalse(s.routeHold.isHeld)
        assertEquals(emptyList<Boolean>(), pauses.toList())
        s.recoveryEnd()
    }

    @Test
    fun `the lines are the ones the owner asked for`() {
        assertTrue(DashSession.exitLine(true).startsWith("exit navigation: projection stopped"))
        assertTrue(DashSession.REOPENED_LINE.startsWith("projection reopened by new guidance"))
        assertEquals("dash's own 0B after the exit ignored (1800 ms)", DashSession.dashOwnOpenIgnoredLine(1_800))
    }
}
