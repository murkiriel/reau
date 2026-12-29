package com.reau.app.dash

import com.reau.app.dash.DashSsid.matchesPendingSsid

/** An access point of the dash in the last scan. Its address is compared and given to Android, never written to a log or kept on disk. */
internal data class ApSeen(val address: String, val level: Int, val timestampUs: Long)

/** How a request that may have had Android's "Connect to device" window up ended without the dash: the rider closed it, or nobody answered. */
internal enum class WindowEnd { DISMISSED, UNANSWERED }

/** Why no request is made for now ([WindowGate]), in the log's words. */
internal enum class WindowHold(val words: String) {
    DASH_AWAY("the dash is not in the Wi-Fi scan"),
    CANCELLED("Android's window was closed"),
    UNANSWERED("Android's window was not answered"),
}

/**
 * Android 10 to 12 skip the "Connect to device" window only for a request that names one access point (the whole name AND its address);
 * Android 13 skips it for the whole name alone, so nothing here applies there. On 10 to 12: the address is given when a fresh scan shows it
 * ([AccessPointPin]), and no request is made while it would only open the window over the rider's screen ([WindowGate]).
 */
internal object DashWindow {
    const val LAST_SDK = 32

    fun applies(sdk: Int): Boolean = sdk <= LAST_SDK

    /** How old a sighting may be for its address to be asked for: the age at which the dash still counts as there. */
    const val PIN_FRESH_MS = DashJoin.SIGHTING_FRESH_MS

    /** A list whose newest entry of any network is older than this says nothing: the phone has not scanned, and the request goes as before. */
    const val STALE_LIST_MS = 180_000L

    /** The least between two scans asked for while no request is out: Android allows 4 in 2 minutes to a foreground app. */
    const val SCAN_ASK_EVERY_MS = 30_000L

    /** How long into a request with no join begun the rider is told to look for Android's window. */
    const val NOTICE_AFTER_MS = 3_000L

    /** A join begun this soon into a request that named the address was nobody's tap: the window was skipped. */
    const val SKIPPED_WITHIN_MS = 3_000L

    /** Below this an end is Android refusing the request, not a tap on Cancel. */
    const val TAP_MIN_MS = 1_500L

    private const val EXPIRY_SLACK_MS = 1_000L
    private const val MICROS_PER_MILLI = 1_000L

    /** The strongest of the dash's addresses seen at most [PIN_FRESH_MS] before [nowUs]; null when none is. */
    fun address(seen: List<ApSeen>, nowUs: Long): String? = seen
        .filter { it.address.isNotBlank() && it.timestampUs in 1..nowUs && nowUs - it.timestampUs <= PIN_FRESH_MS * MICROS_PER_MILLI }
        .maxByOrNull { it.level }
        ?.address

    /**
     * Whether the scan says the dash is there: true or false, or null when the list says nothing (unreadable, empty or [STALE_LIST_MS] old),
     * as with the location not allowed. A dash seen within [DashJoin.SIGHTING_FRESH_MS] is there.
     */
    fun presence(seen: List<ScanSeen>?, wantedSsid: String, wantedIsPrefix: Boolean, nowUs: Long): Boolean? {
        if (seen.isNullOrEmpty()) return null
        if (DashJoin.seenRecently(seen, wantedSsid, wantedIsPrefix, nowUs)) return true
        val newest = seen.maxOf { it.timestampUs }
        val listIsRecent = newest in 1..nowUs && nowUs - newest <= STALE_LIST_MS * MICROS_PER_MILLI
        return if (listIsRecent) false else null
    }

    /**
     * What a request that ended "unavailable" after [tookMs] of [timeoutMs] says of Android's window; null when it says nothing of it. Only with
     * the screen on and unlocked (the window could be seen), no join of the phone's Wi-Fi begun under the request, and either a phone whose joins
     * are heard or a network never approved.
     */
    @Suppress("LongParameterList") // one decision with its facts
    fun end(
        tookMs: Long, timeoutMs: Int, joinsHeard: Boolean, firstApproval: Boolean, joinsBegun: Long, screenOn: Boolean, locked: Boolean,
    ): WindowEnd? = when {
        !screenOn || locked || joinsBegun != 0L || !(joinsHeard || firstApproval) -> null
        tookMs >= timeoutMs - EXPIRY_SLACK_MS -> WindowEnd.UNANSWERED
        tookMs >= TAP_MIN_MS -> WindowEnd.DISMISSED
        else -> null
    }

    /** Whether a network has an address of its own to send from: any IPv4 that is not loopback nor made up by the phone (169.254). */
    fun hasLocalAddress(addresses: List<java.net.InetAddress>): Boolean =
        addresses.any { it is java.net.Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isAnyLocalAddress }
}

/**
 * Whether a request may be made now on Android 10 to 12. No: while the scan shows the dash is not there (each request would open the window over
 * whatever the rider is doing, and they come back without end), and for a growing while after the window was closed or left unanswered. The dash
 * leaving the scan ends the wait, so that one that comes back is asked for at once; so do a join and the rider switching off. The clock is given.
 */
internal class WindowGate(private val nowMs: () -> Long) {
    private var closed = 0
    private var ignored = 0
    private var until = 0L
    private var why = WindowHold.CANCELLED

    /** The wait that a request ending in [end] starts, in ms. */
    @Synchronized
    fun ended(end: WindowEnd): Long {
        val wait = when (end) {
            WindowEnd.DISMISSED -> AFTER_CANCEL_MS[minOf(closed++, AFTER_CANCEL_MS.lastIndex)]
            WindowEnd.UNANSWERED -> AFTER_SILENCE_MS[minOf(ignored++, AFTER_SILENCE_MS.lastIndex)]
        }
        why = if (end == WindowEnd.DISMISSED) WindowHold.CANCELLED else WindowHold.UNANSWERED
        until = nowMs() + wait
        return wait
    }

    /** Why no request is to be made now, or null. [present] is [DashWindow.presence]. */
    @Synchronized
    fun holds(present: Boolean?): WindowHold? {
        if (present == false) {
            reset()
            return WindowHold.DASH_AWAY
        }
        return why.takeIf { nowMs() < until }
    }

    @Synchronized
    fun reset() {
        closed = 0
        ignored = 0
        until = 0L
    }

    companion object {
        val AFTER_CANCEL_MS = listOf(60_000L, 120_000L, 300_000L)
        val AFTER_SILENCE_MS = listOf(30_000L, 60_000L, 120_000L)
    }
}

/**
 * Which address, if any, the next request names. A request that named one and did not connect is followed by one by the name alone: the dash
 * may have changed its address, and the approval may be gone. Only when the phone did try to join under it (the address was right) is the
 * address kept, for [MAX_MISSES] requests in a row at most.
 */
internal class AccessPointPin {
    private var misses = 0

    /** The address the last request named, null when it went by the name alone or was answered. */
    @Volatile var out: String? = null
        private set

    @Synchronized
    fun choose(prefix: Boolean, seen: () -> List<ApSeen>, nowUs: Long, joinBegun: Boolean): String? {
        if (out != null) {
            misses++
            if (!joinBegun || misses >= MAX_MISSES) {
                forget()
                return null
            }
        }
        out = if (prefix) null else DashWindow.address(seen(), nowUs)
        return out
    }

    /** The dash's network came: the address, if one was named, was right. */
    @Synchronized
    fun answered() = forget()

    @Synchronized
    fun forget() {
        misses = 0
        out = null
    }

    /** Whether the address named by the request out is no longer among those [seen] fresh, while others of the dash are. */
    fun outdated(seen: List<ApSeen>, nowUs: Long): Boolean {
        val named = out ?: return false
        val fresh = DashWindow.address(seen, nowUs) ?: return false
        return fresh != named && DashWindow.address(seen.filter { it.address == named }, nowUs) == null
    }

    companion object {
        const val MAX_MISSES = 3
    }
}

/** A flag or value told to whoever listens only when it changes. */
internal class Told<T>(private var value: T) {
    @Volatile var listener: ((T) -> Unit)? = null

    fun tell(next: T) {
        synchronized(this) {
            if (next == value) return
            value = next
        }
        listener?.invoke(next)
    }
}

/** The log's lines of the requests on Android 10 to 12: no name and no address is in any of them. */
internal object DashWindowLines {
    fun request(request: Int, byAddress: Boolean, timeoutMs: Int): String =
        "request #$request goes ${by(byAddress)}, waiting $timeoutMs ms"

    fun joined(request: Int, byAddress: Boolean, tookMs: Long, beganAfterMs: Long?): String {
        val began = beganAfterMs?.let { "the phone's join began $it ms into it" } ?: "no join of the phone's Wi-Fi was heard"
        val skipped = byAddress && beganAfterMs != null && beganAfterMs < DashWindow.SKIPPED_WITHIN_MS
        val window = when {
            skipped -> "Android's window was skipped"
            beganAfterMs == null -> "nothing says whether Android's window was shown"
            else -> "Android's window was likely shown"
        }
        return "request #$request, ${by(byAddress)}, connected in $tookMs ms; $began: $window"
    }

    fun ended(request: Int, end: WindowEnd, tookMs: Long, waitMs: Long): String {
        val how = if (end == WindowEnd.DISMISSED) "closed" else "left unanswered"
        return "request #$request ended after $tookMs ms with no join and the screen unlocked: Android's window taken as $how; " +
            "no new request for ${waitMs / 1_000} s unless the dash leaves the scan and comes back"
    }

    fun held(why: WindowHold): String = "not asking Android for the dash's network: ${why.words}"

    private fun by(byAddress: Boolean) = if (byAddress) "by name and access point address" else "by name alone"
}
