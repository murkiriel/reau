package com.reau.app.dash

import android.content.SharedPreferences
import com.reau.app.data.RideDiagnostics
import com.reau.app.settings.VideoPace
import com.reau.app.util.MonotonicClock

/** Whether the small packet after a picture goes, and why not; [words] is the ride log's. */
internal enum class CloserState(val words: String) {
    IN_USE("in use"),
    OTHER_PACE_PROFILE("not used: the video pace is not the Original one"),
    PACE_TOO_HIGH("not used: the pace in force is over ${DashConfig.ORIGINAL_FULL_FPS} fps"),
    SWITCHED_OFF("not used: switched off for good after the dash went quiet and then refused REau"),
    ;

    companion object {
        /** [fps] is the pace in force: the light screens and the test card go over the profile's, and there a packet for each picture is too many for the dash. */
        fun of(pace: VideoPace, fps: Int, switchedOff: Boolean): CloserState = when {
            switchedOff -> SWITCHED_OFF
            pace != VideoPace.ORIGINAL -> OTHER_PACE_PROFILE
            fps > DashConfig.ORIGINAL_FULL_FPS -> PACE_TOO_HIGH
            else -> IN_USE
        }
    }
}

/**
 * The small packet after each picture ([com.reau.app.dash.video.RtpPacketizer.closePicture]): the app's own behaviour in the Original pace, with no switch, and the watch that turns it
 * off for good if the dash hangs while it is in use. Two steps. A **suspicion**: the silence watchdog ended a session with the dash's Wi-Fi still joined, shortly after a packet went
 * out. A **confirmation**, within [SUSPICION_MS]: [REFUSALS] tries in a row that failed with the dash in sight at a good signal, or a verdict of a hung dash. The suspicion falls when the
 * dash speaks again, or is gone from the scan (the bike off). It only watches: nothing of the reconnection or of the notices asks it anything.
 *
 * The suspicion and the switching off are kept in a file of their own ([FILE]), as they must outlive the projection and the process; nothing turns it on again.
 * Thread-safe; [wantsPacket] and [heard] cost a few reads.
 */
class PictureCloser(
    private val wallMs: () -> Long = System::currentTimeMillis,
    private val clockMs: () -> Long = MonotonicClock::nowMs,
    private val log: (String) -> Unit = { RideDiagnostics.log(TAG, it) },
) {
    private var prefs: SharedPreferences? = null

    @Volatile var switchedOff = false
        private set

    /** When the suspicion was raised (the wall clock, to outlive the process); [NONE] with none. */
    @Volatile private var suspectedAt = NONE
    private var refusals = 0
    private var lastSightedAt = NONE

    /** When a packet last went out ([clockMs]); [NONE] never in this process. */
    @Volatile private var sentAt = NONE

    /** Takes what [store] holds, and keeps there what comes. Once, at the start of the process. */
    @Synchronized
    fun attach(store: SharedPreferences) {
        prefs = store
        switchedOff = store.getBoolean(KEY_OFF, false)
        suspectedAt = store.getLong(KEY_SUSPECTED_AT, NONE)
        refusals = store.getInt(KEY_REFUSALS, 0)
        lastSightedAt = store.getLong(KEY_SIGHTED_AT, NONE)
    }

    /** Asked for each picture that went out: whether its packet goes now, in [pace] at [fps]. A yes is remembered as the packet being in use. */
    internal fun wantsPacket(pace: VideoPace, fps: Int): Boolean {
        val wanted = CloserState.of(pace, fps, switchedOff) == CloserState.IN_USE
        if (wanted) sentAt = clockMs()
        return wanted
    }

    /** The silence watchdog ends a session: the dash said nothing for [silentMs] with its Wi-Fi still joined. */
    @Synchronized
    fun silentOnJoinedWifi(silentMs: Long) {
        val sent = sentAt
        if (switchedOff || sent == NONE || clockMs() - sent > silentMs + USED_BEFORE_MS) return
        suspectedAt = wallMs()
        refusals = 0
        lastSightedAt = NONE
        keep()
        log("picture closer: the dash went quiet on its Wi-Fi with the packet in use; watching for ${SUSPICION_MS / MS_PER_MIN} min")
    }

    /** A datagram of the dash: it is not hung. */
    fun heard() {
        if (suspectedAt != NONE) letGo("the dash spoke again")
    }

    /** A try for the dash's network failed, one that the app counts as the dash's ([DashStuck.refusalCounts]), with the dash [sighting] in the scan. */
    @Synchronized
    internal fun failedTry(sighting: DashStuck.Sighting) {
        if (!stillSuspected()) return
        val now = wallMs()
        when (sighting) {
            DashStuck.Sighting.GOOD -> {
                lastSightedAt = now
                refusals++
                if (refusals >= REFUSALS) confirm("$refusals tries refused with the dash in sight") else keep()
            }
            DashStuck.Sighting.GONE ->
                if (now - maxOf(suspectedAt, lastSightedAt) >= DashStuck.GONE_AFTER_MS) letGo("the dash is gone from the scan")
            DashStuck.Sighting.UNKNOWN -> Unit
        }
    }

    /** The app judged the dash hung ([DashStuck.Verdict], or the first try's refusal that says the same). */
    @Synchronized
    fun judgedHung() {
        if (stillSuspected()) confirm("the dash was judged hung")
    }

    private fun stillSuspected(): Boolean {
        if (suspectedAt == NONE) return false
        if (wallMs() - suspectedAt in 0..SUSPICION_MS) return true
        letGo("too long ago")
        return false
    }

    @Synchronized
    private fun letGo(why: String) {
        if (suspectedAt == NONE) return
        suspectedAt = NONE
        keep()
        log("picture closer: the watch is over, $why")
    }

    private fun confirm(why: String) {
        switchedOff = true
        suspectedAt = NONE
        // At once: the process may not last.
        prefs?.edit()?.putBoolean(KEY_OFF, true)?.remove(KEY_SUSPECTED_AT)?.commit()
        log("picture closer: switched off for good: the dash went quiet with it in use and then $why")
    }

    private fun keep() {
        prefs?.edit()?.putLong(KEY_SUSPECTED_AT, suspectedAt)?.putInt(KEY_REFUSALS, refusals)?.putLong(KEY_SIGHTED_AT, lastSightedAt)?.apply()
    }

    companion object {
        const val FILE = "picture_closer"
        private const val TAG = "stream"

        const val SUSPICION_MS = 600_000L
        const val REFUSALS = 3

        /** A packet this long before the silence began still counts as in use: the video may be held a while before the watchdog fires. */
        const val USED_BEFORE_MS = 5_000L

        private const val KEY_OFF = "off"
        private const val KEY_SUSPECTED_AT = "suspected_at"
        private const val KEY_REFUSALS = "refusals"
        private const val KEY_SIGHTED_AT = "sighted_at"
        private const val NONE = 0L
        private const val MS_PER_MIN = 60_000L

        /** The app's one. */
        val shared = PictureCloser()
    }
}
