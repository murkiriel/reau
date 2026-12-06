package com.reau.app.service

import com.reau.app.dash.PanelScreen
import com.reau.app.dash.PanelScreenWatch
import com.reau.app.stream.RtpOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The video to the dash while it shows its analog screen ([AnalogHold], in every build and with no switch): the loop is stopped and Android Auto's focus taken away, and when the dash is digital
 * again the focus comes back and a NEW stream starts, whose first frame is a keyframe with its parameter sets. The phone is a fake that keeps the real [RtpOutput] of each stream (a
 * stream's output lets nothing through before a keyframe), so what reaches the dash can be read.
 */
class AnalogHoldTest {
    private val lines = mutableListOf<String>()
    private var changed = 0

    private fun hold() = AnalogHold({ lines += it }, { changed++ })

    private val config = byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0xC0.toByte(), 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22)
    private val idr = byteArrayOf(0, 0, 0, 1, 0x65, 0x33, 0x34)
    private val pFrame = byteArrayOf(0, 0, 0, 1, 0x41, 0x01)

    /** The phone: a dash socket that keeps what goes out (with the time), the video loop of the moment and Android Auto's focus. */
    private inner class Phone : AnalogHold.Actuator {
        var now = 0L
        val sent = mutableListOf<Pair<Long, Int>>() // (time, NAL header of the first byte of the packet's payload)
        val focus = mutableListOf<Boolean>()
        var starts = 0
        var stops = 0
        var mayStart = true
        var onStart: () -> Unit = {}
        private var encoder: Any? = null
        private var stream: RtpOutput? = null

        override fun setFocusHeld(held: Boolean) { focus += held }
        override fun videoRunning() = stream != null
        override fun videoMayStart() = mayStart
        override fun stopLoop() {
            stops++
            stream = null
            encoder = null
        }

        override fun startLoop() {
            starts++
            val e = Any()
            encoder = e
            stream = RtpOutput { sent += now to (it[12].toInt() and 0xFF) }.also { it.switchTo(e) }
            onStart()
        }

        /** What the encoder of the running stream hands over at [at]: its configuration first, then the frames (the first of a new encoder is a keyframe; [orphan] puts a P-frame before it). */
        fun encoderOutputs(at: Long, key: Boolean, orphan: Boolean = false) {
            now = at
            val out = stream ?: return
            val e = checkNotNull(encoder)
            if (orphan) out.onEncoded(e, pFrame, isKey = false, ptsMs = at)
            if (key) {
                out.onEncoded(e, config, isKey = false, ptsMs = at)
                out.onEncoded(e, idr, isKey = true, ptsMs = at)
            } else {
                out.onEncoded(e, pFrame, isKey = false, ptsMs = at)
            }
        }
    }

    private fun at(h: Int, m: Int, s: Int, ms: Int) = (((h * 60L + m) * 60 + s) * 1000) + ms

    @Test
    fun `the real ride, digital then analog at 20 57 09 then digital at 21 10 31, sends no frame in between and the first one on the way back is a keyframe`() {
        val hold = hold()
        val phone = Phone()
        val watch = PanelScreenWatch()
        fun reading(value: Int, t: Long) {
            watch.onReading(value, t)?.screen?.let { hold.onScreen(it); hold.reconcile(phone) }
        }
        // The stream was running as a digital one since the start of the ride.
        phone.startLoop()
        reading(0xAA, at(20, 48, 59, 0))
        phone.encoderOutputs(at(20, 49, 0, 0), key = true)
        var t = at(20, 49, 0, 167)
        while (t < at(20, 57, 9, 386)) {
            phone.encoderOutputs(t, key = false)
            t += 167
        }
        val before = phone.sent.size
        assertTrue(before > 2_000)

        reading(0x55, at(20, 57, 9, 386))
        assertTrue(hold.holding)
        assertEquals("the focus is taken away once", listOf(true), phone.focus)
        assertEquals("the loop is stopped once", 1, phone.stops)
        // 13 minutes of analog: the encoder (if it were running) would hand over a frame every 167 ms.
        t = at(20, 57, 9, 553)
        while (t < at(21, 10, 31, 765)) {
            phone.encoderOutputs(t, key = false)
            t += 167
        }
        assertEquals("not one frame went out in the 13 minutes of the analog screen", before, phone.sent.size)

        reading(0xAA, at(21, 10, 31, 765))
        assertFalse(hold.holding)
        assertEquals("the focus came back", listOf(true, false), phone.focus)
        assertEquals("a new stream was started, the only one", 2, phone.starts)
        // The encoder of the new stream: a leftover frame (a P-frame) before its first keyframe never reaches the dash.
        phone.encoderOutputs(at(21, 10, 31, 900), key = true, orphan = true)
        phone.encoderOutputs(at(21, 10, 32, 67), key = false)
        val after = phone.sent.drop(before)
        assertEquals("the first thing that goes out is the parameter sets with the keyframe, then the P-frame", listOf(0x67, 0x41), after.map { it.second })
        assertEquals(at(21, 10, 31, 900), after.first().first)
        assertTrue(lines.toString(), lines.any { it.startsWith("analog screen (the dash is analog (no video))") })
        assertTrue(lines.toString(), lines.any { it.startsWith("video back (the dash is digital (video))") })
    }

    @Test
    fun `a connection that opens already analog does not start the video, and waits for the digital one`() {
        val hold = hold()
        val phone = Phone().also { it.mayStart = false }
        // The block of the connection said analog before the stream was up (the state is not streaming yet).
        hold.onScreen(PanelScreen.ANALOG)
        hold.reconcile(phone)
        assertEquals(listOf(true), phone.focus)
        // The stream is up: the starter of the video asks first.
        phone.mayStart = true
        assertFalse("the starter does not build a loop for an analog dash", hold.videoWanted())
        assertEquals(0, phone.starts)
        hold.reconcile(phone)
        assertEquals("a look with nothing to change changes nothing", 0, phone.starts)
        hold.onScreen(PanelScreen.DIGITAL)
        hold.reconcile(phone)
        assertEquals("the dash turns digital: one new stream", 1, phone.starts)
        phone.encoderOutputs(10L, key = true)
        assertEquals(listOf(0x67), phone.sent.map { it.second })
        assertEquals(listOf(true, false), phone.focus)
    }

    @Test
    fun `the quick 55, AA, 55 in under a second ends where the last word says, and no frame goes out that is not the start of a stream`() {
        val hold = hold()
        val phone = Phone()
        phone.startLoop()
        phone.encoderOutputs(0L, key = true)
        val sentBefore = phone.sent.size
        // Each change looked at as it comes.
        hold.onScreen(PanelScreen.ANALOG); hold.reconcile(phone)
        hold.onScreen(PanelScreen.DIGITAL); hold.reconcile(phone)
        phone.encoderOutputs(400L, key = false, orphan = true)
        hold.onScreen(PanelScreen.ANALOG); hold.reconcile(phone)
        phone.encoderOutputs(700L, key = false)
        assertTrue(hold.holding)
        assertEquals("no loop runs at the end", false, phone.videoRunning())
        assertEquals(listOf(true, false, true), phone.focus)
        // The stream built in the middle never sent a P-frame first: whatever it sent starts with its parameter sets, and the leftover P-frame was held back.
        val between = phone.sent.drop(sentBefore)
        assertTrue(between.toString(), between.isEmpty())
        // Then the dash turns digital for good.
        hold.onScreen(PanelScreen.DIGITAL); hold.reconcile(phone)
        phone.encoderOutputs(900L, key = true, orphan = true)
        phone.encoderOutputs(1_067L, key = false)
        assertEquals(listOf(0x67, 0x41), phone.sent.drop(sentBefore).map { it.second })
    }

    @Test
    fun `the quick 55, AA, 55 looked at only once at the end holds, and 55, AA looked at once disturbs nothing`() {
        val phone = Phone().also { it.startLoop() }
        val hold = hold()
        hold.onScreen(PanelScreen.ANALOG)
        hold.onScreen(PanelScreen.DIGITAL)
        hold.onScreen(PanelScreen.ANALOG)
        hold.reconcile(phone)
        assertEquals(listOf(true), phone.focus)
        assertEquals(1, phone.stops)

        val other = Phone().also { it.startLoop() }
        val second = hold()
        second.onScreen(PanelScreen.ANALOG)
        second.onScreen(PanelScreen.DIGITAL)
        second.reconcile(other)
        assertEquals("the dash is back before anyone looked: the loop was never stopped", 0, other.stops)
        assertEquals("nor the focus touched", emptyList<Boolean>(), other.focus)
        assertEquals(1, other.starts)
    }

    @Test
    fun `a stream built while the dash went analog again is stopped at once`() {
        val hold = hold()
        val phone = Phone()
        phone.startLoop()
        hold.onScreen(PanelScreen.ANALOG); hold.reconcile(phone)
        hold.onScreen(PanelScreen.DIGITAL)
        // The new stream is being built when the dash says analog again.
        phone.onStart = { hold.onScreen(PanelScreen.ANALOG); phone.onStart = {} }
        hold.reconcile(phone)
        assertFalse("nothing runs: the new stream was stopped as soon as it was built", phone.videoRunning())
        assertTrue(hold.holding)
        assertEquals("the focus ended away", true, phone.focus.last())
        phone.encoderOutputs(100L, key = true)
        assertTrue("and nothing goes out", phone.sent.isEmpty())
    }

    @Test
    fun `the same word said again changes nothing, with no second line, no second wake of the reconcile, the focus not taken again and the video not started again`() {
        val hold = hold()
        val phone = Phone()
        // Digital while nothing is held: no change at all.
        hold.onScreen(PanelScreen.DIGITAL)
        hold.onScreen(PanelScreen.DIGITAL)
        assertEquals("digital with nothing held says nothing", 0, changed)
        assertTrue(lines.isEmpty())
        // The loop is running; the dash goes analog, said three times in a row.
        phone.startLoop()
        val starts = phone.starts
        repeat(3) { hold.onScreen(PanelScreen.ANALOG); hold.reconcile(phone) }
        assertEquals("one line for the one change", 1, lines.size)
        assertTrue(lines.single().startsWith("analog screen"))
        assertEquals("the reconcile is asked for once", 1, changed)
        assertEquals("the focus is taken once", listOf(true), phone.focus)
        assertEquals("the loop is stopped once", 1, phone.stops)
        // Back to digital, said three times in a row.
        repeat(3) { hold.onScreen(PanelScreen.DIGITAL); hold.reconcile(phone) }
        assertEquals("one more line, for the one change back", 2, lines.size)
        assertTrue(lines.last().startsWith("video back"))
        assertEquals(2, changed)
        assertEquals("the focus is given back once", listOf(true, false), phone.focus)
        assertEquals("a new stream, once", starts + 1, phone.starts)
        // And digital once more with nothing held says nothing.
        hold.onScreen(PanelScreen.DIGITAL)
        hold.reconcile(phone)
        assertEquals(2, lines.size)
        assertEquals(2, changed)
        assertEquals(starts + 1, phone.starts)
    }

    @Test
    fun `a dash that sends no 09 07 is never held`() {
        val hold = hold()
        val phone = Phone()
        assertTrue(hold.videoWanted())
        hold.reconcile(phone)
        assertEquals(0, phone.starts + phone.stops)
        assertTrue(phone.focus.isEmpty())
        assertFalse(hold.holding)
        assertEquals(0, changed)
    }

    @Test
    fun `the analog screen is told, and is none without a 09 07 or once the connection begins over`() {
        assertFalse("no 09 07 yet", hold().analogScreen)
        val hold = hold()
        hold.onScreen(PanelScreen.ANALOG)
        assertTrue(hold.analogScreen && hold.holding)
        hold.onScreen(PanelScreen.DIGITAL)
        assertFalse(hold.analogScreen)
        hold.onScreen(PanelScreen.ANALOG)
        hold.onScreen(null)
        assertFalse("a connection that begins over knows nothing of the dash", hold.analogScreen)
    }

    @Test
    fun `a connection that begins over lets everything go`() {
        val hold = hold()
        val phone = Phone().also { it.startLoop() }
        hold.onScreen(PanelScreen.ANALOG); hold.reconcile(phone)
        hold.onScreen(null)
        hold.reconcile(phone)
        assertFalse(hold.holding)
        assertEquals(listOf(true, false), phone.focus)
        assertTrue("the new connection's stream is started if it may", phone.videoRunning())
        assertTrue(lines.toString(), lines.last().contains("the dash's connection began over"))
    }

    @Test
    fun `no switch and no kind of build decides it, the hold is made with the log and the signal alone`() {
        // 01/12/2026: the owner validated it on the rides of 29 and 30/11 (11 returns to the digital screen, the picture back in 0.15 to 0.35 s each time).
        val source = java.io.File("src/main/java/com/reau/app/service/AnalogHold.kt").readText()
        assertFalse("debugBuild" in source || "switchOn" in source || "BuildConfig" in source)
        val hold = hold()
        val phone = Phone().also { it.startLoop() }
        hold.onScreen(PanelScreen.ANALOG); hold.reconcile(phone)
        assertTrue(hold.holding)
        assertEquals(1, phone.stops)
        assertEquals(listOf(true), phone.focus)
    }

    @Test
    fun `the loop that the rider's exit holds is not started by the end of the analog screen`() {
        val hold = hold()
        val phone = Phone().also { it.startLoop() }
        hold.onScreen(PanelScreen.ANALOG); hold.reconcile(phone)
        phone.mayStart = false // the rider left the navigation on the dash meanwhile
        hold.onScreen(PanelScreen.DIGITAL); hold.reconcile(phone)
        assertEquals("the focus is back, the video waits for the new guidance", listOf(true, false), phone.focus)
        assertEquals(1, phone.starts)
        assertNull(phone.sent.firstOrNull())
    }
}
