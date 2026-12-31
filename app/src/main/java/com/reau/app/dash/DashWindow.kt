package com.reau.app.dash

import com.reau.app.dash.DashSsid.matchesPendingSsid

/** How a request that had Android's "Connect to device" window up ended without the dash: the rider closed it, or nobody answered. */
internal enum class WindowEnd { DISMISSED, UNANSWERED }

/** Why no request is made for now, in the log's words. */
internal enum class WindowHold(val words: String) {
    DASH_AWAY("the dash is not in the Wi-Fi scan"),
    CANCELLED("Android's window was closed"),
    UNANSWERED("Android's window was not answered"),
    WORD("Android's word that REau gave up is in the window's place"),
    LOCKED("the screen is off or locked, and Android's window needs the rider"),
    SCANNING("the Wi-Fi scan just asked for has not come"),
    JOINING("the phone is joining the dash's Wi-Fi by itself"),
    LOOKING("one more look, in case the phone joins the dash by itself"),
}

/**
 * Android 10 to 12 open the "Connect to device" window at each request that does not name an access point the rider let REau join before, and
 * Android 10 at every one; Android 13 asks only once for a name, so nothing here applies there. On 10 to 12 the request names the address
 * ([AccessPointPin]), and none is made while it would only open the window for a dash that is not there, or with nobody to see it ([WindowTurn]).
 *
 * A request that ends, or is let go, under its window leaves Android's word that the app gave up, and so does one that ended behind the lock when the
 * phone is unlocked. Until that is tapped away no other request shows its window, and REau is not told that it was: at most that REau itself is back in
 * front ([com.reau.app.service.FrontNow]). So a request is left out for as long as the rider may need ([TAP_WAIT_MS]) and, with one of those words
 * likely on the screen, asked again soon ([SWALLOWED_WAIT_MS]). One that REau lets go under the rider's eyes is not followed by another before he has had the
 * time to tap that word away ([WindowGate.AFTER_WORD_MS]). A window that was tapped and is behind another screen when its request ends hears of nothing: it
 * stays at "connecting", with no button, and Android brings it back like that at the next request that needs one ([FLUSH_WAIT_MS]).
 */
internal object DashWindow {
    const val LAST_SDK = 32

    /** Android 10 shows its window at every request; it closes by itself when the address was approved before. */
    const val ALWAYS_SHOWN_SDK = 29

    fun applies(sdk: Int): Boolean = sdk <= LAST_SDK

    /** How old a sighting may be for its address to be asked for with the phone on another Wi-Fi: the age at which the dash still counts as there. */
    const val PIN_FRESH_MS = DashJoin.SIGHTING_FRESH_MS

    /** The entries of one scan are at most this far apart. */
    const val SAME_SCAN_MS = DashStuck.MISSED_BY_MS

    /**
     * A list whose newest entry of any network is older than this says nothing: the phone has not scanned. One scan of REau's that brings no list
     * ([scanEveryMs]) fits in it; at the second the dash is asked for without waiting for scans.
     */
    const val STALE_LIST_MS = 100_000L

    /** How long a scan asked for may take to bring its list. */
    const val SCAN_WAIT_MS = 10_000L

    /**
     * How long a request that names an address waits in hand with a list that says nothing (the location is off): time for one scan of Android's and the
     * join. The window may well be empty, and the next request, which may need no tap, is only [WindowGate.AFTER_SILENCE_MS] away.
     */
    const val BLIND_WAIT_MS = 20_000

    /** How long a request waits in hand with the dash there and only the rider's tap missing, on a phone whose joins are heard. */
    const val TAP_WAIT_MS = 600_000

    /** The same once a window was left behind ([WindowGate.unanswered]): this one may be hidden by Android's word, which goes at a moment nobody tells. */
    const val SWALLOWED_WAIT_MS = 60_000

    /**
     * The same when that window has likely no button left ([LeftWindow.stuck]): its request ends with it in front, so it turns into Android's word that REau gave
     * up, which has one, and the next request opens a new window. A join that needs no tap fits in it.
     */
    const val FLUSH_WAIT_MS = 10_000

    /** How long the dash may be away under a window that waits for the tap before its request is let go: while that is out, Android looks for the dash every 10 s. */
    const val DESERTED_AFTER_MS = 60_000L

    /**
     * How long REau is back in front before the window of the request out is taken as gone. By then a tap on Cancel has ended the request, and one on Connect may have
     * begun its join. On Android 10 the Cancel of "no device found" ends nothing: it only closes the window, which is then asked for anew.
     */
    const val BACK_FOR_MS = 1_000L

    /** How long into a request with no join begun the rider is told to look for Android's window. */
    const val NOTICE_AFTER_MS = 3_000L

    /** The same for a request that scans before it joins by itself ([AccessPointPin.outScans]): its window closes with nobody's help, if it is to. */
    const val NOTICE_AFTER_SCAN_MS = 9_000L

    /**
     * Under a window that waits for the tap Android looks for the dash every 10 s, for the few seconds of a scan, and stops at the tap or with the screen off. With no
     * scan of its own for this long nothing says any longer that nobody tapped it.
     */
    const val SCANS_STOP_MS = 25_000L

    /** A join begun this soon into a request that named the address was nobody's tap: the window was skipped. */
    const val SKIPPED_WITHIN_MS = 3_000L

    /** Below this an end is Android refusing the request, not a tap on Cancel. */
    const val TAP_MIN_MS = 1_500L

    /**
     * The looks in a row, one each [DashJoin.WATCH_PERIOD_MS], with nothing against a reconnection that may open the window before it goes out. A
     * phone that joins the dash by itself starts within half a second of the scan that shows it.
     */
    const val CLEAR_LOOKS = 2

    private const val EXPIRY_SLACK_MS = 1_000L
    private const val MICROS_PER_MILLI = 1_000L

    /** Those of [seen] that are of the newest scan with the dash in it; none when it is over [maxAgeMs] old. */
    fun newestScan(seen: List<ApSeen>, nowUs: Long, maxAgeMs: Long = Long.MAX_VALUE): List<ApSeen> {
        val known = seen.filter { it.address.isNotBlank() && it.timestampUs in 1..nowUs }
        val newest = known.maxOfOrNull { it.timestampUs } ?: return emptyList()
        val tooOld = (nowUs - newest) / MICROS_PER_MILLI > maxAgeMs
        return if (tooOld) emptyList() else known.filter { newest - it.timestampUs <= SAME_SCAN_MS * MICROS_PER_MILLI }
    }

    /** The dash's address in the newest scan that has it, so that one it had before a restart is not asked for; the strongest, if there are several. */
    fun address(seen: List<ApSeen>, nowUs: Long, maxAgeMs: Long = Long.MAX_VALUE): String? =
        newestScan(seen, nowUs, maxAgeMs).maxByOrNull { it.level }?.address

    /**
     * Whether the scan says the dash is there, or null when the list says nothing: unreadable or empty (as with the location off), or older than
     * [STALE_LIST_MS] or than the loss of the dash's Wi-Fi at [lostAtUs] (0: none). Seen within [DashJoin.SIGHTING_FRESH_MS] it is there, but not
     * by a sighting from before the loss, which is the dash that went. It is away when the newest scan does not have it; one that has it and has
     * grown old says nothing.
     */
    fun presence(seen: List<ScanSeen>?, wantedSsid: String, wantedIsPrefix: Boolean, nowUs: Long, lostAtUs: Long = 0L): Boolean? {
        if (seen.isNullOrEmpty()) return null
        val since = seen.filterNot { it.timestampUs in 1..lostAtUs && matchesPendingSsid(it.ssid, wantedSsid, wantedIsPrefix) }
        if (DashJoin.seenRecently(since, wantedSsid, wantedIsPrefix, nowUs)) return true
        val notBeforeUs = maxOf(lostAtUs + 1, nowUs - STALE_LIST_MS * MICROS_PER_MILLI)
        return if (DashStuck.vanishedFromList(seen, wantedSsid, wantedIsPrefix, nowUs, notBeforeUs)) false else null
    }

    /**
     * What a request that ended "unavailable" after [tookMs] of [timeoutMs] says of Android's window; null when it says nothing of it. Only on a
     * phone whose joins are heard with none begun under the request, and with the screen [tappable] (on and unlocked) from beginning to end. A
     * whole wait counts only when the window was [surelyShown]: a named address that Android had approved opens none, and a dash that is off ends the same way.
     * Android 12 ends such a request before its time, a few tries into a dash that is off: no tap on Cancel either, when [noneCame] (the list can be read
     * and has no scan since the request, which is the first thing a window does).
     */
    @Suppress("LongParameterList") // one decision with its facts
    fun end(
        tookMs: Long,
        timeoutMs: Int,
        joinsHeard: Boolean,
        joinsBegun: Long,
        tappable: Boolean,
        surelyShown: Boolean,
        noneCame: Boolean = false,
    ): WindowEnd? = when {
        !tappable || !joinsHeard || joinsBegun != 0L -> null
        !cutShort(tookMs, timeoutMs) -> WindowEnd.UNANSWERED.takeIf { surelyShown }
        noneCame && tookMs >= SCAN_WAIT_MS -> null
        tookMs >= TAP_MIN_MS -> WindowEnd.DISMISSED
        else -> null
    }

    /** Android ended, after [tookMs], a request it had been given [timeoutMs] for. */
    fun cutShort(tookMs: Long, timeoutMs: Int): Boolean = tookMs < timeoutMs - EXPIRY_SLACK_MS

    /**
     * The least between two scans asked for with the dash away for [awayMs]. Android allows 4 in 2 minutes to a foreground service; from 3 minutes
     * on it is the pace the requests themselves have ([ReconnectPace]).
     */
    fun scanEveryMs(awayMs: Long): Long = if (awayMs < ReconnectPace.BACKOFF_AFTER_MS) 30_000L else 45_000L

    /**
     * Whether Android has looked at the air by itself since [sinceMs]: the newest entry of its list ([newestUs]) is from after that, and not from the scan that
     * REau asked for at [askedMs] (null: none that Android took). While the phone's internet comes through a network that Android values above Wi-Fi, it does
     * not: Bluetooth or a cable on 11, a cable on 12. Its list then stays as it was for as long as that lasts, with the dash at an address it may have left.
     */
    fun looksByItself(newestUs: Long, sinceMs: Long, askedMs: Long?): Boolean =
        newestUs > maxOf(sinceMs, askedMs?.plus(SCAN_WAIT_MS) ?: 0L) * MICROS_PER_MILLI

    /** Whether a network has an address of its own to send from: any IPv4 that is not loopback nor made up by the phone (169.254). */
    fun hasLocalAddress(addresses: List<java.net.InetAddress>): Boolean =
        addresses.any { it is java.net.Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isAnyLocalAddress }
}

/**
 * Whether a request that may open Android's window is made now on Android 10 to 12. No: while the scan says the dash is not there, and for up to a
 * minute after the window was closed, left unanswered or taken from before the rider, while the screen could show it again. The dash leaving the scan ends that wait, so that one
 * that comes back is asked for at once, at another address with no scan in between too ([moved]); so do a join and the rider switching off. The ten seconds for Android's word go on
 * with the dash away too: it is on the screen all the same. It also says whether a window of an earlier request, or Android's word that
 * REau gave up, is likely still there ([left]). The clock is given.
 */
internal class WindowGate(val left: LeftWindow = LeftWindow(), private val nowMs: () -> Long) {
    private var until = 0L
    private var why = WindowHold.CANCELLED
    private var awaySince: Long? = null

    /** The wait that a request ending in [end] starts, in ms. */
    @Synchronized
    fun ended(end: WindowEnd): Long {
        val closed = end == WindowEnd.DISMISSED
        val wait = if (closed) AFTER_CANCEL_MS else AFTER_SILENCE_MS
        left.word = !closed
        why = if (closed) WindowHold.CANCELLED else WindowHold.UNANSWERED
        until = nowMs() + wait
        return wait
    }

    /**
     * A request was let go, or ended with the phone locked, under a window nobody had answered. That starts no wait, unless REau let it go with the phone in use
     * ([seen]): asked for at once, the next window would be lost behind Android's word, which the rider has yet to tap away.
     */
    @Synchronized
    fun leftUp(seen: Boolean = false) {
        left.word = true
        if (!seen) return
        why = WindowHold.WORD
        until = nowMs() + AFTER_WORD_MS
    }

    /** REau is back in front, so no window is over it: nothing is left to wait for, unless the rider closed the window on purpose. */
    @Synchronized
    fun gone() {
        left.word = false
        if (why != WindowHold.CANCELLED) until = 0L
    }

    /** The dash is at another address than the one the last window was for: it has started again since. If the rider closed that window, nothing is in the next one's place. */
    @Synchronized
    fun moved() {
        if (why == WindowHold.CANCELLED) until = 0L
    }

    /**
     * Why no such request is to be made now, or null. [present] is [DashWindow.presence]; [tappable]: the screen is on and unlocked, so the window would be seen;
     * [approved]: it needs no tap, and is answered with Android's word on the screen too.
     */
    @Synchronized
    fun holds(present: Boolean?, tappable: Boolean, approved: Boolean = false): WindowHold? {
        if (present == false) {
            // Android's word does not go with the dash.
            if (why != WindowHold.WORD) until = 0L
            if (awaySince == null) awaySince = nowMs()
            return WindowHold.DASH_AWAY
        }
        if (present == true) awaySince = null
        return why.takeIf { tappable && waiting() && !(approved && why == WindowHold.WORD) }
    }

    /** The wait after a window closed, unanswered or taken away is running. */
    @Synchronized
    fun waiting(): Boolean = nowMs() < until

    /** A window was left unanswered or may have no button, and nothing has said since that it is gone: it, or Android's word, may be in the next one's place. */
    @Synchronized
    fun unanswered(): Boolean = left.word || left.doubtful

    /** How long requests have been held for a dash that is away; 0 when it is not. */
    @Synchronized
    fun awayMs(): Long = awaySince?.let { nowMs() - it } ?: 0L

    @Synchronized
    fun reset() {
        until = 0L
        awaySince = null
    }

    /** The dash's network is up: nothing is waited for, and Android's word goes with it. A window that was not told stays. */
    @Synchronized
    fun up() {
        left.word = false
        reset()
    }

    companion object {
        const val AFTER_CANCEL_MS = 60_000L
        const val AFTER_SILENCE_MS = 30_000L
        const val AFTER_WORD_MS = 10_000L
    }
}

/**
 * What is known of Android's window once its request is over. There is one, which Android brings back as it was left at the next request that needs it, whoever makes
 * that: it outlives a Desligar and Ligar, which make a new manager, so what is known of it is the app's ([shared]) and not a manager's.
 */
internal class LeftWindow {
    /** Nobody answered it: Android's word that REau gave up is likely there, until something says that it is gone. */
    @Volatile var word = false

    // It may be at "connecting", with no button: it was tapped, or may have been, with the phone locked by the end of its request.
    @Volatile private var maybe = false

    // How many times in a row the rider came back to REau with nothing tapped in it: from [STUCK] on it has as good as surely no button.
    @Volatile private var returns = 0

    /** It may have no button. */
    val doubtful: Boolean get() = maybe || returns > 0

    /** It has likely no button: it was tapped and left behind REau's screen, or the rider came back to REau twice in a row with nothing tapped in it. */
    val stuck: Boolean get() = returns >= STUCK

    /** The rider has come back to REau time and again with nothing tapped in it, each time before its request was over: nothing but an early end will close it. */
    val hopeless: Boolean get() = returns >= HOPELESS

    /**
     * A request is over, answered or not, and its window had been opened. In front ([seen]) the window is told, and closes or turns into Android's word. Behind
     * another screen it is not, and one that was [tapped] (null: nothing tells) stays at "connecting", with no button: REau's own is the one that is known
     * ([covered]). Behind the lock it is in front again as soon as the phone is unlocked, with no request out by then, and that makes Android's word of it too: only
     * a doubt is left, for the one that had another screen over it. The rider who is back in REau with nothing tapped may have found it with no
     * button, unless it was Android's word that he was to find.
     */
    @Synchronized
    fun over(tapped: Boolean?, seen: Boolean, covered: Boolean) {
        when {
            seen -> {
                maybe = false
                returns = 0
            }
            tapped == true && covered -> returns = STUCK
            covered -> if (!word) returns++
            tapped != false -> maybe = true
        }
    }

    private var recalled = false

    /** Once for a process, at its first request: whether the one before it left a window ([before]). Its requests went with it, so that is Android's word by now, or has no button. */
    @Synchronized
    fun recall(before: Boolean) {
        if (before && !recalled) {
            word = true
            maybe = true
        }
        recalled = true
    }

    companion object {
        private const val STUCK = 2
        private const val HOPELESS = 4
        val shared = LeftWindow()
    }
}

/**
 * Whether a request may go out now on Android 10 to 12 ([hold]). One that opens no window ([AccessPointPin.silent]) is held only for the phone's own join
 * of the dash and for the list of a scan that REau asked for and its join would cut ([AskFacts.scanAwaited]): with the dash at another address by then, no
 * list would ever come to say so. For the rest it goes on at its pace, dash in sight or not, as on Android 13. One that may open the window waits for its
 * turn ([WindowGate]) and, when the list says nothing, for a scan: a window for a dash that was not seen may be empty, and is given little time ([waitMs]). In a reconnection it waits also for
 * [DashWindow.CLEAR_LOOKS], since the scan that shows the dash may set the phone joining it by itself. With no address to name ([nameless]) the scan may
 * bring one that takes no tap. With the screen off or locked, one that needs the tap waits for the rider: made there it would end there, and
 * Android's word that REau gave up would meet the rider in place of the window. With no request out Android looks for the dash only at its own pace, so
 * the scan is REau's to ask for ([askForScan], given the least between two of them; it answers whether one is on its way).
 */
internal class WindowTurn(private val pin: AccessPointPin, private val gate: WindowGate, private val askForScan: (everyMs: Long) -> Boolean) {
    private var clearLooks = 0
    private var asked: AskFacts? = null

    // Since when, on the clock of [AskFacts.nowUs], there has been no address to name and no list to tell one.
    private var namelessSinceUs: Long? = null

    // A first connection was left for the rider's unlocking with no list to say where the dash is: what is known of its address may be old.
    private var unseen = false

    // Since when, on the same clock, the dash has been away under the window of the request out ([deserted]).
    private var desertedSinceUs: Long? = null

    /**
     * Why no request goes out now, or null. [byName]: it would go by the name alone. [reconnection]: the dash had connected. [joining]: the phone is joining the dash by itself.
     * [watched]: it is looked at all the time, so its scans space out as the dash stays away.
     */
    @Synchronized
    fun hold(facts: AskFacts, byName: Boolean, reconnection: Boolean, joining: Boolean, watched: Boolean = reconnection): WindowHold? {
        if (facts.present == false) pin.dashAway()
        if (facts.present == true) pin.seenAt(facts)
        val nameless = nameless(byName, facts)
        val address = pin.next(byName, facts)
        val approved = pin.approved(address)
        if (!joining && pin.silent(address, facts)) return WindowHold.SCANNING.takeIf { facts.scanAwaited }
        if (facts.present == true && pin.moved(address)) gate.moved()
        val why = when {
            joining -> WindowHold.JOINING
            facts.tappable || approved ->
                waiting(facts, reconnection, nameless, looks = reconnection || !(byName || approved), watched = watched, approved = approved)
            else -> behindTheLock(facts.present, reconnection, watched)
        }
        clearLooks = if (why == null) clearLooks + 1 else 0
        return why ?: WindowHold.LOOKING.takeIf { reconnection && clearLooks < DashWindow.CLEAR_LOOKS }
    }

    /** [looks]: a list that says nothing is worth a scan. Not in a first connection by an address that takes no tap, nor by the name on purpose: they go at once. */
    @Suppress("LongParameterList") // one decision with its facts
    private fun waiting(facts: AskFacts, reconnection: Boolean, nameless: Long?, looks: Boolean, watched: Boolean, approved: Boolean): WindowHold? {
        val held = gate.holds(facts.present, facts.tappable, approved)
        // With no address to name, one scan is waited for and, in a reconnection, a second: a phone that is just joining another Wi-Fi drops the first.
        val scansMs = (if (reconnection) 2 else 1) * DashWindow.SCAN_WAIT_MS
        val blind = facts.present == null && if (nameless == null) looks else nameless < scansMs
        // One that is not [watched] is looked at only at the projection's own retries, which space out by themselves: each of them asks for a scan.
        val awayMs = if (watched) gate.awayMs() else 0L
        val everyMs = when {
            held != null || nameless == null -> DashWindow.scanEveryMs(awayMs)
            unseen && nameless == 0L -> 0L // one that Android refused behind the lock says nothing of now
            else -> DashWindow.SCAN_WAIT_MS
        }
        val coming = (held != null || blind) && askForScan(everyMs)
        return held ?: WindowHold.SCANNING.takeIf { blind && coming }
    }

    /**
     * The same for a request that needs the tap with the screen off or locked: none goes out. The rider may take the whole ride, so the scans that keep an
     * eye on the dash are then at their slowest. A first connection with a list that says nothing waits for one scan first; when none comes, as with the
     * location off or for a process that the system started anew, the rider's unlocking is all there is to wait for.
     */
    private fun behindTheLock(present: Boolean?, reconnection: Boolean, watched: Boolean): WindowHold {
        namelessSinceUs = null // the scans that may tell the address are waited for once the rider is there
        val why = gate.holds(present, tappable = false) ?: WindowHold.LOCKED.takeIf { reconnection || present == true }
        val awayMs = if (why != WindowHold.DASH_AWAY) Long.MAX_VALUE else if (watched) gate.awayMs() else 0L
        val coming = askForScan(DashWindow.scanEveryMs(awayMs))
        unseen = why == null
        return why ?: if (coming) WindowHold.SCANNING else WindowHold.LOCKED
    }

    /**
     * For how long, in ms, there has been no address to name and no list to tell one; null when there is one, when the list speaks, and by the name on purpose. What there is to
     * name does not count as the rider unlocks the phone for a dash that nothing has told of ([unseen]): Android may take a scan now, and no window is to open for a dash that is off.
     */
    private fun nameless(byName: Boolean, facts: AskFacts): Long? {
        val none = facts.present == null && (unseen || (!byName && pin.lastKnown(facts) == null))
        namelessSinceUs = if (none) namelessSinceUs ?: facts.nowUs else null
        return namelessSinceUs?.let { (facts.nowUs - it) / MICROS_PER_MILLI }
    }

    /**
     * Whether the request out is worth letting go under its window: the newest scan that has the dash is from after the request and does not have it at the
     * address the request names, or the request went by the name alone and an address is known by now that gets in with no tap ([AccessPointPin.silent];
     * behind the lock, any approved one).
     */
    @Synchronized
    fun outdated(facts: AskFacts, byName: Boolean): Boolean {
        val address = pin.next(byName, facts)
        val scan = DashWindow.newestScan(facts.seen, facts.nowUs)
        return when {
            scan.isEmpty() -> false
            pin.out == null -> pin.silent(address, facts) || (!facts.tappable && pin.approved(address))
            else -> scan.none { it.address == pin.out || it.timestampUs <= (asked?.nowUs ?: 0L) }
        }
    }

    /**
     * Whether the dash has been away for [DashWindow.DESERTED_AFTER_MS] under the window of the request out: it was switched off, and there is nothing to connect to
     * there. A list that says nothing neither begins that time nor ends it. Not for an address on Android 10, whose requests are short.
     */
    @Synchronized
    fun deserted(facts: AskFacts): Boolean {
        desertedSinceUs = if (facts.present == true) null else desertedSinceUs ?: facts.nowUs.takeIf { facts.present == false }
        return !pin.outScans && desertedSinceUs?.let { facts.nowUs - it >= DashWindow.DESERTED_AFTER_MS * MICROS_PER_MILLI } == true
    }

    /**
     * A request goes out now: the address it names, null for the name alone ([AccessPointPin.choose]). When it is the first to expect a window for an approved
     * address, those before it brought nothing with the dash in sight: Android had its window up for them after all, and its word is likely there.
     */
    @Synchronized
    fun goes(facts: AskFacts, byName: Boolean): String? {
        over()
        asked = facts
        val expectedNone = pin.outSilent
        val address = pin.choose(byName, facts)
        if (expectedNone && !pin.outSilent && pin.approved(pin.lastKnown(facts))) gate.leftUp()
        return address
    }

    /**
     * How long that request is given, [usualMs] when no window comes of it. One whose window the rider may see, or that has to scan before it joins
     * (Android 10), gets at least a first connection's wait: 10 s close it under the finger. With the dash there and only the tap missing it is given all
     * the time the rider may take, also to unlock the phone again ([DashWindow.TAP_WAIT_MS]). It is a first approval's wait where the tap is less sure
     * (joins are not [heard], or the address had been approved) and on Android 10, whose scans stop while the screen is off: a request made there scans.
     * Once a window was left behind they are shorter, since the next ones may be hidden ([DashWindow.SWALLOWED_WAIT_MS]) or have no button
     * ([DashWindow.FLUSH_WAIT_MS]; one that Android 10 closes by itself needs none, unless the rider goes on coming back from it). An address asked for with no
     * scan to say whether the dash is there gets [DashWindow.BLIND_WAIT_MS]. Behind the lock an approved address goes out too, and one that Android no longer
     * lets in opens its window there, unseen, at each request: once that shows ([AskFacts.windowCame]) a request stays out for a minute, so that the windows are few and the
     * unlock finds one with the dash in it, in place of Android's word.
     */
    @Synchronized
    fun waitMs(usualMs: Int, heard: Boolean): Int {
        val tappable = asked?.tappable == true
        val present = asked?.present
        val inSight = tappable && present == true
        val onlyTheTap = heard && !pin.outScans && !pin.approved(pin.out)
        val noButton = if (pin.outScans) gate.left.hopeless else gate.left.stuck
        return when {
            pin.outSilent -> usualMs
            inSight && noButton -> DashWindow.FLUSH_WAIT_MS
            inSight && gate.unanswered() -> DashWindow.SWALLOWED_WAIT_MS
            inSight && onlyTheTap -> DashWindow.TAP_WAIT_MS
            inSight -> DashJoin.FIRST_APPROVAL_TIMEOUT_MS
            tappable && present == null && pin.out != null -> maxOf(usualMs, DashWindow.BLIND_WAIT_MS)
            tappable || pin.outScans -> maxOf(usualMs, JoinRules.CONNECT_TIMEOUT)
            asked?.windowCame == true && usualMs < JoinRules.CONNECT_TIMEOUT -> DashWindow.SWALLOWED_WAIT_MS
            else -> usualMs
        }
    }

    /** A request went out, or none is wanted any more: the next one is looked at anew. */
    @Synchronized
    fun over() {
        desertedSinceUs = null
        clearLooks = 0
        namelessSinceUs = null
        unseen = false
    }

    private companion object {
        const val MICROS_PER_MILLI = 1_000L
    }
}

/** A flag or value told to whoever listens only when it changes. */
internal class Told<T>(private var value: T) {
    @Volatile var listener: ((T) -> Unit)? = null

    // The listener is told inside the lock: two threads cannot leave it with the older value last. Its part only posts the news.
    @Synchronized
    fun tell(next: T) {
        if (next == value) return
        value = next
        listener?.invoke(next)
    }
}

/** The log's lines of the requests on Android 10 to 12: no name and no address is in any of them. */
internal object DashWindowLines {
    fun request(request: Int, byAddress: Boolean, silent: Boolean, timeoutMs: Int): String =
        "request #$request goes ${by(byAddress)}${if (silent) ", one that REau joined before: no window expected" else ""}, waiting $timeoutMs ms"

    fun joined(request: Int, byAddress: Boolean, tookMs: Long, beganAfterMs: Long?): String {
        val began = beganAfterMs?.let { "the phone's join began $it ms into it" } ?: "no join of the phone's Wi-Fi was heard"
        val untouched = byAddress && beganAfterMs != null && beganAfterMs < DashWindow.SKIPPED_WITHIN_MS
        val window = when {
            untouched -> "nobody had to tap Android's window"
            beganAfterMs == null -> "nothing says whether Android's window was shown"
            else -> "Android's window was likely shown"
        }
        return "request #$request, ${by(byAddress)}, connected in $tookMs ms; $began: $window"
    }

    fun ended(request: Int, end: WindowEnd, tookMs: Long, waitMs: Long): String {
        val closed = end == WindowEnd.DISMISSED
        val how = if (closed) "closed" else "left unanswered"
        val sooner = if (closed) "" else "REau gets to the front, or "
        return "request #$request ended after $tookMs ms with no join and the screen unlocked: Android's window taken as $how; " +
            "no new window for ${waitMs / 1_000} s unless ${sooner}the dash leaves the scan and comes back"
    }

    fun held(why: WindowHold): String = "not asking Android for the dash's network: ${why.words}"

    fun askedAgain(request: Int): String =
        "REau is back in front with request #$request not answered: Android's window was closed or left, asking anew to have it shown"

    fun elsewhere(request: Int): String =
        "the dash is at another address than request #$request names, and nobody has tapped Android's window: asking anew"

    fun deserted(request: Int): String =
        "the dash has been away for a minute and nobody has tapped the window of request #$request: letting it go"

    fun joinedByItself(request: Int): String =
        "the phone joined the dash's Wi-Fi by itself and request #$request, still under Android's window, does not say so: taking that network"

    private fun by(byAddress: Boolean) = if (byAddress) "by name and access point address" else "by name alone"
}
