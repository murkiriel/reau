package com.reau.app.dash

import com.reau.app.service.ProjectionMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ignition cycles on Android 10 to 12: how long after the dash is back on the air its Wi-Fi is joined, and what of Android's window the rider sees:
 * with the dash off, and its word that REau gave up. The rules are the app's own ([AccessPointPin], [WindowTurn], [WindowGate], [DashWindow],
 * [ReconnectPace], [DashJoin]); the phone and the manager's pace around them are a model (a scan takes 4 s if not said, a join 3 s, and a phone that joins the dash
 * by itself does it from any scan or, with the screen off on Android 11 and 12, from its own look every 20 s), so the times are what the rules allow at
 * worst, not a measurement. Every name and address is made up.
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
        /** The dash starts once more at this moment, at a third address. */
        private val movesMs: Long = Long.MAX_VALUE,
        /** The rider taps Ok this long after seeing Android's word that REau gave up; null: never. */
        private val okMs: Long? = null,
        /** Under Android's window is REau; if not, another app, and nothing tells that the window is gone. */
        private val overReau: Boolean = true,
        /** The first tap on Connect of all, if it takes longer than [tapMs]. */
        private val firstTapMs: Long? = tapMs,
        /** Android no longer has the approval that REau kept from another process: it opens its window for that address too. */
        private val lost: Boolean = false,
        /** The phone's internet comes through Bluetooth or a cable, so Android makes no scan of its own: only its window's, and REau's. */
        private val frozen: Boolean = false,
        /** How long a scan takes, REau's or the phone's own: some 3 s on a phone with 2.4 GHz alone, more on one that has other bands to go through. */
        private val scanMs: Long = SCAN_MS,
        /** The phone ends the scan under way to begin a join, as Android 11 and 12 ask of it every time; some refuse, and the scan goes on. */
        private val cutsScans: Boolean = false,
    ) {
        private var now = 0L
        private val pin = AccessPointPin(sdk, ApprovedAddresses().also { if (known) it.add(DASH, named = !lost) })
        private val gate = WindowGate { now }
        private val turn = WindowTurn(pin, gate, ::askForScan)

        // The list: from before the ride until a scan of REau's, of the window's or of the phone's own.
        private var listAt = -LONG_AGO
        private var listed: String? = DASH
        private var askedAt = -LONG_AGO
        private var ownScanAt: Long? = null

        // When the list of the scan that REau asked for is due; null when none is.
        private var scanAt: Long? = null

        // When the last pause began, or the loss.
        private var pausedAt = 0L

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

        // Android's window, also behind the lock: whether it is there, when it scans next, since when the rider sees the dash in it, and since when its word that
        // REau gave up is in its place, which no request takes away.
        private var window = false
        private var windowScanAt = 0L
        private var dashSeenAt: Long? = null
        private var wordAt: Long? = null
        private var tapped = false

        // How many times REau got to the front, now and when the last request went out, and when the manager's watch saw the window gone.
        private var fronts = 0
        private var frontsThen = 0
        private var goneAt: Long? = null

        /** The windows that came before the rider, for how long with the dash off, and the requests that cut another Wi-Fi with the dash off. */
        var windows = 0
        /** The windows that opened behind the lock, and the times Android's word that REau gave up came before the rider. */
        var unseen = 0
        var words = 0
        var emptyMs = 0L
        var kicks = 0

        private fun us(ms: Long) = (BOOT_MS + ms) * 1_000

        private fun onAir(at: Long): String? = if (at >= movesMs) THIRD else backAt.takeIf { at >= backMs }

        private fun askForScan(everyMs: Long): Boolean {
            if (now - askedAt >= everyMs) {
                askedAt = now
                scanAt = now + scanMs
            }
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
            val scanAwaited = present != true && !elsewhere && scanOnItsWay() && listAt < askedAt
            val windowCame = DashWindow.looksByItself(us(listAt), BOOT_MS + since, (BOOT_MS + askedAt).takeIf { location })
            val windowOk = tappable && !gate.waiting() && !scanOnItsWay()
            return AskFacts(seen, present, tappable, windowOk, elsewhere, joinBegun = false, us(now), scanAwaited, windowCame)
        }

        /** Android was told to let REau in at the dash's first address, once. */
        private fun opensAWindow() = sdk == DashWindow.ALWAYS_SHOWN_SDK || pin.out != DASH || lost

        /** The request out is over, or let go: Android's word takes the place of its window if the rider has it before the eyes. */
        private fun letGo() {
            if (out && opensAWindow() && window && inUse(now)) word()
            out = false
        }

        private fun word() {
            if (wordAt == null) words++
            wordAt = wordAt ?: now
        }

        private fun request() {
            if (out && windowOpened()) gate.leftUp(seen = inUse(now))
            letGo()
            if (gate.unanswered() && cameBack()) gate.gone()
            held = turn.hold(facts(), byName = false, reconnection = true, joining = selfAt != null) != null
            if (held) return
            turn.goes(facts(), byName = false)
            out = true
            since = now
            joinAt = null
            goneAt = null
            frontsThen = fronts
            timeout = turn.waitMs(RECONNECT_TIMEOUT, heard = true)
            if (opensAWindow()) {
                window = true
                windowScanAt = now + SCAN_MS
                if (!inUse(now)) unseen++ else if (wordAt == null) windows++
            } else {
                selfAt = null
                if (elsewhere && onAir(now) == null) kicks++
                if (cutsScans) { // the join is tried at once, with the dash there or not
                    scanAt = null
                    ownScanAt = null
                }
            }
            answer()
        }

        /** Android's side of the request out: the join of an approved address, tried every 5 s, or the window, which scans again 10 s after each scan. */
        private fun answer() {
            if (joinAt != null) return
            if (!opensAWindow()) {
                if ((now - since) % 5_000 == 0L && onAir(now) == DASH) joinAt = now + JOIN_MS
                return
            }
            if (now == windowScanAt) {
                windowScanAt = now + 10_000 + SCAN_MS
                scanned()
                if (listed == DASH && pin.out == DASH && !lost) joinAt = now + JOIN_MS
            }
            val seen = visible() && listAt > since && listAt >= unlockedAt && listed != null && (pin.out == null || pin.out == listed)
            dashSeenAt = if (seen) dashSeenAt ?: now else null
            val after = if (tapped) tapMs else firstTapMs
            if (joinAt == null && after != null && dashSeenAt?.let { now - it >= after } == true) {
                tapped = true
                joinAt = now + JOIN_MS
            }
        }

        private fun visible() = window && wordAt == null && inUse(now)

        private fun shown() = sdk == DashWindow.ALWAYS_SHOWN_SDK || pin.out == null || listAt > since

        private fun windowOpened() = !pin.outSilent && shown()

        private fun windowWaits() = joinAt == null && windowOpened()

        private fun end() {
            val end = DashWindow.end(now - since, timeout, true, if (joinAt == null) 0L else 1L, inUse(since) && inUse(now), shown()).takeIf { !pin.outSilent }
            if (end != null) gate.ended(end) else if (windowOpened()) gate.leftUp()
            letGo()
            due = now + ReconnectPace.pauseMs(now)
            joinAt = null // a join, or a tap, that comes too late goes with its request
            endedAt = now
            if (opensAWindow()) return
            // With the screen on, Android scans at once when a request that had it joining ends (WifiConnectivityManager); if not, REau asks for it.
            if (inUse(now) && !frozen) ownScanAt = now + scanMs
            val tooShort = !inUse(now) && due - now == RECONNECT_DELAY
            val byItself = DashWindow.looksByItself(us(listAt), BOOT_MS + pausedAt, (BOOT_MS + askedAt).takeIf { location })
            pausedAt = now
            if (tooShort || !byItself) askForScan(DashWindow.scanEveryMs(0L))
        }

        private fun cameBack() = inFront() && fronts != frontsThen

        private fun inFront() = overReau && !window && inUse(now)

        // Since when the phone is unlocked, whether REau was in front at the step before, and when the rider tapped Ok.
        private var unlockedAt = 0L
        private var wasInFront = false
        private var okAt = 0L

        /** From the rider's tap on Ok to now. */
        fun sinceOkMs() = now - okAt

        /**
         * The rider's side: the unlock, at which a phone on no Wi-Fi scans, as it does when the screen comes on, and which finds the window as it was, under a
         * request, or with none Android's word; and the tap on Ok, which closes the window whatever request is out by then.
         */
        private fun rider() {
            val unlocked = inUse(now) && !inUse(now - DashJoin.WATCH_PERIOD_MS)
            if (unlocked) {
                unlockedAt = now
                windowScanAt = now + SCAN_MS
                if (!elsewhere && !frozen) ownScanAt = now + scanMs
                if (window && !(out && opensAWindow())) word()
                if (visible() && since < now) windows++
            }
            if (okMs != null && inUse(now) && wordAt?.let { now - maxOf(it, unlockedAt) >= okMs } == true) {
                window = false
                wordAt = null
                okAt = now
            }
            if (inFront() && !wasInFront) fronts++
            wasInFront = inFront()
        }

        /** The manager's watch over the window: REau in front again, twice in a row, asks for it anew. */
        private fun asksForTheWindow(): Boolean {
            val firstLookMs = if (pin.outScans) DashWindow.NOTICE_AFTER_SCAN_MS else DashWindow.NOTICE_AFTER_MS
            val gone = out && windowWaits() && cameBack()
            val again = gone && goneAt?.let { now - it >= DashWindow.BACK_FOR_MS } == true
            val looks = now - since >= firstLookMs && (now - since - firstLookMs) % DashWindow.NOTICE_AFTER_MS == 0L
            if (!gone) goneAt = null else if (looks) goneAt = goneAt ?: now
            if (again) {
                out = false
                gate.gone()
            }
            return again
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
            if (now == ownScanAt || (location && now == scanAt && lostScans-- <= 0)) scanned()
            looksByItself()
            rider()
            if (out) answer()
            if (out && now - since >= timeout && joinAt?.let { now >= it } != true) end()
            if (refiles()) {
                refiledAt = now
                request()
            } else if (asksForTheWindow() || held || (!out && now >= due)) {
                request()
            }
            if (out && opensAWindow() && visible() && onAir(now) == null) emptyMs += DashJoin.WATCH_PERIOD_MS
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
            assertEquals(11.5 to 34.5, worst { Ride(sdk, it, pocket) })
            assertEquals(0, tenMinutes { Ride(sdk, it) }.windows)
        }
    }

    @Test
    fun `in the pocket a dash that only the phone had joined is left to the phone, with no request in its way`() {
        assertEquals(null to null, worst { Ride(30, it, pocket, known = false) })
        assertEquals(23.5 to 23.5, worst { Ride(30, it, pocket, known = false, joinsByItself = true) })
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
    fun `the rider has ten minutes for that tap, two on Android 10, and finds the window there after a while with the phone locked`() {
        for ((sdk, limitS) in listOf(29 to 120, 30 to 600)) {
            val late = tenMinutes { Ride(sdk, it, backAt = OTHER, tapMs = (limitS - 10) * 1_000L) }
            assertEquals("Android API $sdk", 1 to 0, late.windows to late.words)
            // Seen in the window for a few seconds after the first scan that has the dash, not tapped, and the phone locked again.
            fun glance(lockedS: Int) = Ride(sdk, 60_000L, { it < 80_000L || it >= 80_000L + lockedS * 1_000L }, backAt = OTHER, tapMs = 12_000L, okMs = 5_000L)
            for (lockedS in 1..limitS - 45) {
                val ride = glance(lockedS).also { it.wait(20 * 60_000L) }
                assertEquals("Android API $sdk, locked for $lockedS s", 2 to 0, ride.windows to ride.words)
            }
            val gone = glance(limitS + 60)
            assertTrue("Android's word meets the rider then, and one more window comes", gone.wait(20 * 60_000L) != null && gone.words == 1)
        }
    }

    @Test
    fun `once Android's word that REau gave up is tapped away, the next window comes in seconds over REau, and over another app in a minute and a half`() {
        /** From Ok to the window at worst, in seconds, whenever Ok is tapped. It takes 4 s more to show the dash, the rider 30 s to tap and the phone 3 s to join. */
        fun worst(sdk: Int, overReau: Boolean) = (1..180).maxOf { okS ->
            // The window is up for one address, and not tapped yet, when the dash starts anew at another.
            val ride = Ride(sdk, 60_000L, backAt = OTHER, movesMs = 90_000L, tapMs = 30_000L, okMs = okS * 1_000L, overReau = overReau)
            val what = "Android API $sdk, Ok after $okS s, over REau $overReau"
            assertTrue(what, ride.wait(20 * 60_000L) != null)
            assertEquals(what, 1, ride.words)
            ride.sinceOkMs() / 1_000.0 - 37
        }
        assertEquals(listOf(10.0, 7.0), listOf(29, 30).map { worst(it, overReau = true) })
        assertEquals(listOf(90.0, 90.0), listOf(29, 30).map { worst(it, overReau = false) })
    }

    @Test
    fun `a tap so late that its request ends in the middle of the join leaves the next window hidden for no longer than that`() {
        for ((sdk, limitS) in listOf(29 to 120, 30 to 600)) for (lateMs in listOf(500L, 1_500L, 2_500L)) {
            val sinceOk = (1..60).map { okS ->
                val late = limitS * 1_000L - SCAN_MS - lateMs
                val ride = Ride(sdk, 60_000L, backAt = OTHER, tapMs = 5_000L, okMs = okS * 1_000L, overReau = false, firstTapMs = late)
                val what = "Android API $sdk, tapped $lateMs ms before the end, Ok after $okS s"
                assertTrue(what, ride.wait(20 * 60_000L) != null)
                assertEquals(what, 1, ride.words)
                ride.sinceOkMs() / 1_000.0 - 12
            }
            assertTrue("Android API $sdk, tapped $lateMs ms before the end: ${sinceOk.max()}", sinceOk.max() <= 90.0)
        }
    }

    @Test
    fun `an approval that Android has lost costs one tap, in a window that waits for it`() {
        // A rider who takes 20 s to tap Connect and 5 s to tap Ok, with REau under the window and with another app.
        for ((overReau, limitS) in listOf(true to 53.5, false to 136.5)) {
            assertEquals(limitS, worst(5..150) { Ride(30, it, lost = true, tapMs = 20_000L, okMs = 5_000L, overReau = overReau) })
        }
    }

    @Test
    fun `in the pocket an approval that Android has lost opens few windows, and the unlock finds one with the dash in it`() {
        for (sdk in listOf(30, 32)) {
            val unlocks = 300..600
            val rides = unlocks.map { unlockS -> Ride(sdk, 60_000L, { it >= unlockS * 1_000L }, lost = true, tapMs = 5_000L, okMs = 5_000L) }
            for ((ride, unlockS) in rides.zip(unlocks)) assertTrue(ride.wait(20 * 60_000L)!! < unlockS * 1_000L)
            assertTrue("Android API $sdk: ${rides.maxOf { it.unseen }} windows", rides.maxOf { it.unseen } <= 15)
            val words = rides.count { it.words > 0 }
            assertTrue("Android API $sdk: Android's word met the rider in $words of ${rides.size}", words * 4 < rides.size)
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
        assertEquals(40.0 to 124.5, worst { Ride(29, it, location = false) })
        assertEquals(40.0 to 55.0, worst { Ride(29, it, location = false, joinsByItself = true) })
        assertEquals(46.0 to 51.0, worst { Ride(30, it, location = false, known = false, joinsByItself = true) })
        assertTrue("the window is there two fifths of the time at most", tenMinutes { Ride(29, it, location = false) }.emptyMs <= 240_000L)
        assertEquals(30_000L, tenMinutes { Ride(30, it, location = false) }.emptyMs)
    }

    @Test
    fun `with the location off a dash at another address is asked for by its name within some four minutes, for the rider to tap`() {
        for (sdk in listOf(29, 30)) for (backS in 10..150) for (overReau in listOf(true, false)) {
            val wait = Ride(sdk, backS * 1_000L, backAt = OTHER, location = false, tapMs = 5_000L, okMs = 5_000L, overReau = overReau).wait()
            assertTrue("Android API $sdk, back after $backS s, over REau $overReau: $wait", wait != null && wait < 240_000L)
        }
    }

    @Test
    fun `with the phone's internet through a network that stops Android's own scans, a dash at another address is found by REau's`() {
        for (sdk in listOf(30, 32)) {
            assertEquals(55.0 to 58.0, worst { Ride(sdk, it, backAt = OTHER, tapMs = 5_000L, frozen = true) })
            assertEquals("at the same address, as with Android's own", 11.5 to 34.5, worst { Ride(sdk, it, frozen = true) })
            val ride = tenMinutes { Ride(sdk, it, backAt = OTHER, tapMs = 5_000L, frozen = true) }
            assertEquals(1 to 0L, ride.windows to ride.emptyMs)
        }
    }

    @Test
    fun `a dash at another address is found also when a scan takes longer than the pause and the next request would cut it`() {
        for (scanMs in listOf(4_000L, 4_500L, 6_000L, 7_000L)) for (frozen in listOf(true, false)) {
            val worst = worst { Ride(30, it, backAt = OTHER, tapMs = 5_000L, frozen = frozen, scanMs = scanMs, cutsScans = true) }
            val what = "a scan of $scanMs ms, Android's own ${if (frozen) "stopped" else "running"}: $worst"
            assertTrue(what, listOf(worst.first, worst.second).all { it != null && it < 90.0 })
        }
    }

    @Test
    fun `in the pocket a phone that joins the dash by itself does it at another address too`() {
        assertEquals(33.5 to 48.5, worst { Ride(29, it, pocket, backAt = OTHER, joinsByItself = true) })
        assertEquals(51.5 to 33.5, worst { Ride(30, it, pocket, backAt = OTHER, joinsByItself = true) })
    }

    @Test
    fun `in the pocket a dash at another address waits for the unlock, and then for one tap in a window that Android's word does not hide`() {
        /** At worst, in seconds, from the unlock to the dash's Wi-Fi with a tap 5 s after the window shows it, the dash back [backS] s after the loss. */
        fun worst(sdk: Int, backS: Int): Double {
            val never = Ride(sdk, backS * 1_000L, pocket, backAt = OTHER, tapMs = 5_000L).also { assertNull(it.wait()) }
            assertEquals("Android API $sdk: no window behind the lock", 0, never.unseen)
            return (0..backS + 600).maxOf { unlockS ->
                val ride = Ride(sdk, backS * 1_000L, { at -> at >= unlockS * 1_000L }, backAt = OTHER, tapMs = 5_000L)
                val wait = ride.wait(20 * 60_000L)!!
                val what = "Android API $sdk, back after $backS s, unlocked $unlockS s after the loss"
                assertEquals(what, listOf(1, 0, 0), listOf(ride.windows, ride.unseen, ride.words))
                if (unlockS < backS) 0.0.also { assertTrue(what, wait < 36_000L) } else wait / 1_000.0 - (unlockS - backS)
            }
        }
        assertEquals(listOf(16.5, 16.5), listOf(60, 255).map { worst(29, it) })
        assertEquals("the list may be old, and one scan comes first", listOf(19.5, 19.5), listOf(60, 255).map { worst(30, it) })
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
        const val THIRD = "a third address"
        const val BOOT_MS = 10_000_000L
        const val LONG_AGO = 20 * 60_000L
        const val SCAN_MS = 4_000L
        const val OWN_LOOK_MS = 5_000L
        const val OWN_LOOK_EVERY_MS = 20_000L
        const val JOIN_MS = 3_000L
    }
}
