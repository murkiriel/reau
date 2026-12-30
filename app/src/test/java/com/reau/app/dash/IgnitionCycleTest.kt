package com.reau.app.dash

import com.reau.app.service.ProjectionMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ignition cycles on Android 10 to 12: how long after the dash is back on the air its Wi-Fi is joined, and how much of Android's window the rider
 * sees with the dash off. The rules are the app's own ([AccessPointPin], [WindowTurn], [WindowGate], [DashWindow], [ReconnectPace], [DashJoin]); the
 * phone and the manager's pace around them are a model (a scan takes 4 s, a join 3 s, and a phone that joins the dash by itself does it from any scan
 * or, with the screen off on Android 11 and 12, from its own look every 20 s), so the times are what the rules allow at worst, not a measurement.
 * Every name and address is made up.
 */
class IgnitionCycleTest {
    /** The dash is off the air from the loss (0) to [backMs], and then at the address [backAt]. */
    private class Ride(
        private val sdk: Int,
        private val backMs: Long,
        /** Whether the screen is on and unlocked at a moment. */
        private val inUse: (Long) -> Boolean = { true },
        private val backAt: String = DASH,
        /** REau connected to the dash by a request while this process lives; if not, the phone had joined it by itself. */
        private val known: Boolean = true,
        /** Off: the list is empty and no scan of REau's is taken. */
        private val location: Boolean = true,
        /** The phone is on another Wi-Fi. */
        private val elsewhere: Boolean = false,
        /** The phone joins the dash by itself after any scan that shows it, as a saved network. */
        private val joinsByItself: Boolean = false,
        /** The rider taps Connect this long after the window shows the dash, which it does only at the address asked for, if one was; null: never. */
        private val tapMs: Long? = null,
        /** So many of REau's first scans bring no list, as when the phone is joining another Wi-Fi. */
        private var lostScans: Int = 0,
    ) {
        private var now = 0L
        private val pin = AccessPointPin(sdk, ApprovedAddresses().also { if (known) it.add(DASH, named = true) })
        private val gate = WindowGate { now }
        private val turn = WindowTurn(pin, gate, ::askForScan)

        // The list: from before the ride until a scan of REau's, of the window's or of the phone's own.
        private var listAt = -LONG_AGO
        private var listed: String? = DASH
        private var askedAt = -LONG_AGO
        private var ownScanAt: Long? = null

        // The requests: when the last one went out, how long it waits, whether it is out or held, and when the next is due.
        private var since = -LONG_AGO
        private var timeout = 0
        private var out = false
        private var held = false
        private var due = RECONNECT_DELAY
        private var endedAt = 0L
        private var refiledAt: Long? = null

        // When the dash's network comes up, by the request out or by the phone itself.
        private var joinAt: Long? = null
        private var selfAt: Long? = null

        /** The windows that came before the rider, for how long with the dash off, and the requests that cut another Wi-Fi with the dash off. */
        var windows = 0
        /** The windows that ended before the rider answered: each leaves Android's word that the app gave up. */
        var leftovers = 0
        var emptyMs = 0L
        var kicks = 0

        private fun us(ms: Long) = (BOOT_MS + ms) * 1_000

        private fun onAir(at: Long): String? = backAt.takeIf { at >= backMs }

        private fun askForScan(everyMs: Long): Boolean {
            if (now - askedAt >= everyMs) askedAt = now
            return scanOnItsWay()
        }

        private fun scanOnItsWay() = location && now - askedAt < DashWindow.SCAN_WAIT_MS

        private fun scanned() {
            listAt = now
            listed = onAir(now - 1_000)
            if (joinsByItself && listed != null && selfAt == null && (!out || opensAWindow())) selfAt = now + JOIN_MS
        }

        private fun facts(): AskFacts {
            val dash = listed?.let { ScanSeen(NAME, -50, 2437, us(listAt)) }
            val list = if (location) listOfNotNull(dash, ScanSeen("Other", -60, 2412, us(listAt))) else emptyList()
            val present = DashWindow.presence(list, NAME, false, us(now), us(0))
            val seen = listOfNotNull(listed?.takeIf { location && present != false }?.let { ApSeen(it, -50, us(listAt)) })
            val tappable = inUse(now)
            return AskFacts(seen, present, tappable, tappable && !gate.waiting() && !scanOnItsWay(), elsewhere, joinBegun = false, us(now))
        }

        /** Android was told to let REau in at the dash's first address, once. */
        private fun opensAWindow() = sdk == DashWindow.ALWAYS_SHOWN_SDK || pin.out != DASH

        private fun request() {
            out = false
            held = turn.hold(facts(), byName = false, reconnection = true, joining = selfAt != null) != null
            if (held) return
            turn.goes(facts(), byName = false)
            out = true
            since = now
            joinAt = null
            timeout = turn.waitMs(RECONNECT_TIMEOUT)
            if (opensAWindow() && inUse(now)) windows++
            if (!opensAWindow()) {
                selfAt = null
                if (elsewhere && onAir(now) == null) kicks++
            }
            answer()
        }

        /** Android's side of the request out: the join of an approved address, tried every 5 s, or the window, which scans again 10 s after each scan. */
        private fun answer() {
            val age = now - since
            if (joinAt != null) return
            if (!opensAWindow()) {
                if (age % 5_000 == 0L && onAir(now) == DASH) joinAt = now + JOIN_MS
                return
            }
            if (age % (10_000 + SCAN_MS) != SCAN_MS) return
            scanned()
            if (listed == DASH && pin.out == DASH) joinAt = now + JOIN_MS
            else if (listed != null && inUse(now) && (pin.out == null || pin.out == listed)) joinAt = tapMs?.let { now + it + JOIN_MS }
        }

        private fun shown() = sdk == DashWindow.ALWAYS_SHOWN_SDK || pin.out == null || listAt > since

        private fun windowWaits() = !pin.outSilent && joinAt == null && shown()

        private fun end() {
            out = false
            val dashInIt = windowWaits() && location && listed != null && listAt > since
            if (dashInIt) pin.needsTap = pin.out
            if (!pin.outSilent) DashWindow.end(now - since, timeout, true, 0L, inUse(since) && inUse(now), shown())?.let { gate.ended(it, dashInIt) }
            due = now + ReconnectPace.pauseMs(now)
            joinAt = null // a join, or a tap, that comes too late goes with its request
            endedAt = now
            if (opensAWindow() && inUse(now)) leftovers++
            if (opensAWindow()) return
            // With the screen on, Android scans at once when a request that had it joining ends (WifiConnectivityManager); if not, REau asks for it.
            if (inUse(now)) ownScanAt = now + SCAN_MS else if (due - now == RECONNECT_DELAY) askForScan(DashWindow.scanEveryMs(0L))
        }

        /** The manager's watch over the loss: a sighting newer than the loss and than the last request asks again at once, but not under a window in use. */
        private fun refiles(): Boolean {
            if (!location || listed == null || held || joinAt != null || selfAt != null) return false
            val byTheWindow = out && (pin.outScans || windowWaits() || (!pin.outSilent && inUse(now)))
            if (byTheWindow && !turn.outdated(facts(), byName = false)) return false
            return DashJoin.refileAfterLoss(false, us(0), us(listAt), us(now), now - since, inPause = !out, refiledAt?.let { now - it })
        }

        /** With the screen off and no request out, Android 11 and 12 look every 20 s for the networks they join by themselves; REau's list does not show it. */
        private fun looksByItself() {
            val pauseMs = now - endedAt
            val looking = sdk > DashWindow.ALWAYS_SHOWN_SDK && joinsByItself && !inUse(now) && !out && selfAt == null
            if (looking && pauseMs % OWN_LOOK_EVERY_MS == OWN_LOOK_MS && onAir(now - 1_000) != null) selfAt = now + JOIN_MS
        }

        private fun step() {
            if (now == ownScanAt || (location && now - askedAt == SCAN_MS && lostScans-- <= 0)) scanned()
            looksByItself()
            if (out) answer()
            if (out && now - since >= timeout && joinAt?.let { now >= it } != true) end()
            if (refiles()) {
                refiledAt = now
                request()
            } else if (held || (!out && now >= due)) {
                request()
            }
            if (out && opensAWindow() && inUse(now)) {
                if (!inUse(now - DashJoin.WATCH_PERIOD_MS) && since < now) windows++
                if (onAir(now) == null) emptyMs += DashJoin.WATCH_PERIOD_MS
            }
        }

        /** REau takes the network the phone joined by itself: at once with nothing out, or when the hold for a join under way is over. */
        private fun taken() = selfAt?.let { now >= it && (held || now >= it + DashJoin.HOLD_WHILE_JOINING_MS) } == true

        /** How long after the dash is back its Wi-Fi is up; null when it is not within [limitMs]. */
        fun wait(limitMs: Long = 10 * 60_000L): Long? {
            pin.connected(asked = known, us(-60_000)) { listOf(ApSeen(DASH, -50, us(-60_000))) }
            pin.lost(us(0))
            while (now < backMs + limitMs) {
                now += DashJoin.WATCH_PERIOD_MS
                step()
                if (taken() || (out && joinAt?.let { now >= it } == true)) return now - backMs
            }
            return null
        }
    }

    /** The longest wait, in seconds, with the dash off for up to two and a half minutes and for three to eight; null when it is not back in 10 minutes. */
    private fun worst(ride: (backMs: Long) -> Ride): Pair<Double?, Double?> = worst(5..150, ride) to worst(185..480, ride)

    private fun worst(offS: IntRange, ride: (backMs: Long) -> Ride): Double? {
        val waits = (offS.first * 2..offS.last * 2).map { ride(it * 500L).wait() }
        return if (null in waits) null else waits.maxOf { it!! } / 1_000.0
    }

    /** Ten minutes with the dash off, and back. */
    private fun tenMinutes(ride: (backMs: Long) -> Ride) = ride(600_000L).also { it.wait() }

    @Test
    fun `Android 11 and 12 join a dash that REau connected to before at the pace of Android 13, with no window`() {
        for (sdk in listOf(30, 32)) {
            assertEquals(11.5 to 34.5, worst { Ride(sdk, it) })
            assertEquals(11.5 to 42.5, worst { Ride(sdk, it, pocket) })
            assertEquals(0, tenMinutes { Ride(sdk, it) }.windows)
        }
    }

    @Test
    fun `in the pocket Android 11 and 12 do the same for a dash that the phone had joined by itself`() {
        assertEquals(12.0 to 42.5, worst { Ride(30, it, pocket, known = false) })
        assertEquals(11.5 to 29.5, worst { Ride(30, it, pocket, known = false, joinsByItself = true) })
    }

    @Test
    fun `with the phone in hand a dash the phone had joined by itself is asked for once a scan shows it`() {
        assertEquals(34.0 to 49.0, worst { Ride(30, it, known = false) })
        assertEquals(33.5 to 48.5, worst { Ride(30, it, known = false, joinsByItself = true) })
        assertEquals(0L, tenMinutes { Ride(30, it, known = false) }.emptyMs)
    }

    @Test
    fun `Android 10 opens its window once, with the dash there, and nobody has to tap it`() {
        for (inUse in listOf(inHand, pocket)) assertEquals(38.0 to 53.0, worst { Ride(29, it, inUse) })
        val ride = tenMinutes { Ride(29, it) }
        assertEquals(1 to 0L, ride.windows to ride.emptyMs)
        assertEquals(33.5 to 48.5, worst { Ride(29, it, known = false, joinsByItself = true) })
    }

    @Test
    fun `whenever the rider unlocks the phone, no window is there for a dash that is off`() {
        for (sdk in listOf(29, 30)) for (known in listOf(true, false)) for (unlockS in 0..600) {
            val ride = tenMinutes { Ride(sdk, it, { at -> at >= unlockS * 1_000L }, known = known) }
            assertEquals("Android API $sdk, known $known, unlocked $unlockS s after the loss", 0L, ride.emptyMs)
        }
    }

    @Test
    fun `nor with the phone on another Wi-Fi, also when the first scan there brings no list`() {
        for (sdk in listOf(29, 30)) for (lost in 0..1) for (unlockS in 0..120) {
            val ride = tenMinutes { Ride(sdk, it, { at -> at >= unlockS * 1_000L }, elsewhere = true, lostScans = lost) }
            assertEquals("Android API $sdk, $lost scans lost, unlocked $unlockS s after the loss", 0 to 0L, ride.kicks to ride.emptyMs)
        }
    }

    @Test
    fun `a dash back at another address takes one tap, and the window comes with the dash in it`() {
        assertEquals(43.0 to 58.0, worst { Ride(29, it, backAt = OTHER, tapMs = 5_000L) })
        assertEquals(27.0 to 58.0, worst { Ride(30, it, backAt = OTHER, tapMs = 5_000L) })
        for (sdk in listOf(29, 30)) {
            val ride = tenMinutes { Ride(sdk, it, backAt = OTHER, tapMs = 5_000L) }
            assertEquals(1 to 0L, ride.windows to ride.emptyMs)
        }
    }

    @Test
    fun `the rider has two minutes for that tap, and a window left unanswered is followed by shorter ones`() {
        for (sdk in listOf(29, 30)) {
            val late = tenMinutes { Ride(sdk, it, backAt = OTHER, tapMs = 110_000L) }
            assertEquals(1 to 0, late.windows to late.leftovers)
            val never = Ride(sdk, 60_000L, backAt = OTHER).also { assertNull(it.wait(limitMs = 5 * 60_000L)) }
            assertEquals("Android API $sdk: 2 min, and 30 s every 60 to 90 s", 3, never.leftovers)
        }
    }

    @Test
    fun `a phone on another Wi-Fi leaves it only for a dash that a scan has just shown`() {
        for (inUse in listOf(inHand, pocket)) {
            assertEquals(33.5 to 48.5, worst { Ride(30, it, inUse, elsewhere = true) })
            assertEquals(0, tenMinutes { Ride(30, it, inUse, elsewhere = true) }.kicks)
        }
    }

    @Test
    fun `with the location off, where no scan says anything, the dash is asked for all the same`() {
        assertEquals(11.5 to 42.5, worst { Ride(30, it, pocket, location = false) })
        assertEquals(11.5 to 55.5, worst { Ride(30, it, location = false) })
        assertEquals(24.0 to 55.0, worst { Ride(29, it, pocket, location = false) })
        assertEquals(54.0 to 124.5, worst { Ride(29, it, location = false) })
        assertEquals(40.0 to 55.0, worst { Ride(29, it, location = false, joinsByItself = true) })
        assertEquals(46.0 to 51.0, worst { Ride(30, it, location = false, known = false, joinsByItself = true) })
        assertTrue("the window is there two fifths of the time at most", tenMinutes { Ride(29, it, location = false) }.emptyMs <= 240_000L)
        assertEquals(30_000L, tenMinutes { Ride(30, it, location = false) }.emptyMs)
    }

    @Test
    fun `with the location off a dash at another address is asked for by its name within some three minutes, for the rider to tap`() {
        for (sdk in listOf(29, 30)) assertTrue(Ride(sdk, 20_000L, backAt = OTHER, location = false, tapMs = 5_000L).wait()!! < 200_000L)
    }

    @Test
    fun `in the pocket a phone that joins the dash by itself does it at another address too`() {
        assertEquals(33.5 to 48.5, worst { Ride(29, it, pocket, backAt = OTHER, joinsByItself = true) })
        assertEquals(52.5 to 34.5, worst { Ride(30, it, pocket, backAt = OTHER, joinsByItself = true) })
    }

    @Test
    fun `in the pocket a dash at another address waits for the rider, and is asked for soon after the phone is in hand`() {
        for (sdk in listOf(29, 30)) {
            assertNull(Ride(sdk, 60_000L, pocket, backAt = OTHER, tapMs = 5_000L).wait())
            val afterTheUnlock = (300L..470L).map { it * 1_000L }.maxOf { unlock ->
                Ride(sdk, 60_000L, { at -> at >= unlock }, backAt = OTHER, tapMs = 5_000L).wait()!! - (unlock - 60_000L)
            }
            assertEquals(30.0, afterTheUnlock / 1_000.0, 0.0)
        }
    }

    /**
     * Ligar tapped with the ignition off, for a dash the rider let REau join before: a start that finds it away ends at once, the projection starts again at
     * its own pace, and the dash showing up in the scan cuts the pause. How long, in seconds, from the dash on the air ([backMs]) to its Wi-Fi.
     */
    private fun firstJoin(sdk: Int, backMs: Long): Double {
        var now = 0L
        var askedAt = -LONG_AGO
        var listAt = 0L
        var failedAt = 0L
        var due = 0L
        var tries = 0
        val pin = AccessPointPin(sdk, ApprovedAddresses())
        val turn = WindowTurn(pin, WindowGate { now }) { everyMs ->
            if (now - askedAt >= everyMs) askedAt = now
            now - askedAt < DashWindow.SCAN_WAIT_MS
        }
        while (true) {
            if (now - askedAt == SCAN_MS) listAt = now
            val seen = listAt - 1_000 >= backMs
            val cut = tries > 0 && DashJoin.cutsPauseOnSighting(false, false, seen, now - failedAt, null)
            if (now >= due || cut) {
                val dash = listOf(ApSeen(DASH, -50, (BOOT_MS + listAt) * 1_000)).filter { seen }
                val facts = AskFacts(dash, seen, tappable = true, windowOk = true, elsewhere = false, joinBegun = false, (BOOT_MS + now) * 1_000)
                val asks = turn.hold(facts, byName = false, reconnection = false, joining = false) == null
                if (asks) return (now + JOIN_MS + (if (sdk == DashWindow.ALWAYS_SHOWN_SDK) SCAN_MS else 0L) - backMs) / 1_000.0
                failedAt = now
                due = now + ProjectionMachine.dashRetryDelayMs(++tries, now)
            }
            now += DashJoin.WATCH_PERIOD_MS
        }
    }

    @Test
    fun `Ligar before the ignition finds the dash within a scan every 30 s, and every minute after five`() {
        fun worst(sdk: Int, offS: IntRange) = (offS.first * 2..offS.last * 2).maxOf { firstJoin(sdk, it * 500L) }
        assertEquals(listOf(33.5, 33.5, 63.5), listOf(5..150, 185..290, 330..900).map { worst(30, it) })
        assertEquals(listOf(37.5, 37.5, 67.5), listOf(5..150, 185..290, 330..900).map { worst(29, it) })
    }

    private val inHand = { _: Long -> true }
    private val pocket = { _: Long -> false }

    private companion object {
        const val NAME = "RE_TEST"
        const val DASH = "one address"
        const val OTHER = "another address"
        const val BOOT_MS = 10_000_000L
        const val LONG_AGO = 20 * 60_000L
        const val SCAN_MS = 4_000L
        const val OWN_LOOK_MS = 5_000L
        const val OWN_LOOK_EVERY_MS = 20_000L
        const val JOIN_MS = 3_000L
    }
}
