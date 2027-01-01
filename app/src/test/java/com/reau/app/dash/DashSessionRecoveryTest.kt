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
import org.junit.Rule
import org.junit.Test

/**
 * What the dash session does for "Recover the dash's picture" ([PanelRecovery]), on the wire: the same commands "Exit navigation" and the entry into the navigation send
 * (06 05 = 0xAA, 05 56 = 0xAA, 05 56 = 0x55, 06 05 = 0x55, the route card with the live maneuver), and while the projection is off nothing that would bring the dash back goes, though
 * Android Auto goes on with its guidance. A real [DashSession] streaming to [FakeDashPeer] over the loopback, as [DashSessionExitNavigationTest] does.
 */
class DashSessionRecoveryTest {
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

    /** [timing]: the reinforcement of every 2 s says the flag and the card again by itself, which would hide a recovery that forgets to say them (the 2z and 2A mutations survived now and then). */
    private fun streaming(timing: DashSession.Timing = DashSession.Timing()): Pair<DashSession, FakeDashPeer> {
        ImageGap.clock.forget()
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val s = DashSession(
            scope, socketFactory = { DashSocket(null, ctrlDest = fakeDash!!.ctrlDest, rtpDest = fakeDash!!.rtpDest) }, timing = timing,
        ).also { session = it }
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

    private fun guide(s: DashSession) = s.updateNavInfo(0x14, 80, DashCommands.NAV_UNIT_METERS, 32, DashCommands.NAV_UNIT_KM_TENTHS)

    private fun value(tlv: com.reau.app.dash.protocol.Tlv) = tlv.value.singleOrNull()?.toInt()?.and(0xFF)

    private fun flagOn(fake: FakeDashPeer) = fake.received.count { it.type == 0x05 && it.sub == 0x56 && value(it) == 0x55 }
    private fun flagOff(fake: FakeDashPeer) = fake.received.count { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA }
    private fun latchOff(fake: FakeDashPeer) = fake.received.count { it.type == 0x06 && it.sub == 0x05 && value(it) == 0xAA }
    private fun latchOn(fake: FakeDashPeer) = fake.received.count { it.type == 0x06 && it.sub == 0x05 && value(it) == 0x55 }

    /** Everything that would bring the dash back to the projection: the flag, the cards' and the packets' 06 05 = 0x55, a maneuver. */
    private fun bringsBack(fake: FakeDashPeer) = flagOn(fake) + latchOn(fake) + fake.countOf(0x05, 0x02)

    @Test
    fun `projection off sends 05 56 AA and holds the flag, the card and the nav packet until projection on, though Android Auto goes on`() {
        val (s, fake) = streaming()
        guide(s)
        await("the flag and the card") { flagOn(fake) >= 2 && latchOn(fake) >= 2 }
        assertTrue(s.recoveryReady())
        assertTrue(s.recoveryNavigating())
        val off = flagOff(fake)
        val latchOffs = latchOff(fake)
        assertTrue("the navigation latch off was sent", s.recoveryNavigationOff())
        assertTrue("projection off was sent", s.recoveryProjectionOff())
        await("05 56 AA and 06 05 AA on the wire") { flagOff(fake) == off + 1 && latchOff(fake) == latchOffs + 1 }
        val back = bringsBack(fake)
        val until = System.nanoTime() + 2_200_000_000L
        while (System.nanoTime() < until) {
            guide(s)
            Thread.sleep(50)
        }
        assertEquals("nothing that brings the dash back while the projection is off", back, bringsBack(fake))
        assertFalse("it is not the rider's exit: the session is not paused", s.projectionPaused)
        assertTrue("projection on was sent", s.recoveryProjectionOn())
        await("05 56 55 on the wire") { flagOn(fake) > 0 && bringsBack(fake) > back }
        assertTrue(s.recoveryRouteCard())
        assertTrue(s.recoveryNavigationOn())
        await("the card with the live maneuver") { fake.received.any { it.type == 0x05 && it.sub == 0x02 && value(it) == 0x14 } }
        // The hold is over: the periodic card and packet go again by themselves.
        val latch = latchOn(fake)
        await("the periodic card after projection on") { latchOn(fake) >= latch + 2 }
    }

    @Test
    fun `while the projection is off neither a frame on its way out nor the card of a press of the joystick goes`() {
        val (s, fake) = streaming()
        s.maneuverCircleEnabled = false // a press of the joystick changes the ring, and its answer carries the route card
        guide(s)
        await("the flag and the card") { flagOn(fake) >= 1 && latchOn(fake) >= 1 }
        // A single NAL unit of a P-frame, as the loop hands it.
        val frame = ByteArray(40).also { it[0] = 0x80.toByte(); it[1] = 96; it[12] = 0x41 }
        s.sendRtp(frame)
        await("video before the recovery") { fake.rtpBytesReceived.get() > 0 }
        assertTrue(s.recoveryNavigationOff())
        assertTrue(s.recoveryProjectionOff())
        Thread.sleep(300)
        val back = bringsBack(fake)
        val video = fake.rtpBytesReceived.get()
        val answers = fake.countOf(0x06, 0x80)
        // A side of the map mode shows the ring, a press of the media mode hides it: each changes the ring.
        for (code in listOf(0x14, 0x05, 0x14)) fake.pressButton(code)
        await("the three answers") { fake.countOf(0x06, 0x80) >= answers + 3 }
        repeat(10) {
            s.sendRtp(frame)
            Thread.sleep(50)
        }
        assertEquals("no card brings the dash back", back, bringsBack(fake))
        assertEquals("not one byte of video", video, fake.rtpBytesReceived.get())
        assertTrue(s.recoveryProjectionOn())
        s.sendRtp(frame)
        await("video after the recovery") { fake.rtpBytesReceived.get() > video }
    }

    @Test
    fun `the order on the wire is 06 05 AA, then 05 56 AA, then 05 56 55, then 06 05 55, then the card with the live maneuver`() {
        val (s, fake) = streaming()
        guide(s)
        await("the flag and the card, said once") { flagOn(fake) >= 1 && latchOn(fake) >= 1 }
        // With send-on-change the dash is not told again what it already has: the recovery makes it forget, so each step really goes.
        val start = fake.received.size
        assertTrue(s.recoveryNavigationOff())
        assertTrue(s.recoveryProjectionOff())
        assertTrue(s.recoveryProjectionOn())
        assertTrue(s.recoveryNavigationOn())
        assertTrue(s.recoveryRouteCard())
        // The periodic loops keep running meanwhile: a card of theirs sent before the recovery began can reach the fake dash after [start] was taken (and before the recovery's first command), which
        // made the first 06 05 = 0x55 come before the 06 05 = 0xAA (loaded machine, 2 of 6 runs). The order is the recovery's own: from its first command on, which is the latch off.
        fun mine() = fake.received.drop(start).dropWhile { !(it.type == 0x06 && it.sub == 0x05 && value(it) == 0xAA) }
        await("the five steps, up to the card with the live maneuver") {
            val tail = mine()
            tail.any { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA } && tail.any { it.type == 0x05 && it.sub == 0x56 && value(it) == 0x55 } &&
                tail.count { it.type == 0x06 && it.sub == 0x05 && value(it) == 0x55 } >= 1 && tail.any { it.type == 0x05 && it.sub == 0x02 && value(it) == 0x14 }
        }
        val tail = mine()
        val latchOff = 0
        val off = tail.indexOfFirst { it.type == 0x05 && it.sub == 0x56 && value(it) == 0xAA }
        val on = tail.indexOfFirst { it.type == 0x05 && it.sub == 0x56 && value(it) == 0x55 }
        val latch = tail.indexOfFirst { it.type == 0x06 && it.sub == 0x05 && value(it) == 0x55 }
        // The recovery's own card is the first route card after its latch: it must carry the live maneuver (a periodic card that comes later with it would hide a card sent from the template).
        val maneuver = if (latch < 0) -1 else tail.withIndex().drop(latch + 1).firstOrNull { (_, m) -> m.type == 0x05 && m.sub == 0x02 }?.index ?: -1
        assertTrue("latch off, projection off, projection on, the latch, the card: $latchOff, $off, $on, $latch, $maneuver", latchOff in 0 until off && off < on && on < latch && latch < maneuver)
        assertEquals("the recovery's card carries the live maneuver", 0x14, value(tail[maneuver]))
    }

    @Test
    fun `with no navigation the session says so, and with no link it is not ready, and the rider's exit does not refuse it`() {
        val (s, fake) = streaming()
        assertFalse("no guidance", s.recoveryNavigating())
        assertTrue(s.recoveryReady())
        guide(s)
        await("the card") { latchOn(fake) >= 2 }
        fake.pressButton(0x12)
        await("the rider's exit holds the projection") { s.projectionPaused }
        assertTrue("the rider's exit no longer refuses the recovery", s.recoveryReady())
        assertFalse("but its first step does not run over a held projection", s.recoveryNavigationOff())
        assertFalse(s.recoveryProjectionOff())
        val fresh = DashSession(scope)
        assertFalse("no link", fresh.recoveryReady())
        assertFalse(fresh.recoveryProjectionOff())
        assertFalse(fresh.recoveryNavigationOff())
        assertFalse(fresh.recoveryProjectionOn())
        assertFalse(fresh.recoveryNavigationOn())
        assertFalse(fresh.recoveryRouteCard())
    }

    @Test
    fun `the recovery after the rider's exit ends the hold and brings the flag, the card and the packet back, with the line in the log`() {
        val logFile = java.nio.file.Files.createTempFile("recovery-release", ".log").toFile()
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        try {
            val (s, fake) = streaming()
            guide(s)
            await("the flag and the card") { flagOn(fake) >= 2 && latchOn(fake) >= 2 }
            assertFalse("nothing held: the normal sequence runs", s.recoveryReleaseExit())
            val told = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
            s.onProjectionPaused = { told += it }
            fake.pressButton(0x12)
            await("the rider's exit holds the projection") { s.projectionPaused }
            // The hold is on while the exit's commands are still being sent; the video is told to stop after them, on the dash's thread. The release must come after that (a loaded machine
            // released first and the list had only the release: 1 of 20 runs).
            await("the video told to stop at the exit") { told.contains(true) }
            val back = bringsBack(fake)
            assertTrue(s.recoveryReleaseExit())
            assertFalse(s.projectionPaused)
            await("the flag, the card and the packet again") { bringsBack(fake) >= back + 3 }
            assertEquals("the video was told to stop at the exit and to open again, as a new stream, at the release", listOf(true, false), told.toList())
            assertFalse("it ends once", s.recoveryReleaseExit())
            com.reau.app.data.RideDiagnostics.logAndWait("end", "marker", timeoutMs = 10_000)
            assertTrue(logFile.readLines().any { it.contains("rider's exit released: recovery button") })
        } finally {
            com.reau.app.data.RideDiagnostics.testOnlyReset()
            logFile.delete()
        }
    }

    @Test
    fun `with the rider's exit holding the projection none of the recovery's steps sends anything`() {
        val (s, fake) = streaming()
        guide(s)
        await("the flag and the card") { flagOn(fake) >= 2 && latchOn(fake) >= 2 }
        // The link's own start already said 05 56 = 0xAA and 06 05 = 0xAA once (before the projection began): the exit's two are the ones after these (waiting for "at least one" was met by the start's, and the
        // exit's own arrived after the count was taken: 3 of 20 runs on a loaded machine).
        val offsBefore = flagOff(fake)
        val latchOffsBefore = latchOff(fake)
        // The exit comes a moment before the recovery's first step (the press that read the dash as ready and then the exit): the exit's hold is on.
        fake.pressButton(0x12)
        await("the rider's exit holds the projection") { s.projectionPaused }
        assertTrue(s.recoveryExitHeld())
        // The hold is on while its two commands are still being sent, inside the hold's send lock (a reader of the hold does not wait for the send). A send that asks the hold
        // for its turn takes that same lock: it comes back, and refused (held), only after the exit's send has returned; so the commands have left the session. What is left
        // to wait for is their arrival at the fake dash, the await below.
        var ran = false
        assertFalse("refused: the exit holds the projection", s.routeHold.sendUnlessExitHeld { ran = true; true })
        assertFalse("and what it was asked to send did not run", ran)
        await("the exit's own AA on the wire, both of its commands") { flagOff(fake) > offsBefore && latchOff(fake) > latchOffsBefore }
        val offs = flagOff(fake)
        val latchOffs = latchOff(fake)
        val back = bringsBack(fake)
        assertFalse("the first step is not sent over the exit", s.recoveryNavigationOff())
        assertFalse(s.recoveryProjectionOff())
        assertFalse("projection on is not sent over the exit", s.recoveryProjectionOn())
        assertFalse("the latch is not sent over the exit", s.recoveryNavigationOn())
        assertFalse("the card is not sent over the exit", s.recoveryRouteCard())
        s.recoveryEnd()
        Thread.sleep(400)
        assertEquals("not a 05 56 AA more", offs, flagOff(fake))
        assertEquals("not a 06 05 AA more", latchOffs, latchOff(fake))
        assertEquals("nothing that brings the dash back to the navigation", back, bringsBack(fake))
    }

    @Test
    fun `projection on and the route card go at once even when the dash already has what they say`() {
        // No reinforcement: with it the flag and the card go again every 2 s whatever the recovery does, and the awaits below would pass on its word.
        val (s, fake) = streaming(timing = DashSession.Timing(reaffirmMs = 0L))
        guide(s)
        // And the session holds both as sent: the fake counts them a moment before that is written down, and in that gap they would go with nothing forgotten.
        await("the flag and the card, said once") {
            flagOn(fake) >= 1 && latchOn(fake) >= 1 && s.change.holds(SendOnChange.PROJECTION) && s.change.holds(SendOnChange.ROUTE_CARD)
        }
        // With send-on-change the same flag and the same card are not said again: these two are, whatever the dash had.
        val flags = flagOn(fake)
        assertTrue("projection on goes though the dash has it", s.recoveryProjectionOn())
        await("05 56 55 again") { flagOn(fake) > flags }
        val latches = latchOn(fake)
        assertTrue("the route card goes though the dash has it", s.recoveryRouteCard())
        await("the card again") { latchOn(fake) > latches }
    }

    @Test
    fun `the route card goes after the periodic one has said the same`() {
        val (s, fake) = streaming()
        guide(s)
        await("the flag and the card, said once") { flagOn(fake) >= 1 && latchOn(fake) >= 1 }
        assertTrue(s.recoveryNavigationOff())
        assertTrue(s.recoveryProjectionOff())
        assertTrue(s.recoveryProjectionOn())
        // The hold is over: the periodic loops say the flag and the card again, and the dash has them. The recovery's own card still goes.
        val latches = latchOn(fake)
        // The wire count is not enough: the fake counts the card on its own thread before the sender's thread has written "sent" in [SendOnChange], and in that gap the
        // recovery's card would go for want of anything to remember (it made the 2A mutation survive now and then). The session must hold the card as sent.
        await("the periodic card after projection on") { latchOn(fake) > latches && s.change.holds(SendOnChange.ROUTE_CARD) }
        val before = latchOn(fake)
        assertTrue(s.recoveryRouteCard())
        await("the recovery's card") { latchOn(fake) > before }
    }
}
