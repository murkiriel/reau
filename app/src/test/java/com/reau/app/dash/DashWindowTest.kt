package com.reau.app.dash

import com.reau.app.service.DashLink
import com.reau.app.service.Headline
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.service.ProjectionEvent
import com.reau.app.service.ProjectionMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/**
 * Android 10 to 12 skip the "Connect to device" window only for a request that names the access point's address too, and each request made
 * with no dash about leaves a window over whatever the rider is doing. The rules of [DashWindow], with a fake clock and a fake scan; every
 * name and address is made up.
 */
class DashWindowTest {
    private val nowUs = 1_000_000_000L

    private fun us(ageMs: Long) = nowUs - ageMs * 1_000

    private fun ap(address: String = "02:00:00:00:00:01", level: Int = -50, ageMs: Long = 1_000) = ApSeen(address, level, us(ageMs))

    private fun seen(name: String, ageMs: Long) = ScanSeen(name, -50, 2437, us(ageMs))

    @Test
    fun `Android 10 to 12 only`() {
        for (sdk in 29..32) assertTrue("$sdk", DashWindow.applies(sdk))
        for (sdk in 33..36) assertFalse("$sdk", DashWindow.applies(sdk))
    }

    @Test
    fun `the address asked for is the strongest of a fresh scan`() {
        val list = listOf(ap("02:00:00:00:00:01", -70), ap("02:00:00:00:00:02", -40), ap("02:00:00:00:00:03", -30, ageMs = 61_000))
        assertEquals("02:00:00:00:00:02", DashWindow.address(list, nowUs))
        assertEquals("02:00:00:00:00:01", DashWindow.address(listOf(ap(ageMs = 60_000)), nowUs))
        assertNull(DashWindow.address(listOf(ap(ageMs = 60_001)), nowUs))
        assertNull(DashWindow.address(listOf(ApSeen("02:00:00:00:00:01", -40, 0L), ApSeen("02:00:00:00:00:01", -40, nowUs + 1)), nowUs))
        assertNull(DashWindow.address(listOf(ap("")), nowUs))
        assertNull(DashWindow.address(emptyList(), nowUs))
    }

    @Test
    fun `the scan says there, not there, or nothing`() {
        fun presence(list: List<ScanSeen>?) = DashWindow.presence(list, "RE_TEST", false, nowUs)
        assertEquals(true, presence(listOf(seen("RE_TEST", 5_000))))
        assertEquals(false, presence(listOf(seen("Other", 5_000))))
        assertEquals("the dash's entry is old", false, presence(listOf(seen("RE_TEST", 61_000), seen("Other", 5_000))))
        assertEquals("a list 3 minutes old is still recent", false, presence(listOf(seen("Other", 180_000))))
        assertNull("the phone has not scanned", presence(listOf(seen("Other", 181_000))))
        assertNull(presence(emptyList()))
        assertNull(presence(null))
    }

    @Suppress("LongParameterList")
    private fun end(
        tookMs: Long = 5_000, timeoutMs: Int = 30_000, heard: Boolean = true, first: Boolean = false, begun: Long = 0,
        screenOn: Boolean = true, locked: Boolean = false,
    ) = DashWindow.end(tookMs, timeoutMs, heard, first, begun, screenOn, locked)

    @Test
    fun `an early end with no join on an unlocked screen is the window closed, a whole wait is the window unanswered`() {
        assertEquals(WindowEnd.DISMISSED, end())
        assertEquals(WindowEnd.DISMISSED, end(tookMs = 1_500))
        assertEquals(WindowEnd.DISMISSED, end(tookMs = 28_999))
        assertEquals(WindowEnd.UNANSWERED, end(tookMs = 29_000))
        assertEquals("a first approval needs no memory of joins", WindowEnd.DISMISSED, end(heard = false, first = true))
    }

    @Test
    fun `a refusal of the dash's, a screen nobody sees and a phone that hears no join say nothing of the window`() {
        assertNull(end(tookMs = 1_499))
        assertNull(end(begun = 1))
        assertNull(end(screenOn = false))
        assertNull(end(locked = true))
        assertNull(end(heard = false))
    }

    private var clock = 0L
    private val gate = WindowGate { clock }

    @Test
    fun `no request while the dash is not in the scan, and one as soon as it is`() {
        assertEquals(WindowHold.DASH_AWAY, gate.holds(false))
        assertNull(gate.holds(true))
        assertNull("a scan that says nothing holds nothing", gate.holds(null))
    }

    @Test
    fun `a closed window is respected, longer each time`() {
        for (wait in listOf(60_000L, 120_000L, 300_000L, 300_000L)) {
            assertEquals(wait, gate.ended(WindowEnd.DISMISSED))
            clock += wait - 1
            assertEquals(WindowHold.CANCELLED, gate.holds(true))
            assertEquals(WindowHold.CANCELLED, gate.holds(null))
            clock += 1
            assertNull(gate.holds(true))
        }
    }

    @Test
    fun `an unanswered window is spaced, longer each time`() {
        for (wait in listOf(30_000L, 60_000L, 120_000L, 120_000L)) {
            assertEquals(wait, gate.ended(WindowEnd.UNANSWERED))
            assertEquals(WindowHold.UNANSWERED, gate.holds(true))
            clock += wait
        }
    }

    @Test
    fun `the dash leaving the scan ends the wait and starts the count over`() {
        gate.ended(WindowEnd.DISMISSED)
        gate.ended(WindowEnd.DISMISSED)
        assertEquals(WindowHold.DASH_AWAY, gate.holds(false))
        assertNull(gate.holds(true))
        assertEquals(60_000L, gate.ended(WindowEnd.DISMISSED))
    }

    private val pin = AccessPointPin()

    private fun choose(begun: Boolean = false, prefix: Boolean = false, list: List<ApSeen> = listOf(ap())) =
        pin.choose(prefix, { list }, nowUs, begun)

    @Test
    fun `a request that named the address and got nothing is followed by one by the name`() {
        assertEquals("02:00:00:00:00:01", choose())
        assertNull(choose())
        assertEquals("and the address again after it", "02:00:00:00:00:01", choose())
    }

    @Test
    fun `the address is kept while the phone does try to join, three requests at most`() {
        assertEquals("02:00:00:00:00:01", choose())
        assertEquals("02:00:00:00:00:01", choose(begun = true))
        assertEquals("02:00:00:00:00:01", choose(begun = true))
        assertNull(choose(begun = true))
    }

    @Test
    fun `an answered request starts over, a prefix never names an address and a new address is taken at once`() {
        choose()
        pin.answered()
        assertEquals("02:00:00:00:00:09", choose(list = listOf(ap("02:00:00:00:00:09"))))
        assertNull(AccessPointPin().choose(true, { error("not read") }, nowUs, false))
        assertNull(AccessPointPin().choose(false, { listOf(ap(ageMs = 90_000)) }, nowUs, false))
    }

    @Test
    fun `the address of the request out is outdated only when a fresh scan shows another and not it`() {
        assertFalse("nothing named", pin.outdated(listOf(ap()), nowUs))
        choose()
        assertFalse(pin.outdated(listOf(ap()), nowUs))
        assertFalse("an empty scan says nothing", pin.outdated(emptyList(), nowUs))
        assertFalse("both are there", pin.outdated(listOf(ap(), ap("02:00:00:00:00:02", -20)), nowUs))
        assertTrue(pin.outdated(listOf(ap("02:00:00:00:00:02")), nowUs))
        assertTrue(pin.outdated(listOf(ap(ageMs = 61_000), ap("02:00:00:00:00:02")), nowUs))
    }

    @Test
    fun `a notice is told only when it changes`() {
        val heard = mutableListOf<Boolean>()
        val told = Told(false)
        told.tell(true)
        told.listener = { heard += it }
        told.tell(true)
        told.tell(false)
        told.tell(false)
        assertEquals(listOf(false), heard)
    }

    @Test
    fun `an address of its own is an IPv4 that the phone did not make up`() {
        fun has(vararg a: String) = DashWindow.hasLocalAddress(a.map { InetAddress.getByName(it) })
        assertTrue(has("fe80::1", "192.168.1.20"))
        assertFalse(has())
        assertFalse(has("fe80::1", "2001:db8::1"))
        assertFalse(has("169.254.3.4"))
        assertFalse(has("127.0.0.1"))
        assertFalse(has("0.0.0.0"))
    }

    @Test
    fun `the lines say how the request went and whether the window was skipped, with no name nor address`() {
        assertEquals("request #3 goes by name and access point address, waiting 10000 ms", DashWindowLines.request(3, true, 10_000))
        assertEquals("request #3 goes by name alone, waiting 10000 ms", DashWindowLines.request(3, false, 10_000))
        assertTrue(DashWindowLines.joined(1, true, 4_000, 900).endsWith("began 900 ms into it: Android's window was skipped"))
        assertTrue(DashWindowLines.joined(1, true, 9_000, 3_000).endsWith("Android's window was likely shown"))
        assertTrue(DashWindowLines.joined(1, false, 9_000, 900).endsWith("Android's window was likely shown"))
        assertTrue(DashWindowLines.joined(1, true, 4_000, null).endsWith("nothing says whether Android's window was shown"))
        assertTrue(DashWindowLines.ended(2, WindowEnd.DISMISSED, 5_000, 60_000).contains("taken as closed; no new request for 60 s"))
        assertTrue(DashWindowLines.ended(2, WindowEnd.UNANSWERED, 30_000, 30_000).contains("taken as left unanswered"))
        assertEquals("not asking Android for the dash's network: the dash is not in the Wi-Fi scan", DashWindowLines.held(WindowHold.DASH_AWAY))
    }

    @Test
    fun `the last join begun is timed from the request, also after the list is cleared`() {
        var now = 100L
        val joins = JoinTries { now }
        assertNull(joins.beganAfter(0))
        now = 500
        joins.state("ASSOCIATING")
        joins.state("COMPLETED")
        assertEquals(400L, joins.beganAfter(100))
        assertNull("begun before the request", joins.beganAfter(501))
    }

    @Test
    fun `a longer wait keeps the reconnection under way for as long`() {
        fun under(sinceMs: Long, timeoutMs: Int) =
            reconnectUnderWay(true, true, WifiConnStatus.REQUESTING, sinceMs, 4_000, timeoutMs)
        assertFalse(under(17_000, RECONNECT_TIMEOUT))
        assertTrue(under(36_000, 30_000))
        assertFalse(under(36_001, 30_000))
    }

    private val running = Projection(phase = Phase.RUNNING, dash = DashLink.DROPPED, dashWasReady = true)

    private fun step(state: Projection, event: ProjectionEvent) = ProjectionMachine.step(state, event).state

    @Test
    fun `the screen says to tap Connect while the window may be up, also in the middle of a ride`() {
        assertEquals(Headline.DASH_LOST, running.headline)
        val up = step(running, ProjectionEvent.DashWindow(true))
        assertEquals(Headline.DASH_JOIN_ASK, up.headline)
        assertEquals(Headline.DASH_JOIN_ASK, up.copy(dash = DashLink.CONNECTING).headline)
        assertEquals(Headline.DASH_LOST, step(up, ProjectionEvent.DashWindow(false)).headline)
        assertFalse(step(Projection(), ProjectionEvent.DashWindow(true)).dashWindowUp)
    }

    @Test
    fun `the name of a dash that went away is kept while the projection runs`() {
        val away = step(running, ProjectionEvent.DashAway("RE_**"))
        assertEquals("RE_**", away.dashAwayName)
        assertNull(step(away, ProjectionEvent.DashAway(null)).dashAwayName)
        assertNull(step(Projection(), ProjectionEvent.DashAway("RE_**")).dashAwayName)
    }
}
