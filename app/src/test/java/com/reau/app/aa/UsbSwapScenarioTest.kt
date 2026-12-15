package com.reau.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The swap of the charger on the USB of the bike, as the ride of 28/11/2026 lived it (`ride-20261128-185040`: 18:52, 19:00 and 19:04), with the real classes the
 * receiver is made of and a made-up clock: the session that Android Auto closes 15 ms after the USB changed; the dial that now waits for the port to settle;
 * the silence that follows and the spacing of the dials; the rider asked to repair Android Auto by hand after two mutes; the charger coming back; and the
 * ordinary cases (Android Auto answering at once, a charger that the session survives, an ignition with no recent USB change).
 */
class UsbSwapScenarioTest {
    private var now = 1_000_000L
    private val usb = UsbSessionEnd({ now })
    private val streak = HandshakeStreak()
    private val said = mutableListOf<String>()
    private val repairs = mutableListOf<Boolean>()
    private val tracker = MuteTracker(usb)

    /** What the receiver does when a session ends: the wait before the next dial ([SessionEnd.settle], the repair, the pace of the slow path). */
    private fun ended(handshook: Boolean, kind: AaLinkState = AaLinkState.UNRESPONSIVE): Long {
        val drop = SessionEnd.settle(usb, streak, handshook, say = { said += it }, musicEnded = {})
        if (!handshook) tracker.muted()?.let { repairs += it }
        return drop?.waitAfterDropMs(1_000) ?: tracker.slowWaitMs(kind, 5_000)
    }

    private fun answered() {
        tracker.answered()?.let { repairs += it }
    }

    /** The gate before a dial; how long it held it back. */
    private fun gate(): Long = usb.awaitSettled({ now += it }, { said += it })

    /** A session that Android Auto answered, and then the USB changed: it ends [afterMs] later. */
    private fun answeredThenUsbEnd(afterMs: Long = 15): Long {
        answered()
        usb.changed()
        now += afterMs
        return ended(handshook = true)
    }

    @Test
    fun `the swap of 18 52, Android Auto answering after the wait, is back in seconds with no repair asked`() {
        val changedAt = now
        val wait = answeredThenUsbEnd()
        assertEquals("the rest of the 3 s, from the change", 2_985L, wait)
        now += wait
        assertEquals("the gate has nothing more to wait", 0L, gate())
        assertEquals("the dial goes out 3 s after the USB changed (0.4.0 dialled at 150 ms)", 3_000L, now - changedAt)
        answered()
        assertEquals(emptyList<Boolean>(), repairs)
        assertFalse(tracker.repairNeeded)
    }

    @Test
    fun `the swap of 18 52 with Android Auto mute, the rider is asked after the second mute and the dials are spaced from the third`() {
        answeredThenUsbEnd().also { now += it }
        // Mute 1 and 2 (10 s each on the socket): ordinary drops, one second apart; the second one asks.
        now += 10_000
        assertEquals(1_000L, ended(handshook = false))
        assertEquals("one mute is not enough", emptyList<Boolean>(), repairs)
        now += 1_000 + 10_000
        assertEquals(1_000L, ended(handshook = false))
        assertEquals("two in a row after the USB change", listOf(true), repairs)
        assertTrue(tracker.repairNeeded)
        // From the third on: 5, 10, 20, 30, 30 s with no socket open.
        val waits = (3..7).map {
            now += 1_000 + 10_000
            ended(handshook = false)
        }
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 30_000L, 30_000L), waits)
        assertEquals("asked once", listOf(true), repairs)
    }

    @Test
    fun `the charger coming back (19 02) hurries the dial but not past the settle, and the repair stays until Android Auto answers`() {
        answeredThenUsbEnd().also { now += it }
        repeat(5) {
            now += 11_000
            ended(handshook = false)
        }
        assertTrue(tracker.repairNeeded)
        // The long wait of 30 s: the USB changes in the middle of it (the charger is plugged again).
        now += 12_000
        usb.changed()
        // The wait is cut and the pace starts again; the dial is made only once the USB has been quiet for 3 s.
        tracker.hurry()
        now += 500
        assertEquals("2.5 s of the gate are left", 2_500L, gate())
        now += 10_000
        assertEquals("the next mute is the first of a new stretch: 5 s, not 30", 5_000L, ended(handshook = false))
        assertTrue("the request to repair did not go away with the dial", tracker.repairNeeded)
        // The rider stopped and started the server: Android Auto answers.
        answered()
        assertEquals(listOf(true, false), repairs)
        assertFalse(tracker.repairNeeded)
    }

    @Test
    fun `a change of the USB between two mutes starts the spacing again even if nothing cut the wait`() {
        answeredThenUsbEnd().also { now += it }
        repeat(5) {
            now += 11_000
            ended(handshook = false)
        }
        usb.changed()
        now += 11_000
        assertEquals(5_000L, ended(handshook = false))
    }

    @Test
    fun `plugged, unplugged and plugged again during the wait, the dial waits for the last one`() {
        val wait = answeredThenUsbEnd()
        now += 1_000
        usb.changed()
        now += wait - 1_000
        assertEquals("1.985 s of the 3 s counted from the second change had gone by", 1_015L, gate())
        assertEquals(0L, usb.settleLeftMs())
    }

    @Test
    fun `Android Auto answering at once after the swap is the common case, and costs the 3 s and nothing else`() {
        val wait = answeredThenUsbEnd()
        assertEquals(2_985L, wait)
        now += wait
        assertEquals(0L, gate())
        answered()
        assertEquals(emptyList<Boolean>(), repairs)
        assertEquals(0, streak.inARow)
    }

    @Test
    fun `a charger that the session survives asks nothing and waits for nothing`() {
        answered()
        // charger in (ac), out, in, out: SystemEvents does not count them as a change of the USB, and the session goes on.
        now += 15_000
        assertEquals(0L, gate())
        assertEquals(0, usb.changeCount)
    }

    @Test
    fun `an ignition with no recent change of the USB dials at once and a first mute is nothing to repair`() {
        usb.changed()
        now += 60 * 60_000L
        val fresh = MuteTracker(usb)
        assertEquals("the change was an hour ago", 0L, gate())
        assertFalse(fresh.fromUsb)
        assertNull(fresh.muted())
        assertNull("not from the USB: it never asks", fresh.muted())
        assertNull(fresh.muted())
        assertFalse(fresh.repairNeeded)
    }

    @Test
    fun `an ignition with the charger just in is a USB change, so the dial waits for it and two mutes ask`() {
        usb.changed()
        now += 900
        val fresh = MuteTracker(usb)
        assertTrue(fresh.fromUsb)
        assertEquals(2_100L, gate())
        assertNull(fresh.muted())
        assertEquals(true, fresh.muted())
    }

    @Test
    fun `the wait after the second mute while Android Auto may still be closing a stop of REau's own stays flat`() {
        usb.changed()
        repeat(6) { assertEquals(5_000L, tracker.slowWaitMs(AaLinkState.CLOSING_PREVIOUS, 5_000)) }
    }

    @Test
    fun `no wake for the first dial or the mute that a USB change explains, and a wake for the one nothing explains`() {
        val wakes = mutableListOf<String>()
        val endedAt = now
        usb.changed()
        val withUsb = AaWake(enabled = { true }, wake = { wakes += "wake"; true }, pause = {}, say = { said += it }, usbExplains = tracker::usbExplains)
        now += 20_000
        withUsb.dialing({ now }, { endedAt }) { }
        assertEquals("the change was at the end of the last session: no wake", emptyList<String>(), wakes)
        assertTrue(said.joinToString(), said.any { it == AaWake.NOT_WAKING_FOR_USB })
        // No USB change anywhere near the end: the wake of old, for Android frozen by its restricted battery.
        val quiet = MuteTracker(UsbSessionEnd({ now }))
        val old = AaWake(enabled = { true }, wake = { wakes += "wake"; true }, pause = {}, say = { said += it }, usbExplains = quiet::usbExplains)
        now += 60_000
        old.dialing({ now }, { endedAt }) { }
        assertEquals(listOf("wake"), wakes)
    }

    @Test
    fun `a USB change explains an end for the wake by either door, the change since the last answer or the change at the end of the session`() {
        val explains = MuteTracker(usb)
        assertFalse("no change at all", explains.usbExplains(null))
        answered()
        usb.changed()
        assertTrue("the mutes since the last answer are the USB's, whatever the end says", explains.usbExplains(null))
        // A tracker made long after: no origin since its start, but the change is at the end of the session it is asked about.
        val changedAt = now
        now += 600_000
        val late = MuteTracker(usb)
        assertFalse("no origin: the change is old", late.fromUsb)
        assertTrue("the end at the change", late.usbExplains(changedAt))
        assertTrue("the end 999 ms after the change", late.usbExplains(changedAt + 999))
        assertFalse("the end 1.001 s after the change: the change is not the reason", late.usbExplains(changedAt + 1_001))
        assertFalse("no end known", late.usbExplains(null))
    }
}

/** The wake of Android Auto held back for what the USB explains ([AaWake], 0.4.1), and kept for the rest. */
class AaWakeUsbTest {
    private val events = mutableListOf<String>()
    private var usbExplains = false
    private var now = 1_000_000L

    private fun wake() = AaWake(
        enabled = { true }, wake = { events += "wake"; true }, pause = { events += "pause $it" }, say = { events += "say: $it" },
        usbExplains = { usbExplains },
    )

    @Test
    fun `the first dial after an end that the USB explains is not preceded by the wake, though the window is open`() {
        usbExplains = true
        val gate = wake()
        gate.dialing({ now }, { now - 60_000 }) { events += "dial" }
        assertEquals(listOf("say: ${AaWake.NOT_WAKING_FOR_USB}", "dial"), events)
    }

    @Test
    fun `the mute that the USB explains does not wake, and does not use up the one wake of the projection`() {
        val gate = wake()
        gate.dialing({ now }, { null }) { }
        events.clear()
        usbExplains = true
        gate.muteNegotiation()
        gate.dialing({ now }, { now - 60_000 }) { events += "dial" }
        assertEquals(listOf("say: ${AaWake.NOT_WAKING_FOR_USB}", "dial"), events)
        // A later mute that nothing explains (Android froze Android Auto) still gets its wake.
        events.clear()
        usbExplains = false
        gate.muteNegotiation()
        gate.dialing({ now }, { now - 60_000 }) { events += "dial" }
        assertEquals(1, events.count { it == "wake" })
        assertEquals("dial", events.last())
    }

    @Test
    fun `with no USB behind it the wake is what it always was`() {
        val gate = wake()
        gate.dialing({ now }, { now - 60_000 }) { events += "dial" }
        assertEquals("wake", events[1])
        assertEquals("dial", events.last())
    }
}
