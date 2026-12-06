package com.reau.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android Auto closes its sessions at every change of the USB (ride of 11/11/2026: the end came 15 to 50 ms after the `usb` line).
 * Such an end is said in the log, and the first dial after it waits for the port to settle (3 s from the change: 0.4.1, since the dial at 150 ms of the
 * ride of 28/11/2026 found Android Auto still tearing the session down and left it mute); any other end waits as before. The clock is a counter.
 */
class UsbSessionEndTest {
    private var now = 10_000L
    private val usb = UsbSessionEnd({ now })

    @Test
    fun `an end 47 ms after a USB change is said and the next dial waits for the rest of the 3 s`() {
        usb.changed()
        now += 47
        val ending = usb.explain()
        assertEquals(
            "AaReceiver: the Android Auto session ended 47 ms after the USB changed (Android Auto closes its sessions on every USB change)",
            ending.line,
        )
        assertEquals(2_953L, ending.waitAfterDropMs(1_000))
    }

    @Test
    fun `with no recent USB change the end is not said and the wait is the normal one`() {
        val none = usb.explain()
        assertNull(none.line)
        assertEquals(1_000L, none.waitAfterDropMs(1_000))
        usb.changed()
        now += 1_500
        val late = usb.explain()
        assertNull("the change was 1.5 s ago", late.line)
        assertEquals(1_000L, late.waitAfterDropMs(1_000))
    }

    @Test
    fun `the window is a second, edge included`() {
        usb.changed()
        now += UsbSessionEnd.WINDOW_MS
        assertEquals(2_000L, usb.explain().waitAfterDropMs(1_000))
        usb.changed()
        now += UsbSessionEnd.WINDOW_MS + 1
        assertEquals(1_000L, usb.explain().waitAfterDropMs(1_000))
    }

    @Test
    fun `one change explains one end, not the next`() {
        usb.changed()
        now += 20
        assertEquals(2_980L, usb.explain().waitAfterDropMs(1_000))
        now += 100
        val second = usb.explain()
        assertNull(second.line)
        assertEquals(1_000L, second.waitAfterDropMs(1_000))
    }

    @Test
    fun `a later change counts from its own instant`() {
        usb.changed()
        now += 900
        usb.changed()
        now += 900
        val ending = usb.explain()
        assertEquals(900L, ending.sinceMs)
    }

    @Test
    fun `a clock that went back does not make an end a USB one`() {
        usb.changed()
        now -= 5
        assertNull(usb.explain().line)
    }

    @Test
    fun `the end after a USB change is written to the log, and the pause before the next dial is the rest of the 3 s`() {
        val said = mutableListOf<String>()
        val slept = mutableListOf<Long>()
        usb.changed()
        now += 15
        usb.noteEnd { said += it }.pauseAfterDrop(1_000) { slept += it }
        assertEquals(listOf(UsbSessionEnd.line(15)), said)
        assertEquals("the dial waits for the port to settle", listOf(2_985L), slept)
    }

    @Test
    fun `any other end writes nothing and pauses the second it always paused`() {
        val said = mutableListOf<String>()
        val slept = mutableListOf<Long>()
        usb.noteEnd { said += it }.pauseAfterDrop(1_000) { slept += it }
        assertEquals(emptyList<String>(), said)
        assertEquals(listOf(1_000L), slept)
    }

    @Test
    fun `a wait of none, asked for an end that no USB change explains, does not call the sleep at all`() {
        val slept = mutableListOf<Long>()
        usb.noteEnd { }.pauseAfterDrop(0) { slept += it }
        assertEquals(emptyList<Long>(), slept)
    }

    @Test
    fun `after the settled dial the pace is the usual one`() {
        val slept = mutableListOf<Long>()
        usb.changed()
        now += 30
        usb.noteEnd { }.pauseAfterDrop(1_000) { slept += it }
        // The next end, a moment later and with no new USB change, waits as always.
        now += 300
        usb.noteEnd { }.pauseAfterDrop(1_000) { slept += it }
        assertEquals(listOf(2_970L, 1_000L), slept)
    }

    // ── the settle gate (0.4.1): no dial before the USB has been quiet for 3 s ──

    private val said = mutableListOf<String>()
    private val slept = mutableListOf<Long>()

    /** A sleep that lets the clock run, and what a test does while it sleeps ([during]). */
    private fun sleeping(during: (Long) -> Unit = {}): (Long) -> Unit = { ms ->
        slept += ms
        now += ms
        during(ms)
    }

    @Test
    fun `with no change of the USB there is nothing to wait for, and nothing is said`() {
        assertEquals(0L, usb.awaitSettled(sleeping(), { said += it }))
        assertEquals(emptyList<Long>(), slept)
        assertEquals(emptyList<String>(), said)
        assertEquals(0L, usb.settleLeftMs())
    }

    @Test
    fun `a change 400 ms ago is waited for 2 6 s more, and the dial is said to go out after it`() {
        usb.changed()
        now += 400
        assertEquals(2_600L, usb.settleLeftMs())
        assertEquals(2_600L, usb.awaitSettled(sleeping(), { said += it }))
        assertEquals(listOf(2_600L), slept)
        assertEquals(
            listOf(UsbSessionEnd.settlingLine(400, 2_600), UsbSessionEnd.settledLine(2_600)),
            said,
        )
        assertEquals("AaReceiver: the USB changed 400 ms ago: no dial until it has been quiet for 3000 ms (2600 ms to go)", said[0])
        assertEquals("AaReceiver: the USB has settled after a wait of 2600 ms: dialling now", said[1])
        assertEquals("quiet now", 0L, usb.settleLeftMs())
    }

    @Test
    fun `the 3 s are counted from the change to the dial, so the end after a change and the gate do not add up`() {
        usb.changed()
        now += 15
        val ending = usb.explain()
        assertEquals(2_985L, ending.waitAfterDropMs(1_000))
        now += 2_985
        assertEquals("the pause of the end was the whole wait", 0L, usb.awaitSettled(sleeping(), { said += it }))
    }

    @Test
    fun `a second change during the wait, plugged then unplugged then plugged again, starts the count over`() {
        usb.changed()
        now += 500
        // 1.0 s into the wait the cable is pulled and put back: the 3 s begin again from there.
        var first = true
        val waited = usb.awaitSettled(
            { ms ->
                slept += ms
                if (first) {
                    first = false
                    now += 1_000
                    usb.changed()
                    now += ms - 1_000
                } else {
                    now += ms
                }
            },
            { said += it },
        )
        assertEquals("2.5 s, then the 3 s counted from the second change, 1.5 s of which had gone by", listOf(2_500L, 1_500L), slept)
        assertEquals(4_000L, waited)
        assertTrue(said.toString(), said.any { it == UsbSessionEnd.restartLine(1_500) })
        assertEquals(UsbSessionEnd.settledLine(4_000), said.last())
    }

    @Test
    fun `a USB that never stops changing is not waited for past 30 s`() {
        usb.changed()
        val waited = usb.awaitSettled(sleeping { usb.changed() }, { said += it })
        assertTrue("waited $waited", waited in UsbSessionEnd.MAX_SETTLE_WAIT_MS until UsbSessionEnd.MAX_SETTLE_WAIT_MS + UsbSessionEnd.SETTLE_MS)
        assertEquals(UsbSessionEnd.giveUpLine(waited), said.last())
        assertTrue("dialled anyway, and not called settled", said.none { it == UsbSessionEnd.settledLine(waited) })
    }

    @Test
    fun `a clock that went back is no wait`() {
        usb.changed()
        now -= 5
        assertEquals(0L, usb.settleLeftMs())
        assertNull(usb.sinceLastChangeMs())
    }

    @Test
    fun `the count of changes and the time since the last one are kept for what follows`() {
        assertEquals(0, usb.changeCount)
        assertNull(usb.sinceLastChangeMs())
        usb.changed()
        now += 70
        usb.changed()
        now += 30
        assertEquals(2, usb.changeCount)
        assertEquals(30L, usb.sinceLastChangeMs())
        assertTrue(usb.changedSince(now - 30))
        assertFalse(usb.changedSince(now - 29))
    }

    @Test
    fun `whoever listens is told at each change, until it stops`() {
        var told = 0
        val listener = { told++; Unit }
        usb.listen(listener)
        usb.changed()
        usb.changed()
        usb.unlisten(listener)
        usb.changed()
        assertEquals(2, told)
    }

    @Test
    fun `a charger that the session survives (ac) makes no change, so no dial has anything to wait for`() {
        // ride-20261121-120900: the session lived through two ac plugs and two unplugs; SystemEvents counts only the USB data link and a charger plugged as USB.
        assertEquals(0L, usb.awaitSettled(sleeping(), { said += it }))
        assertEquals(0, usb.changeCount)
    }
}
