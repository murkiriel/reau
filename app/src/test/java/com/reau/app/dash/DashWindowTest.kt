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
 * When Android 10 to 12 are asked for the dash's network and for how long: each request made with no dash about leaves a window over whatever the
 * rider is doing. The rules of [DashWindow], [WindowGate] and [WindowTurn], with a fake clock and a fake scan; every name and address is made up.
 */
class DashWindowTest {
    private val nowUs = 10_000_000_000L

    private fun us(ageMs: Long) = nowUs - ageMs * 1_000

    private fun ap(address: String = DASH, level: Int = -50, ageMs: Long = 1_000) = ApSeen(address, level, us(ageMs))

    private fun seen(name: String, ageMs: Long) = ScanSeen(name, -50, 2437, us(ageMs))

    @Test
    fun `Android 10 to 12 only`() {
        for (sdk in 29..32) assertTrue("$sdk", DashWindow.applies(sdk))
        for (sdk in 33..37) assertFalse("$sdk", DashWindow.applies(sdk))
    }

    @Test
    fun `the address is the strongest of the newest scan, not of an older one`() {
        val list = listOf(ap(DASH, -70), ap(OTHER, -40, ageMs = 11_000), ap("a third address", -30, ageMs = 11_001))
        assertEquals("one scan's entries are 10 s apart at most", OTHER, DashWindow.address(list, nowUs))
        assertEquals("before a restart", DASH, DashWindow.address(listOf(ap(DASH, -70), ap(OTHER, -40, ageMs = 20_000)), nowUs))
        assertEquals(DASH, DashWindow.address(listOf(ap(ageMs = 20 * 60_000)), nowUs))
        assertEquals(DASH, DashWindow.address(listOf(ap(ageMs = 60_000)), nowUs, maxAgeMs = 60_000))
        assertNull(DashWindow.address(listOf(ap(ageMs = 60_001)), nowUs, maxAgeMs = 60_000))
        assertNull(DashWindow.address(listOf(ApSeen(DASH, -40, 0L), ApSeen(DASH, -40, nowUs + 1), ap("")), nowUs))
        assertNull(DashWindow.address(emptyList(), nowUs))
    }

    @Test
    fun `the scan says there, not there, or nothing`() {
        fun presence(vararg list: ScanSeen, lostMs: Long? = null) =
            DashWindow.presence(list.toList(), "RE_TEST", false, nowUs, lostMs?.let(::us) ?: 0L)
        assertEquals(true, presence(seen("RE_TEST", 5_000)))
        assertEquals(false, presence(seen("Other", 5_000)))
        assertEquals("the dash's entry is old", false, presence(seen("RE_TEST", 61_000), seen("Other", 5_000)))
        assertEquals("a list 100 s old still speaks", false, presence(seen("Other", 100_000)))
        assertNull("the phone has not scanned", presence(seen("Other", 100_001)))
        assertNull("a list that has the dash and has grown old does not say that it is away", presence(seen("RE_TEST", 70_000), seen("Other", 70_000)))
        assertNull(presence())
        assertNull(DashWindow.presence(null, "RE_TEST", false, nowUs))
    }

    @Test
    fun `a sighting from before the loss is the dash that went`() {
        fun presence(vararg list: ScanSeen) = DashWindow.presence(list.toList(), "RE_TEST", false, nowUs, us(20_000))
        assertNull("nothing was scanned since", presence(seen("RE_TEST", 21_000), seen("Other", 21_000)))
        assertNull("and a list from before it, without the dash, says nothing of now", presence(seen("Other", 21_000)))
        assertEquals("the scan after it does not have the dash", false, presence(seen("RE_TEST", 31_000), seen("Other", 5_000)))
        assertEquals(true, presence(seen("RE_TEST", 19_000)))
        assertEquals("a stamp that cannot be tells no age, and counts", true, presence(ScanSeen("RE_TEST", -50, 2437, 0L)))
    }

    @Suppress("LongParameterList")
    private fun end(tookMs: Long = 5_000, heard: Boolean = true, begun: Long = 0, tappable: Boolean = true, shown: Boolean = true, noneCame: Boolean = false) =
        DashWindow.end(tookMs, 30_000, heard, begun, tappable, shown, noneCame)

    @Test
    fun `an early end with no join before the rider is the window closed, a whole wait is the window unanswered`() {
        assertEquals(WindowEnd.DISMISSED, end())
        assertEquals(WindowEnd.DISMISSED, end(tookMs = 1_500))
        assertEquals(WindowEnd.DISMISSED, end(tookMs = 28_999))
        assertEquals(WindowEnd.UNANSWERED, end(tookMs = 29_000))
    }

    @Test
    fun `a join, a screen nobody sees, a phone that hears no join and a window that may not have come say nothing`() {
        assertNull("Android refused the request", end(tookMs = 1_499))
        assertNull(end(begun = 1))
        assertNull(end(tappable = false))
        assertNull(end(heard = false))
        assertNull("an approved address, and the dash off", end(tookMs = 30_000, shown = false))
        assertEquals("a tap on Cancel says by itself that the window was there", WindowEnd.DISMISSED, end(shown = false))
    }

    @Test
    fun `Android 12 giving up an approved address that is off the air is no tap on Cancel`() {
        assertNull(end(tookMs = 10_000, shown = false, noneCame = true))
        assertNull(end(tookMs = 28_999, shown = false, noneCame = true))
        assertEquals("the window's first scan may still be coming", WindowEnd.DISMISSED, end(tookMs = 9_999, shown = false, noneCame = true))
    }

    private var clock = 0L
    private val gate = WindowGate { clock }

    @Test
    fun `no window for a dash that is not in the scan, and one as soon as it is`() {
        assertEquals(WindowHold.DASH_AWAY, gate.holds(false, tappable = true))
        assertEquals("nor in the dark: the rider finds it at the unlock", WindowHold.DASH_AWAY, gate.holds(false, tappable = false))
        assertNull(gate.holds(true, tappable = true))
        assertNull("a scan that says nothing holds nothing", gate.holds(null, tappable = true))
    }

    @Test
    fun `a closed window is respected for a minute, however many times, while the screen could show it again`() {
        repeat(4) {
            assertEquals(60_000L, gate.ended(WindowEnd.DISMISSED))
            clock += 59_999
            assertEquals(WindowHold.CANCELLED, gate.holds(true, tappable = true))
            assertEquals(WindowHold.CANCELLED, gate.holds(null, tappable = true))
            assertNull("the phone went to the pocket", gate.holds(true, tappable = false))
            assertTrue(gate.waiting())
            clock += 1
            assertNull(gate.holds(true, tappable = true))
            assertFalse(gate.waiting())
        }
        assertFalse(gate.unanswered())
    }

    @Test
    fun `an unanswered window is spaced by half a minute, and taken as left behind until the rider closes one`() {
        repeat(3) {
            assertEquals(30_000L, gate.ended(WindowEnd.UNANSWERED))
            assertTrue(gate.unanswered())
            assertEquals(WindowHold.UNANSWERED, gate.holds(true, tappable = true))
            clock += 30_000
            assertNull(gate.holds(true, tappable = true))
            assertTrue("the wait is over, and it is still there", gate.unanswered())
        }
        gate.ended(WindowEnd.DISMISSED)
        assertFalse(gate.unanswered())
    }

    @Test
    fun `the dash leaving the scan ends the wait, and not what the window left behind`() {
        gate.ended(WindowEnd.UNANSWERED)
        assertEquals(WindowHold.DASH_AWAY, gate.holds(false, tappable = true))
        assertNull(gate.holds(true, tappable = true))
        assertTrue(gate.unanswered())
        gate.ended(WindowEnd.UNANSWERED)
        gate.reset()
        assertNull(gate.holds(true, tappable = true))
        assertTrue("the rider switched off, and the window is Android's", gate.unanswered())
        gate.ended(WindowEnd.UNANSWERED)
        gate.up()
        assertNull(gate.holds(true, tappable = true))
        assertFalse("the dash connected", gate.unanswered())
    }

    @Test
    fun `a request let go under its window leaves it behind and starts no wait`() {
        gate.leftUp()
        assertTrue(gate.unanswered())
        assertNull(gate.holds(true, tappable = true))
        gate.gone()
        assertFalse(gate.unanswered())
    }

    @Test
    fun `a window taken from before the rider leaves Android's word there, and the next one waits ten seconds for him to tap it away`() {
        gate.leftUp(seen = true)
        assertTrue(gate.unanswered())
        clock += 9_999
        assertEquals(WindowHold.DASH_AWAY, gate.holds(false, tappable = true))
        gate.moved()
        assertEquals("neither the dash going nor another address takes it away", WindowHold.WORD, gate.holds(true, tappable = true))
        assertNull("one that needs no tap", gate.holds(true, tappable = true, approved = true))
        assertNull("the phone went to the pocket", gate.holds(true, tappable = false))
        clock += 1
        assertNull(gate.holds(true, tappable = true))
        gate.leftUp(seen = true)
        gate.gone()
        assertNull("he did, and is back in REau", gate.holds(true, tappable = true))
        gate.ended(WindowEnd.DISMISSED)
        assertEquals("one that he closed himself", WindowHold.CANCELLED, gate.holds(true, tappable = true, approved = true))
    }

    @Test
    fun `with REau back in front the wait after an unanswered window ends, and the one after a closed window does not`() {
        gate.ended(WindowEnd.UNANSWERED)
        gate.gone()
        assertFalse(gate.unanswered())
        assertNull(gate.holds(true, tappable = true))
        gate.ended(WindowEnd.DISMISSED)
        gate.gone()
        assertEquals(WindowHold.CANCELLED, gate.holds(true, tappable = true))
    }

    @Test
    fun `a window that was tapped and is behind REau's screen when its request ends has no button, until one is seen to its end`() {
        gate.left.over(tapped = true, seen = false, covered = true)
        assertTrue(gate.left.stuck)
        assertTrue(gate.unanswered())
        gate.up()
        gate.gone()
        gate.reset()
        assertTrue("the network, REau in front and the switch-off do not close it", gate.left.stuck)
        gate.left.over(tapped = false, seen = false, covered = false)
        assertTrue("nor does another request that ends behind the lock", gate.left.stuck)
        gate.left.over(tapped = true, seen = true, covered = false)
        assertFalse("told of the end, it closed or became Android's word", gate.left.stuck)
        assertFalse(gate.unanswered())
    }

    @Test
    fun `tapped and behind the lock, the window is Android's word once the phone is unlocked, and the next one gets its minute`() {
        gate.left.over(tapped = true, seen = false, covered = false)
        gate.up()
        assertFalse("unlocked with no request out, it was told that REau gave up", gate.left.stuck)
        assertTrue("another screen may have been over it", gate.unanswered())
        gate.left.over(tapped = false, seen = false, covered = true)
        assertFalse("he closed Android's word, and is back in REau with nothing tapped", gate.left.stuck)
        gate.left.over(tapped = false, seen = true, covered = false)
        assertFalse(gate.unanswered())
    }

    @Test
    fun `the rider who comes back to REau twice from a window with nothing tapped in it may have found no button there`() {
        gate.left.over(tapped = false, seen = false, covered = true)
        assertFalse("he may not have wanted it", gate.left.stuck)
        assertTrue(gate.unanswered())
        gate.gone()
        gate.leftUp()
        gate.left.over(tapped = false, seen = false, covered = true)
        assertFalse("he came back from Android's word", gate.left.stuck)
        gate.gone()
        gate.left.over(tapped = false, seen = false, covered = true)
        assertTrue(gate.left.stuck)
    }

    @Test
    fun `an untapped window that nobody saw end is as it was, and one that may have been tapped is in doubt`() {
        gate.left.over(tapped = false, seen = false, covered = false)
        assertFalse(gate.unanswered())
        repeat(3) { gate.left.over(tapped = null, seen = false, covered = false) }
        assertTrue(gate.unanswered())
        assertFalse(gate.left.stuck)
    }

    @Test
    fun `what is known of the window outlives the manager that asked for it`() {
        val left = LeftWindow()
        WindowGate(left) { clock }.leftUp()
        assertTrue("Desligar and Ligar", WindowGate(left) { clock }.unanswered())
        assertFalse(gate.unanswered())
    }

    @Test
    fun `what the process before left of the window is taken in once, and only the end of a window clears it`() {
        val left = LeftWindow()
        val gate = WindowGate(left) { clock }
        left.recall(before = true)
        assertTrue(left.word)
        gate.gone()
        gate.up()
        assertTrue("it may be at \"connecting\" as well", gate.unanswered())
        assertFalse(left.stuck)
        left.over(tapped = false, seen = true, covered = false)
        left.recall(before = true)
        assertFalse("another Ligar of this process", gate.unanswered())
        val none = LeftWindow()
        none.recall(before = false)
        none.recall(before = true)
        assertFalse("only the first request of the process is told", WindowGate(none) { clock }.unanswered())
    }

    @Test
    fun `how long the dash has been waited for is counted from the first scan without it to the one that has it`() {
        clock = 5_000
        assertEquals(0L, gate.awayMs())
        gate.holds(false, tappable = true)
        clock += 7_000
        gate.holds(false, tappable = true)
        assertEquals(7_000L, gate.awayMs())
        gate.holds(null, tappable = true)
        assertEquals("a list that says nothing does not bring it back", 7_000L, gate.awayMs())
        gate.holds(true, tappable = true)
        assertEquals(0L, gate.awayMs())
        gate.holds(false, tappable = true)
        clock += 1
        gate.reset()
        assertEquals(0L, gate.awayMs())
    }

    private val approvals = ApprovedAddresses()
    private val asks = mutableListOf<Long>()
    private var scanning = false

    private fun turn(sdk: Int = 30, pin: AccessPointPin = AccessPointPin(sdk, approvals)) = WindowTurn(pin, gate) {
        asks += it
        scanning
    }

    private fun facts(present: Boolean?, tappable: Boolean = true, address: String? = DASH, joinBegun: Boolean = false) =
        AskFacts(listOfNotNull(address?.let(::ap)), present, tappable, windowOk = tappable, elsewhere = false, joinBegun, nowUs)

    private fun WindowTurn.hold(facts: AskFacts, reconnection: Boolean = true, joining: Boolean = false) =
        hold(facts, byName = false, reconnection, joining)

    @Test
    fun `a request that opens no window goes out at its own pace, dash in sight or not, and asks for no scan`() {
        approvals.add(DASH, named = true)
        val turn = turn()
        for (present in listOf(true, false, null)) assertNull(turn.hold(facts(present)))
        assertEquals("but not under the phone's own join", WindowHold.JOINING, turn.hold(facts(null), joining = true))
        assertEquals(emptyList<Long>(), asks)
    }

    @Test
    fun `a request that opens no window waits for the list of a scan that its join would cut, and asks for none itself`() {
        approvals.add(DASH, named = true)
        val turn = turn()
        assertEquals(WindowHold.SCANNING, turn.hold(facts(null).copy(scanAwaited = true)))
        assertEquals("the phone's own join comes first", WindowHold.JOINING, turn.hold(facts(null).copy(scanAwaited = true), joining = true))
        assertNull("the list came, or is not to come", turn.hold(facts(null)))
        assertEquals(emptyList<Long>(), asks)
    }

    @Test
    fun `one that may open it waits for the dash, with a scan every 30 s and every 45 s after three minutes`() {
        val turn = turn()
        assertEquals(WindowHold.DASH_AWAY, turn.hold(facts(false)))
        clock += 3 * 60_000L - 1
        turn.hold(facts(false))
        clock += 1
        turn.hold(facts(false))
        assertEquals(listOf(30_000L, 30_000L, 45_000L), asks)
        assertEquals("one more look for the phone's own join", WindowHold.LOOKING, turn.hold(facts(true)))
        assertNull(turn.hold(facts(true)))
        assertEquals(3, asks.size)
    }

    @Test
    fun `the looks are in a row, and start over after a request`() {
        val turn = turn()
        assertEquals(WindowHold.LOOKING, turn.hold(facts(true)))
        assertEquals(WindowHold.JOINING, turn.hold(facts(true), joining = true))
        assertEquals(WindowHold.LOOKING, turn.hold(facts(true)))
        assertNull(turn.hold(facts(true)))
        turn.goes(facts(true), byName = false)
        assertEquals(WindowHold.LOOKING, turn.hold(facts(true)))
    }

    @Test
    fun `a reconnection waits for the scan when the list says nothing, only while one is coming`() {
        val turn = turn()
        scanning = true
        assertEquals(WindowHold.SCANNING, turn.hold(facts(null)))
        scanning = false
        assertEquals("Android took no scan, or it brought no list", WindowHold.LOOKING, turn.hold(facts(null)))
        assertNull(turn.hold(facts(null)))
        assertEquals(listOf(30_000L, 30_000L, 30_000L), asks)
    }

    @Test
    fun `a first connection waits for no look, but does wait for the dash, after a Cancel, and for a scan when the list says nothing`() {
        val turn = turn()
        assertNull(turn.hold(facts(true), reconnection = false))
        scanning = true
        assertEquals(WindowHold.SCANNING, turn.hold(facts(null), reconnection = false))
        scanning = false
        assertNull("Android took no scan, or it brought no list", turn.hold(facts(null), reconnection = false))
        assertEquals(WindowHold.DASH_AWAY, turn.hold(facts(false), reconnection = false))
        gate.ended(WindowEnd.DISMISSED)
        assertEquals(WindowHold.CANCELLED, turn.hold(facts(true), reconnection = false))
    }

    @Test
    fun `a window that the rider closed is waited for no longer once the dash is at another address`() {
        val turn = turn()
        turn.goes(facts(true), byName = false)
        gate.ended(WindowEnd.DISMISSED)
        assertEquals(WindowHold.CANCELLED, turn.hold(facts(true)))
        assertEquals("a list that says nothing", WindowHold.CANCELLED, turn.hold(facts(null, address = OTHER)))
        assertEquals("the dash started again", WindowHold.LOOKING, turn.hold(facts(true, address = OTHER)))
        assertNull(turn.hold(facts(true, address = OTHER)))
        val another = turn()
        another.goes(facts(true, address = OTHER), byName = false)
        gate.ended(WindowEnd.UNANSWERED)
        assertEquals("Android's word that REau gave up is still to be tapped away", WindowHold.UNANSWERED, another.hold(facts(true)))
        turn.goes(facts(true), byName = true)
        gate.ended(WindowEnd.DISMISSED)
        assertEquals("a window by the name shows any address", WindowHold.CANCELLED, turn.hold(facts(true, address = OTHER)))
    }

    @Test
    fun `an approved address is asked for at once in a first connection of Android 10, whose request scans by itself`() {
        approvals.add(DASH, named = true)
        scanning = true
        assertNull(turn(29).hold(facts(null), reconnection = false))
        assertEquals(WindowHold.SCANNING, turn(29).hold(facts(null)))
    }

    @Test
    fun `with the screen off or locked a request that needs the tap waits for the rider, with a scan every 45 s`() {
        for (sdk in listOf(29, 30)) {
            val turn = turn(sdk)
            asks.clear()
            assertEquals(WindowHold.LOCKED, turn.hold(facts(true, tappable = false)))
            assertEquals("a list that says nothing", WindowHold.LOCKED, turn.hold(facts(null, tappable = false)))
            assertEquals("by the name alone", WindowHold.LOCKED, turn.hold(facts(null, tappable = false, address = null)))
            assertEquals(listOf(45_000L, 45_000L, 45_000L), asks)
            assertEquals("the phone joins by itself", WindowHold.JOINING, turn.hold(facts(true, tappable = false), joining = true))
            assertEquals("the dash is off", WindowHold.DASH_AWAY, turn.hold(facts(false, tappable = false)))
            assertEquals(30_000L, asks.last())
            assertEquals("unlocked, with the dash there", WindowHold.LOOKING, turn.hold(facts(true)))
            assertNull(turn.hold(facts(true)))
        }
    }

    @Test
    fun `an address that gets in with no tap is asked for behind the lock too`() {
        approvals.add(DASH, named = true)
        assertNull(turn(30).hold(facts(true, tappable = false)))
        val pin = AccessPointPin(30, approvals)
        val doubted = turn(pin = pin)
        repeat(AccessPointPin.MAX_MISSES) { doubted.goes(facts(true, tappable = false), byName = false) }
        assertFalse(pin.silent(DASH, facts(true, tappable = false)))
        for (turn in listOf(doubted, turn(29))) {
            assertEquals(WindowHold.LOOKING, turn.hold(facts(true, tappable = false)))
            assertNull("no window is worth waiting for the rider", turn.hold(facts(true, tappable = false)))
        }
    }

    @Test
    fun `behind the lock a first connection stays for a dash that is there and, when a scan brings no list, for the rider`() {
        val turn = turn()
        assertEquals(WindowHold.LOCKED, turn.hold(facts(true, tappable = false), reconnection = false))
        scanning = true
        assertEquals(WindowHold.SCANNING, turn.hold(facts(null, tappable = false), reconnection = false))
        scanning = false
        assertEquals("nothing says that the dash is away", WindowHold.LOCKED, turn.hold(facts(null, tappable = false), reconnection = false))
        clock += 4 * 60_000L
        assertEquals("a list without it does", WindowHold.DASH_AWAY, turn.hold(facts(false, tappable = false), reconnection = false))
        assertEquals(listOf(45_000L, 45_000L, 45_000L, 30_000L), asks)
        assertNull("unlocked, with the dash there: at once", turn.hold(facts(true), reconnection = false))
    }

    @Test
    fun `a first connection left for the unlock with no list looks for the dash before its window opens, by the name too`() {
        for (byName in listOf(false, true)) {
            val turn = turn()
            fun hold(ms: Long, present: Boolean? = null, tappable: Boolean = true) =
                turn.hold(facts(present, tappable = tappable).copy(nowUs = nowUs + ms * 1_000), byName, reconnection = false, joining = false)
            asks.clear()
            scanning = false
            assertEquals(WindowHold.LOCKED, hold(0, tappable = false))
            assertNull("Android takes no scan, as with the location off: at once", hold(500))
            assertEquals(WindowHold.LOCKED, hold(1_000, tappable = false))
            scanning = true
            for (ms in listOf(1_500L, 11_499L)) assertEquals("$ms", WindowHold.SCANNING, hold(ms))
            assertNull("it brought no list", hold(11_500))
            assertEquals("one is asked for as he unlocks the phone, however soon after the last", listOf(45_000L, 0L, 45_000L, 0L, 10_000L), asks)
            hold(20_000, tappable = false)
            assertEquals("the dash is off, and no window opens for it", WindowHold.DASH_AWAY, hold(20_500, present = false))
            hold(30_000, tappable = false)
            turn.over()
            assertNull("the request went out: the next look is as any other", turn.hold(facts(null), byName = true, reconnection = false, joining = false))
        }
    }

    /** The phone on another Wi-Fi, [ms] after the first look, with a list too old to say where the dash is. */
    private fun noAddress(ms: Long = 0) = facts(null).copy(elsewhere = true, seen = listOf(ap(ageMs = 343_000)), nowUs = nowUs + ms * 1_000)

    @Test
    fun `the scans that may tell the address are waited for from the unlock on`() {
        val turn = turn()
        scanning = true
        for (ms in listOf(0L, 60_000L)) assertEquals("$ms", WindowHold.LOCKED, turn.hold(noAddress(ms).copy(tappable = false)))
        for (ms in listOf(60_500L, 80_499L)) assertEquals("$ms", WindowHold.SCANNING, turn.hold(noAddress(ms)))
        assertEquals(WindowHold.LOOKING, turn.hold(noAddress(80_500)))
    }

    @Test
    fun `with no address to name a first connection waits for a scan, which may show one that takes no tap`() {
        val turn = turn()
        scanning = true
        assertEquals(WindowHold.SCANNING, turn.hold(noAddress(), reconnection = false))
        assertEquals(WindowHold.SCANNING, turn.hold(noAddress(9_999), reconnection = false))
        assertNull("the list has the dash", turn.hold(facts(true), reconnection = false))
        assertEquals("nothing for the time the scan before took", WindowHold.SCANNING, turn.hold(noAddress(60_000), reconnection = false))
        assertNull("it brought no list: by the name", turn.hold(noAddress(70_000), reconnection = false))
        assertEquals(listOf(10_000L, 10_000L, 10_000L), asks)
        scanning = false
        turn.over()
        assertNull("Android took no scan, as with the location off", turn.hold(noAddress(), reconnection = false))
    }

    @Test
    fun `with no address to name a reconnection asks for a second scan before it goes by the name`() {
        val turn = turn()
        scanning = true
        for (ms in listOf(0L, 10_000L, 19_999L)) assertEquals("$ms", WindowHold.SCANNING, turn.hold(noAddress(ms)))
        assertEquals(WindowHold.LOOKING, turn.hold(noAddress(20_000)))
        assertNull(turn.hold(noAddress(20_500)))
        assertEquals("the second comes 10 s after the first", listOf(10_000L, 10_000L, 10_000L), asks)
        turn.goes(noAddress(20_500), byName = false)
        assertEquals("the next request looks anew", WindowHold.SCANNING, turn.hold(noAddress(34_000)))
    }

    @Test
    fun `by the name on purpose no scan is waited for`() {
        scanning = true
        assertNull(turn().hold(noAddress(), byName = true, reconnection = false, joining = false))
    }

    @Test
    fun `a first connection asks for a scan at each retry of the projection, however long the dash is away`() {
        val turn = turn()
        turn.hold(facts(false), reconnection = false)
        clock += 4 * 60_000L // the retries are 30 s apart until 5 minutes, and a scan every 45 s would come at every third of them
        assertEquals(WindowHold.DASH_AWAY, turn.hold(facts(false), reconnection = false))
        assertEquals(listOf(30_000L, 30_000L), asks)
    }

    @Test
    fun `a first connection that is looked at all the time spaces its scans out as the dash stays away, behind the lock or not`() {
        for (tappable in listOf(true, false)) {
            asks.clear()
            gate.reset()
            val turn = turn()
            fun look() = turn.hold(facts(false, tappable), byName = false, reconnection = false, joining = false, watched = true)
            look()
            clock += 4 * 60_000L
            assertEquals(WindowHold.DASH_AWAY, look())
            assertEquals(listOf(30_000L, 45_000L), asks)
        }
    }

    @Test
    fun `a dash that is away says nothing against the address asked for before`() {
        val pin = AccessPointPin(30, approvals)
        val turn = turn(pin = pin)
        repeat(AccessPointPin.MAX_MISSES) { turn.goes(facts(true), byName = false) }
        assertNull("it would go by the name", pin.next(byName = false, facts(true)))
        turn.hold(facts(false))
        assertEquals(DASH, pin.next(byName = false, facts(true)))
    }

    @Test
    fun `on Android 10 only a list that has the dash says that it left the address of before`() {
        val pin = AccessPointPin(29, approvals)
        val turn = turn(29, pin)
        turn.goes(facts(true), byName = false)
        pin.connected(asked = true, us(90_000)) { error("the request named the address") }
        pin.lost(us(30_000))
        val nothing = facts(null, address = null)
        turn.hold(facts(null, address = OTHER))
        assertEquals("a list from before the loss", DASH, pin.next(byName = false, nothing))
        turn.hold(facts(true, address = OTHER))
        assertNull("by the name, until a scan has it again", pin.next(byName = false, nothing))
    }

    @Test
    fun `the request out is let go when a scan since then has the dash at another address`() {
        val turn = turn()
        turn.goes(facts(true), byName = false)
        /** What a scan that comes a minute into the request shows. */
        fun later(vararg addresses: String) =
            facts(true).copy(seen = addresses.map { ApSeen(it, -50, nowUs + 59_000_000) }, nowUs = nowUs + 60_000_000)
        assertFalse(turn.outdated(later(DASH), byName = false))
        assertFalse("no scan has the dash", turn.outdated(later(), byName = false))
        assertTrue(turn.outdated(later(OTHER), byName = false))
        assertFalse("both are there", turn.outdated(later(DASH, OTHER), byName = false))
        assertFalse("an old entry, and no scan since the request", turn.outdated(facts(true, address = OTHER), byName = false))
        repeat(AccessPointPin.MAX_MISSES - 1) { turn.goes(facts(true), byName = false) }
        assertTrue("also when the next would go by the name alone", turn.outdated(later(OTHER), byName = false))
    }

    @Test
    fun `a window that waits for the tap is let go once the dash has been away from it for a minute`() {
        fun WindowTurn.deserted(present: Boolean?, atMs: Long) = deserted(facts(present).copy(nowUs = nowUs + atMs * 1_000))
        val turn = turn()
        turn.goes(facts(true), byName = false)
        assertFalse(turn.deserted(false, 3_000))
        assertFalse(turn.deserted(false, 62_999))
        assertTrue(turn.deserted(false, 63_000))
        assertFalse("the dash is back", turn.deserted(true, 66_000))
        assertFalse("and the time starts over", turn.deserted(false, 69_000))
        assertTrue("a list that says nothing is not the dash back", turn.deserted(null, 129_000))
        turn.goes(facts(true), byName = false)
        assertFalse("another request, another window", turn.deserted(false, 132_000))
        turn.goes(facts(true), byName = false)
        assertFalse(turn.deserted(null, 135_000))
        assertFalse("nor is it the dash away", turn.deserted(null, 200_000))
        val onTen = turn(sdk = 29)
        onTen.goes(facts(true), byName = false)
        assertFalse(onTen.deserted(false, 3_000))
        assertFalse("Android 10 is asked again soon enough", onTen.deserted(false, 63_000))
    }

    @Test
    fun `a request by the name alone gives way to an address that gets in with no tap, and to no other`() {
        for (sdk in listOf(29, 30)) {
            val approved = ApprovedAddresses()
            val turn = turn(pin = AccessPointPin(sdk, approved))
            turn.goes(facts(null, address = null), byName = false)
            for (inHand in listOf(true, false)) assertFalse("the rider's tap is as good on this window", turn.outdated(facts(true, tappable = inHand), byName = false))
            approved.add(DASH, named = true)
            assertTrue("in the pocket", turn.outdated(facts(true, tappable = false), byName = false))
            assertEquals("Android 10 opens a window for it, and the rider has one already", sdk == 30, turn.outdated(facts(true), byName = false))
            assertFalse("asked for by the name on purpose", turn.outdated(facts(true, tappable = false), byName = true))
        }
    }

    @Suppress("LongParameterList")
    private fun wait(sdk: Int, facts: AskFacts, usualMs: Int = 10_000, heard: Boolean = true) = turn(sdk).run {
        goes(facts, byName = false)
        waitMs(usualMs, heard)
    }

    @Test
    fun `ten minutes when only the rider's tap is missing, less for a window that may be empty, the usual when none comes`() {
        assertEquals(600_000, wait(30, facts(true)))
        assertEquals("by the name alone too", 600_000, wait(30, facts(true, address = null)))
        assertEquals("joins that nobody hears", 120_000, wait(30, facts(true), heard = false))
        assertEquals("Android 10 does not scan for it with the screen off", 120_000, wait(29, facts(true), usualMs = 30_000))
        for (sdk in listOf(29, 30)) {
            assertEquals("the dash is not known to be there", 20_000, wait(sdk, facts(null)))
            assertEquals("nor its address: the tap is needed", 30_000, wait(sdk, facts(null, address = null)))
            assertEquals("a first connection waits its own 30 s", 30_000, wait(sdk, facts(null), usualMs = 30_000))
        }
        assertEquals("nobody sees the window", 10_000, wait(30, facts(true, tappable = false)))
        assertEquals("Android 10 has to scan before it joins", 30_000, wait(29, facts(true, tappable = false)))
        approvals.add(DASH, named = true)
        assertEquals(10_000, wait(30, facts(true)))
        assertEquals(30_000, wait(32, facts(null), usualMs = 30_000))
    }

    @Test
    fun `an approved address that brought nothing twice had Android's window up, whose word may hide the next one`() {
        approvals.add(DASH, named = true)
        val turn = turn()
        repeat(AccessPointPin.MAX_MISSES) { turn.goes(facts(true), byName = false) }
        assertFalse(gate.unanswered())
        turn.goes(facts(true), byName = false)
        assertEquals(60_000, turn.waitMs(10_000, heard = true))
        gate.gone()
        turn.goes(facts(true), byName = false)
        assertEquals("not ten minutes: the tap may not be all that is missing", 120_000, turn.waitMs(10_000, heard = true))
    }

    @Test
    fun `behind the lock an approved address that keeps meeting Android's window is asked for once a minute`() {
        approvals.add(DASH, named = true)
        val turn = turn()
        val locked = facts(true, tappable = false)
        fun waitMs(windowCame: Boolean, usualMs: Int = 10_000): Int {
            turn.goes(locked.copy(windowCame = windowCame), byName = false)
            return turn.waitMs(usualMs, heard = true)
        }
        repeat(AccessPointPin.MAX_MISSES) { assertEquals("not while it is taken for one that needs no window", 10_000, waitMs(windowCame = true)) }
        assertEquals(60_000, waitMs(windowCame = true))
        assertEquals("nothing says that a window came", 10_000, waitMs(windowCame = false))
        assertEquals("a first connection has half a minute of its own", 30_000, waitMs(windowCame = true, usualMs = 30_000))
    }

    @Test
    fun `a new address after one that takes no tap has no window before it`() {
        approvals.add(DASH, named = true)
        val turn = turn()
        turn.goes(facts(true), byName = false)
        turn.goes(facts(true, address = OTHER), byName = false)
        assertEquals(600_000, turn.waitMs(10_000, heard = true))
    }

    @Test
    fun `a request by the name alone, made because an approved address brings nothing, keeps its window while the rider is there`() {
        approvals.add(DASH, named = false)
        val pin = AccessPointPin(30, approvals)
        val turn = turn(pin = pin)
        repeat(AccessPointPin.MAX_MISSES + 1) { turn.goes(facts(true), byName = false) }
        assertNull("by the name alone", pin.out)
        assertFalse(turn.outdated(facts(true), byName = false))
        assertTrue("in the pocket the address may get in yet", turn.outdated(facts(true, tappable = false), byName = false))
    }

    @Test
    fun `with a window left behind, which may hide the next ones, these are a minute long`() {
        gate.leftUp()
        for (sdk in listOf(29, 30)) {
            assertEquals(60_000, wait(sdk, facts(true)))
            assertEquals("the dash is not known to be there", 20_000, wait(sdk, facts(null)))
        }
        gate.gone()
        assertEquals(600_000, wait(30, facts(true)))
    }

    @Test
    fun `a window that has likely no button gets the time of a join, and its request ends with it in front`() {
        gate.left.over(tapped = true, seen = false, covered = true)
        assertEquals(10_000, wait(30, facts(true)))
        assertEquals("by the name alone too", 10_000, wait(29, facts(true, address = null), usualMs = 30_000))
        assertEquals("Android 10 closes that of an approved address by itself", 60_000, wait(29, facts(true)))
        assertEquals("nobody would see it", 10_000, wait(30, facts(true, tappable = false)))
        assertEquals("the dash is not known to be there", 20_000, wait(30, facts(null)))
    }

    @Test
    fun `on Android 10 a window with no button that the rider keeps coming back from is ended early, also for an approved address`() {
        approvals.add(DASH, named = true)
        fun back() = gate.left.over(tapped = false, seen = false, covered = true)
        repeat(3) { back() }
        assertEquals("left alone, Android closes it by itself", 60_000, wait(29, facts(true)))
        back()
        assertEquals(10_000, wait(29, facts(true)))
        assertEquals("nobody would see it", 30_000, wait(29, facts(true, tappable = false)))
        gate.left.over(tapped = false, seen = true, covered = false)
        assertEquals("told of the end, it closed", 120_000, wait(29, facts(true)))
    }

    @Test
    fun `a request that Android ended before its time was cut short`() {
        assertTrue(DashWindow.cutShort(tookMs = 28_999, timeoutMs = 30_000))
        assertFalse(DashWindow.cutShort(tookMs = 29_000, timeoutMs = 30_000))
    }

    @Test
    fun `two threads cannot leave the listener with the value that is no longer the one`() {
        val heard = java.util.Collections.synchronizedList(mutableListOf<Boolean>())
        val inside = java.util.concurrent.CountDownLatch(1)
        val told = Told(false)
        told.listener = { on ->
            // The first news is slow to get there, as a busy thread is: the second must wait for it.
            if (on) {
                inside.countDown()
                Thread.sleep(300)
            }
            heard.add(on)
        }
        val first = kotlin.concurrent.thread(name = "told-first") { told.tell(true) }
        assertTrue(inside.await(5, java.util.concurrent.TimeUnit.SECONDS))
        told.tell(false)
        first.join()
        assertEquals(listOf(true, false), heard)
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
    fun `Android looks by itself when a list came since the last pause that no scan of REau's brought`() {
        // The pause before began 14 s ago, and the last scan of REau's was asked for so long ago (null: none, or one that Android refused).
        fun looks(listAgeMs: Long, askedAgoMs: Long? = null) =
            DashWindow.looksByItself(us(listAgeMs), sinceMs = nowUs / 1_000 - 14_000, askedMs = askedAgoMs?.let { nowUs / 1_000 - it })
        assertTrue("a second after the request before this one ended", looks(13_000))
        assertFalse("the same list as then", looks(14_000))
        assertFalse("a list that stopped minutes ago", looks(400_000))
        assertFalse("REau's own scan brought it", looks(3_000, askedAgoMs = 5_000))
        assertFalse("also when it took long", looks(3_000, askedAgoMs = 13_000))
        assertTrue("too late to be REau's", looks(1_000, askedAgoMs = 12_000))
        assertTrue("REau's was long ago", looks(5_000, askedAgoMs = 30_000))
        assertFalse("a list that cannot be read, or is empty", DashWindow.looksByItself(0L, sinceMs = 0L, askedMs = null))
    }

    @Test
    fun `Android's scans count as stopped after more than the 10 s between two of them and the longest one, and not much more`() {
        assertTrue(DashWindow.SCANS_STOP_MS > 10_000 + DashWindow.SCAN_WAIT_MS)
        assertTrue("two minutes are what Android tries an address for", DashWindow.SCANS_STOP_MS < 30_000)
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
        assertEquals("request #3 goes by name and access point address, waiting 30000 ms", DashWindowLines.request(3, true, false, 30_000))
        assertEquals(
            "request #3 goes by name and access point address, one that REau joined before: no window expected, waiting 10000 ms",
            DashWindowLines.request(3, true, true, 10_000),
        )
        assertEquals("request #3 goes by name alone, waiting 10000 ms", DashWindowLines.request(3, false, false, 10_000))
        assertTrue(DashWindowLines.joined(1, true, 4_000, 900).endsWith("began 900 ms into it: nobody had to tap Android's window"))
        assertTrue(DashWindowLines.joined(1, true, 9_000, 3_000).endsWith("Android's window was likely shown"))
        assertTrue(DashWindowLines.joined(1, false, 9_000, 900).endsWith("Android's window was likely shown"))
        assertTrue(DashWindowLines.joined(1, true, 4_000, null).endsWith("nothing says whether Android's window was shown"))
        assertTrue(DashWindowLines.ended(2, WindowEnd.DISMISSED, 5_000, 60_000).endsWith("taken as closed; no new window for 60 s unless the dash leaves the scan and comes back"))
        assertTrue(
            DashWindowLines.ended(2, WindowEnd.UNANSWERED, 30_000, 30_000)
                .endsWith("taken as left unanswered; no new window for 30 s unless REau gets to the front, or the dash leaves the scan and comes back"),
        )
        assertEquals("not asking Android for the dash's network: the dash is not in the Wi-Fi scan", DashWindowLines.held(WindowHold.DASH_AWAY))
        assertTrue(DashWindowLines.held(WindowHold.LOCKED).endsWith("the screen is off or locked, and Android's window needs the rider"))
        assertTrue(DashWindowLines.joinedByItself(7).contains("joined the dash's Wi-Fi by itself and request #7"))
        assertTrue(DashWindowLines.askedAgain(7).startsWith("REau is back in front with request #7 not answered"))
        assertTrue(DashWindowLines.elsewhere(7).startsWith("the dash is at another address than request #7 names"))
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

    private companion object {
        const val DASH = "one address"
        const val OTHER = "another address"
    }
}
