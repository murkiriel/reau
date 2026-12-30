package com.reau.app.dash

import com.reau.app.aa.AaScreen
import com.reau.app.dash.protocol.DashCommands
import com.reau.app.data.RideDiagnostics
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * While the dash shows its analog screen (its `09 07` = 55, measured in the dash's behaviour) the maneuver ring is always on the glass, in every build, whatever the rider's
 * "Anel de manobras" switch, the joystick and the screen of Android Auto say: that screen has no video and the ring is the only guide. With the dash digital again (`09 07` = AA), or
 * its connection begun over or ended, the rider's choice rules as before. The change goes to the dash at once (the card and the nav packet), to the ride log and to the debug text.
 * A dash that never says its screen behaves as it always did.
 */
class DashSessionAnalogRingTest {
    @get:Rule val phonePorts = PhonePortsRule()

    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private var fakeDash: FakeDashPeer? = null
    private val socket = DashSocket()

    @After
    fun tearDown() {
        session?.disconnect()
        scope.cancel()
        fakeDash?.close()
        RideDiagnostics.testOnlyReset()
    }

    private fun tlv(type: Int, sub: Int, value: ByteArray) =
        byteArrayOf(type.toByte(), sub.toByte(), ((value.size shr 8) and 0xFF).toByte(), (value.size and 0xFF).toByte()) + value

    private fun packet(vararg tlvs: ByteArray): ByteArray = byteArrayOf(0x00, 0x00, 0x00, tlvs.size.toByte(), 0x00, 0x00, 0x00, 0x00) + tlvs.reduce { a, b -> a + b }

    private fun screen(value: Int) = packet(tlv(0x09, 0x07, byteArrayOf(value.toByte())))
    private val analog = screen(0x55)
    private val digital = screen(0xAA)

    /** A session with the rider's switch [on], its ride log in a file and the debug text's notes. */
    private fun open(on: Boolean): Triple<DashSession, File, MutableList<String>> {
        val file = tmp.newFile("ride-analog-ring.log")
        RideDiagnostics.testOnlySetFile(file)
        val s = DashSession(scope).also { session = it }
        s.maneuverCircleEnabled = on
        val notes = mutableListOf<String>()
        s.onRingChange = { notes += it }
        return Triple(s, file, notes)
    }

    private fun lines(file: File): List<String> {
        RideDiagnostics.logAndWait("ui", "end")
        return file.readLines().filter { "ring shown for the analog dash" in it || "ring back to the rider's choice" in it }
    }

    /** The glyph (05 02) of the route card now. */
    private fun glyph(s: DashSession): Int = glyphOf(s.routeCardNow())

    private fun glyphOf(pkt: ByteArray): Int {
        var i = 17
        while (i + 4 <= pkt.size) {
            val len = ((pkt[i + 2].toInt() and 0xFF) shl 8) or (pkt[i + 3].toInt() and 0xFF)
            if ((pkt[i].toInt() and 0xFF) == 5 && (pkt[i + 1].toInt() and 0xFF) == 0x02) return pkt[i + 4].toInt() and 0xFF
            i += 4 + len
        }
        error("no glyph in the packet")
    }

    private val hidden = DashCommands.NAV_MANEUVER_NONE

    private fun guide(s: DashSession) = s.updateNavInfo(0x14, 80, DashCommands.NAV_UNIT_METERS, 32, DashCommands.NAV_UNIT_KM_TENTHS)

    @Test
    fun `with the switch off the analog screen shows the ring and the card carries it, the digital one hides it again`() {
        val (s, file, notes) = open(on = false)
        assertEquals("nothing is known of the screen: hidden, as ever", hidden, glyph(s))
        assertFalse(s.ringVisible)
        s.dispatchIncoming(analog, socket)
        assertTrue(s.ringVisible)
        assertEquals("the pin with no route", 0x3C, glyph(s))
        guide(s)
        assertEquals("the maneuver while guiding", 0x14, glyph(s))
        assertEquals("and the nav packet carries it too", 0x14, glyphOf(s.navPacketNow()!!))
        s.dispatchIncoming(digital, socket)
        assertFalse(s.ringVisible)
        assertEquals(hidden, glyph(s))
        assertEquals(hidden, glyphOf(s.navPacketNow()!!))
        assertEquals(listOf("maneuver ring shown: dash analog", "maneuver ring hidden: dash digital"), notes)
        val said = lines(file)
        assertEquals(said.toString(), 2, said.size)
        assertTrue(said[0], said[0].endsWith("ring shown for the analog dash"))
        assertTrue(said[1], said[1].endsWith("ring back to the rider's choice (digital dash)"))
    }

    @Test
    fun `the change of the ring is told once, and the same screen again changes nothing`() {
        val (s, file, notes) = open(on = false)
        s.dispatchIncoming(analog, socket)
        s.dispatchIncoming(analog, socket)
        assertEquals(1, notes.size)
        assertEquals(1, lines(file).size)
        assertFalse("the ring is as it was: nothing to tell", s.ringAfterPanelScreen(s.ringVisible))
        assertTrue("it was hidden before", s.ringAfterPanelScreen(false))
    }

    @Test
    fun `with the switch on the screens change nothing, not the ring, not the log and not the debug text`() {
        val (s, file, notes) = open(on = true)
        assertTrue(s.ringVisible)
        s.dispatchIncoming(analog, socket)
        assertTrue(s.ringVisible)
        assertEquals(0x3C, glyph(s))
        s.dispatchIncoming(digital, socket)
        assertTrue(s.ringVisible)
        assertEquals(0x3C, glyph(s))
        assertEquals(emptyList<String>(), notes)
        assertEquals(emptyList<String>(), lines(file))
    }

    @Test
    fun `a new connection or the end of the session gives the ring back to the rider's choice`() {
        val (s, _, notes) = open(on = false)
        s.dispatchIncoming(analog, socket)
        assertTrue(s.ringVisible)
        s.beginAuthState(null)
        assertFalse("nothing is known of the new connection's screen", s.ringVisible)
        assertEquals(hidden, glyph(s))
        s.dispatchIncoming(analog, socket)
        assertTrue("the new connection says analog again", s.ringVisible)
        s.disconnect()
        assertFalse(s.ringVisible)
        assertEquals("only the two analog screens are told; the reset is no change to tell, the new connection builds its own cards", 2, notes.size)
    }

    @Test
    fun `a dash that says no screen, or a value that is neither 55 nor AA, behaves as today`() {
        val (s, file, notes) = open(on = false)
        s.dispatchIncoming(screen(0x12), socket)
        s.dispatchIncoming(packet(tlv(0x09, 0x07, byteArrayOf(0x55, 0x55))), socket)
        s.dispatchIncoming(packet(tlv(0x0C, 0x07, byteArrayOf(0x55))), socket)
        assertFalse(s.ringVisible)
        assertEquals(hidden, glyph(s))
        assertEquals(emptyList<String>(), notes)
        assertEquals(emptyList<String>(), lines(file))
    }

    @Test
    fun `analog with a call and the Android Auto menu keeps the ring all along, and the digital screen then follows the menu and the call`() {
        val (s, _, _) = open(on = false)
        s.dispatchIncoming(analog, socket)
        s.ringFollowsScreen(AaScreen.MENU)
        assertTrue("the menu hides it for the rider's choice, not for the analog dash", s.ringVisible)
        s.showCaller("Ana")
        assertTrue(s.ringVisible)
        s.clearCaller()
        assertTrue("the call is over: still analog", s.ringVisible)
        assertEquals(0x3C, glyph(s))
        s.showCaller("Ana", inCall = true)
        s.dispatchIncoming(digital, socket)
        assertTrue("digital again, the call still goes on", s.ringVisible)
        s.clearCaller()
        assertFalse("digital, the menu and no call: the rider's choice", s.ringVisible)
    }

    @Test
    fun `the joystick and the screen go on moving the rider's choice while the dash is analog, and it rules again with the digital screen`() {
        val (s, _, _) = open(on = false)
        s.dispatchIncoming(analog, socket)
        s.ringAfterPress(0x13) // a map mode press: the rider's choice becomes shown
        s.dispatchIncoming(digital, socket)
        assertTrue("shown by the joystick before and during the analog screen", s.ringVisible)
        s.dispatchIncoming(analog, socket)
        s.ringAfterPress(0x05) // a media mode press: hidden
        assertTrue("analog: shown whatever the press says", s.ringVisible)
        s.dispatchIncoming(digital, socket)
        assertFalse("the last press hid it", s.ringVisible)
        s.dispatchIncoming(analog, socket)
        s.ringAfterScreen(AaScreen.NAV) // Waze or Google Maps shows it
        s.dispatchIncoming(digital, socket)
        assertTrue(s.ringVisible)
    }

    @Test
    fun `the switch turned off or on while the dash is analog changes nothing on the glass until the digital screen`() {
        val (s, _, _) = open(on = true)
        s.dispatchIncoming(analog, socket)
        s.maneuverCircleEnabled = false
        assertTrue(s.ringVisible)
        s.dispatchIncoming(digital, socket)
        assertFalse("off: hidden until a press", s.ringVisible)
        s.dispatchIncoming(analog, socket)
        s.maneuverCircleEnabled = true
        s.dispatchIncoming(digital, socket)
        assertTrue(s.ringVisible)
    }

    @Test
    fun `a failure of the owner of the video does not leave the dash without the ring`() {
        val (s, _, notes) = open(on = false)
        s.onPanelScreen = { error("no owner") }
        s.dispatchIncoming(analog, socket)
        assertTrue(s.ringVisible)
        assertEquals(listOf("maneuver ring shown: dash analog"), notes)
    }

    // ── on the wire ───────────────────────────────────────────────────────────────────────────────────────────────

    private fun await(what: String, timeoutMs: Long = 8_000, until: () -> Boolean) {
        val end = System.nanoTime() + timeoutMs * 1_000_000L
        while (!until()) {
            assertTrue("timed out waiting for $what (state ${session?.state?.value})", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    /** A streaming session whose 1 Hz loops are a minute apart: what reaches the dash after their first pass is what the session sent at once. */
    private fun streaming(on: Boolean, loopMs: Long = 60_000L): Pair<DashSession, FakeDashPeer> {
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val s = DashSession(
            scope, socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest) },
            timing = DashSession.Timing(routeCardMs = loopMs, reaffirmMs = 1L), // the flag goes at every lap (4 Hz): it is the test's clock
        ).also { session = it }
        s.maneuverCircleEnabled = on
        s.connect("DashFake")
        await("the session to be ready") { s.state.value == DashState.READY || s.state.value == DashState.ERROR }
        assertEquals(DashState.READY, s.state.value)
        s.startStreaming()
        fake.ackIdrFrame()
        await("the dash's ack") { s.firstFrameConfirmed }
        await("the loops' first card") { glyphs(fake).isNotEmpty() }
        val flags = fake.countOf(0x05, 0x56)
        await("the flag three times") { fake.countOf(0x05, 0x56) >= flags + 3 }
        return s to fake
    }

    private fun glyphs(fake: FakeDashPeer) = fake.received.filter { it.type == 0x05 && it.sub == 0x02 }.map { it.value.single().toInt() and 0xFF }

    @Test
    fun `the dash going analog sends the card and the nav packet with the ring at once, and going digital hides it at once`() {
        val (s, fake) = streaming(on = false)
        guide(s)
        val flags = fake.countOf(0x05, 0x56)
        await("the flag three times") { fake.countOf(0x05, 0x56) >= flags + 3 }
        val before = glyphs(fake).size
        s.dispatchIncoming(analog, socket)
        await("the card and the packet with the maneuver") { glyphs(fake).size >= before + 2 }
        assertEquals("both carry the maneuver, with no loop's turn between", listOf(0x14, 0x14), glyphs(fake).drop(before).take(2))
        val mid = glyphs(fake).size
        s.dispatchIncoming(digital, socket)
        await("the card and the packet hidden again") { glyphs(fake).size >= mid + 2 }
        assertEquals(listOf(hidden, hidden), glyphs(fake).drop(mid).take(2))
    }

    @Test
    fun `with the switch on the dash's screen sends nothing more`() {
        val (s, fake) = streaming(on = true)
        guide(s)
        val flags = fake.countOf(0x05, 0x56)
        await("the flag three times") { fake.countOf(0x05, 0x56) >= flags + 3 }
        val before = glyphs(fake).size
        s.dispatchIncoming(analog, socket)
        s.dispatchIncoming(digital, socket)
        val after = fake.countOf(0x05, 0x56)
        await("the flag three times again") { fake.countOf(0x05, 0x56) >= after + 3 }
        assertEquals(before, glyphs(fake).size)
    }

    @Test
    fun `the maneuvers keep going to the dash while it is analog, with the switch off and no video made`() {
        val (s, fake) = streaming(on = false, loopMs = 1_000L)
        s.dispatchIncoming(analog, socket)
        s.updateNavInfo(0x15, 300, DashCommands.NAV_UNIT_METERS, 32, DashCommands.NAV_UNIT_KM_TENTHS)
        await("the right turn on the dash's card and packet") { glyphs(fake).count { it == 0x15 } >= 2 }
        s.updateNavInfo(0x14, 120, DashCommands.NAV_UNIT_METERS, 32, DashCommands.NAV_UNIT_KM_TENTHS)
        await("the next maneuver, no picture ever sent") { glyphs(fake).count { it == 0x14 } >= 2 }
        assertEquals("no video frame was made for this dash", 0, fake.rtpBytesReceived.get())
        assertTrue("never the hidden ring while the dash is analog and guiding", glyphs(fake).dropWhile { it != 0x15 }.none { it == hidden })
    }
}
