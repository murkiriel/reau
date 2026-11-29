package com.reau.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The dials of an Android Auto that accepts and answers nothing are spaced (ride of 28/11/2026: 16 dials in 3 min 53 s, each holding a socket that Android Auto
 * never frees): 5, 10, 20 and then 30 s, starting again at 5 s when the USB changes or the rider is back from Android Auto's settings.
 */
class DialPaceTest {
    private val pace = DialPace()

    @Test
    fun `the wait grows from 5 s to 10, 20 and then stays at 30`() {
        val waits = (1..7).map { pace.afterMute(usbChanges = 1) }
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 30_000L, 30_000L, 30_000L, 30_000L), waits)
        assertEquals(7, pace.mutes)
    }

    @Test
    fun `the cap is the one it is given, and the base`() {
        val slow = DialPace(baseMs = 2_000, capMs = 7_000)
        assertEquals(listOf(2_000L, 4_000L, 7_000L, 7_000L), (1..4).map { slow.afterMute(0) })
    }

    @Test
    fun `a change of the USB between two mutes starts the spacing again`() {
        repeat(4) { pace.afterMute(usbChanges = 1) }
        assertEquals("the USB changed once more: the first dial of a new stretch", 5_000L, pace.afterMute(usbChanges = 2))
        assertEquals(10_000L, pace.afterMute(usbChanges = 2))
    }

    @Test
    fun `the rider back from Android Auto's settings starts it again`() {
        repeat(5) { pace.afterMute(usbChanges = 1) }
        pace.hurry()
        assertEquals(0, pace.mutes)
        assertEquals(5_000L, pace.afterMute(usbChanges = 1))
    }

    @Test
    fun `an answered handshake ends the stretch`() {
        repeat(3) { pace.afterMute(usbChanges = 0) }
        pace.answered()
        assertEquals(5_000L, pace.afterMute(usbChanges = 0))
    }

    @Test
    fun `the wait of any mute number is the same as the sequence`() {
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 30_000L), (1..4).map { pace.waitFor(it) })
        assertEquals("a huge count does not overflow the shift", 30_000L, pace.waitFor(10_000))
    }
}

/** Where a mute comes from, for the measures that only a USB change calls for ([UsbOrigin]). */
class UsbOriginTest {
    private var now = 1_000_000L
    private val usb = UsbSessionEnd({ now })

    @Test
    fun `no change of the USB, no origin`() {
        assertFalse(UsbOrigin(usb).fromUsb)
    }

    @Test
    fun `a change just before the receiver was made (an ignition) is the origin until Android Auto answers`() {
        usb.changed()
        now += 2_000
        val origin = UsbOrigin(usb)
        assertTrue(origin.fromUsb)
        origin.answered()
        assertFalse("the answer ends it", origin.fromUsb)
    }

    @Test
    fun `a change from long before is not the origin`() {
        usb.changed()
        now += UsbOrigin.WINDOW_MS + 1
        assertFalse(UsbOrigin(usb).fromUsb)
    }

    @Test
    fun `a change after the last answer is the origin of what follows`() {
        val origin = UsbOrigin(usb)
        origin.answered()
        assertFalse(origin.fromUsb)
        usb.changed()
        assertTrue(origin.fromUsb)
    }

    @Test
    fun `the edge of the window counts`() {
        usb.changed()
        now += UsbOrigin.WINDOW_MS
        assertTrue(UsbOrigin(usb).fromUsb)
    }
}

/** When the rider is asked to repair Android Auto by hand ([GuidedRepair]). */
class GuidedRepairTest {
    private val repair = GuidedRepair()

    @Test
    fun `the second mute in a row after a USB change asks, the first does not`() {
        assertNull(repair.mute(fromUsb = true))
        assertFalse(repair.needed)
        assertEquals(true, repair.mute(fromUsb = true))
        assertTrue(repair.needed)
        assertNull("said once", repair.mute(fromUsb = true))
    }

    @Test
    fun `mutes that no USB change explains never ask`() {
        repeat(6) { assertNull(repair.mute(fromUsb = false)) }
        assertFalse(repair.needed)
    }

    @Test
    fun `a mute with another origin in the middle starts the count again`() {
        assertNull(repair.mute(true))
        assertNull(repair.mute(false))
        assertNull("the count was one again", repair.mute(true))
        assertEquals(true, repair.mute(true))
    }

    @Test
    fun `an answer, or a port that refuses, takes the request back`() {
        repair.mute(true)
        repair.mute(true)
        assertEquals(false, repair.clear())
        assertFalse(repair.needed)
        assertNull("nothing to take back", repair.clear())
        assertNull("and the count is gone", repair.mute(true))
    }
}

/** The receiver is made of these pieces and calls them where the ride of 28/11/2026 needs them (the text of its source, as the other wiring tests do). */
class DialPaceIsWiredTest {
    private val source = java.io.File("src/main/java/com/reau/app/aa/AaReceiver.kt").readText()

    @Test
    fun `no dial before the USB has settled, and a change of the USB cuts the wait between dials`() {
        val loop = source.substringAfter("private fun loop(mine: Int)").substringBefore("/** One dialled connection")
        val gate = source.substringAfter("private fun settledForDial(mine: Int)").substringBefore("/** One dialled connection")
        assertTrue(gate, "if (callIn == null) waitedForUsbMs = usb.awaitSettled({ Thread.sleep(it) }, ::logReceiver)" in gate)
        assertTrue("the gate comes before the dial, in the loop's own condition", loop.indexOf("settledForDial(mine)") in 0 until loop.indexOf("waking.dialing("))
        assertTrue(loop, "usb.listen(onUsbChange)" in loop && "usb.unlisten(onUsbChange)" in loop)
        assertTrue(loop, "val onUsbChange: () -> Unit = { poke.release() }" in loop)
    }

    @Test
    fun `the wake is held back for what the USB explains, and the pace and the repair are the tracker's`() {
        assertTrue(source, "usbExplains = mutes::usbExplains" in source)
        assertTrue(source, "private val mutes = MuteTracker(usb, timing.unresponsiveRedialMs, timing.unresponsiveCapMs)" in source)
        val serve = source.substringAfter("private fun serve(").substringBefore("/** The rider is asked for the repair")
        assertTrue(serve, "repairChanged(mutes.muted())" in serve)
        val after = source.substringAfter("private fun afterSession(").substringBefore("/** Waits [ms] between dials")
        assertTrue(after, "mutes.slowWaitMs(kind, timing.unresponsiveRedialMs)" in after)
        assertTrue(after, "if (pause(wait))" in after && "mutes.hurry()" in after)
        val run = source.substringAfter("private fun runSession(").substringBefore("/** The new session after a USB end")
        assertTrue(run, "repairChanged(mutes.answered())" in run)
        assertTrue(run, "DialLog.answered(dials," in run)
        assertTrue("the repair goes to whoever listens", "onRepair?.invoke(changed)" in source)
        val next = source.substringAfter("private fun nextSocket(").substringBefore("private fun acceptCall")
        assertTrue(next, "repairChanged(mutes.refused())" in next)
    }

    @Test
    fun `the log says each dial and its answer`() {
        assertTrue(source, "AaLog.i(DialLog.accepted(dials, usb.sinceLastChangeMs(), waitedForUsbMs," in source)
        assertTrue(source, "DialLog.mute(dials, heldMs, unanswered.inARow, mutes.fromUsb," in source)
    }
}
