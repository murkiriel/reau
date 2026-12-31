package com.reau.app.dash

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.core.content.edit
import com.reau.app.data.RideDiagnostics
import com.reau.app.settings.VideoPace
import com.reau.app.util.MonotonicClock
import kotlin.math.abs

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
 * What of a failed try goes to [PictureCloser]: a dash gone from the scan always, as a bike switched off is one the phone never begins to join; anything else only when the try was
 * the dash's, not [riderSide] (Android's window, a join never begun).
 */
internal fun sightingForCloser(sighting: DashStuck.Sighting, riderSide: Boolean): DashStuck.Sighting? =
    sighting.takeIf { it == DashStuck.Sighting.GONE || !riderSide }

/**
 * The small packet after each picture ([com.reau.app.dash.video.RtpPacketizer.closePicture]): the app's own behaviour in the Original pace, with no switch, and the watch that turns it
 * off for good if the dash hangs while it is in use. Two steps. A **suspicion**: the silence watchdog ended a session with the dash's Wi-Fi still joined, shortly after a packet went
 * out. A **confirmation**, within [SUSPICION_MS]: tries that failed with the dash in sight at a good signal, [REFUSED_OVER_MS] or more from the first to the last, or a
 * verdict of a hung dash that stands on the phone's joins. The count starts over when the dash was gone from the scan (the bike off), its network was got or no try was refused for
 * [PictureWatch.GAP_MS] (nobody was asking: what the dash did meanwhile is not known); the suspicion falls when the
 * dash speaks again. It only watches: nothing of the reconnection or of the notices asks it anything.
 *
 * The suspicion and the switching off are kept in a file of their own ([FILE]), as they must outlive the projection and the process; nothing turns it on again.
 * Thread-safe; [wantsPacket] and [heard] cost a few reads.
 */
class PictureCloser(
    private val wallMs: () -> Long = System::currentTimeMillis,
    private val clockMs: () -> Long = MonotonicClock::nowMs,
    /** Since the phone started: it goes on over a new process and starts over with the phone. */
    private val bootMs: () -> Long = SystemClock::elapsedRealtime,
    private val log: (String) -> Unit = { RideDiagnostics.log(TAG, it) },
) {
    private var prefs: SharedPreferences? = null

    @Volatile var switchedOff = false
        private set

    private val watch = PictureWatch()

    /** When a packet last went out ([clockMs]); [NONE] never in this process. */
    @Volatile private var sentAt = NONE

    /** Takes what [store] holds, and keeps there what comes. Once, at the start of the process. */
    @Synchronized
    fun attach(store: SharedPreferences) {
        prefs = store
        switchedOff = store.getBoolean(KEY_OFF, false)
        watch.load(store)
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
        watch.raise(wallMs())
        keep()
        log("picture closer: the dash went quiet on its Wi-Fi with the packet in use; watching for ${SUSPICION_MS / MS_PER_MIN} min")
    }

    /** A datagram of the dash: it is not hung. */
    fun heard() {
        if (watch.open) letGo("the dash spoke again")
    }

    /** A try for the dash's network failed ([sightingForCloser]), with the dash [sighting] in the scan. */
    @Synchronized
    internal fun failedTry(sighting: DashStuck.Sighting) {
        if (watch.expired(wallMs())) letGo("too long ago")
        if (!watch.open) return
        when (sighting) {
            DashStuck.Sighting.GOOD -> {
                val over = watch.refused(bootMs(), wallMs())
                if (over >= REFUSED_OVER_MS) confirm("${watch.refusals} tries refused with the dash in sight over ${over / MS_PER_S} s") else keep()
            }
            // Less than that is a scan that missed the dash.
            DashStuck.Sighting.GONE -> if (watch.startOverIfGone(bootMs())) {
                keep()
                log("picture closer: the count of refused tries starts over, the dash was gone from the scan")
            }
            DashStuck.Sighting.UNKNOWN -> Unit
        }
    }

    /** The dash's network was got: what was refused before is over. */
    @Synchronized
    fun joined() {
        if (!watch.startOver()) return
        keep()
        log("picture closer: the count of refused tries starts over, its network was got")
    }

    /** The app judged the dash hung now, on the phone's joins ([DashStuck.Verdict.joins]). Not a remembered verdict, nor one of the tries and the time: those are counted here, more strictly. */
    @Synchronized
    fun judgedHung() {
        if (watch.expired(wallMs())) letGo("too long ago")
        if (watch.open) confirm("the dash was judged hung")
    }

    @Synchronized
    private fun letGo(why: String) {
        if (!watch.open) return
        watch.close()
        keep()
        log("picture closer: the watch is over, $why")
    }

    private fun confirm(why: String) {
        switchedOff = true
        watch.close()
        // At once: the process may not last.
        prefs?.edit(commit = true) {
            putBoolean(KEY_OFF, true)
            remove(PictureWatch.KEY_SUSPECTED_AT)
        }
        log("picture closer: switched off for good: the dash went quiet with it in use and then $why")
    }

    private fun keep() {
        prefs?.edit { watch.save(this) }
    }

    companion object {
        const val FILE = "picture_closer"
        private const val TAG = "stream"

        const val SUSPICION_MS = 600_000L

        /** From the first refused try to the last, at the least: a dash that is only coming back refuses for less than that. */
        const val REFUSED_OVER_MS = 120_000L

        /** A packet this long before the silence began still counts as in use: the video may be held a while before the watchdog fires. */
        const val USED_BEFORE_MS = 5_000L

        private const val KEY_OFF = "off"
        private const val NONE = 0L
        private const val MS_PER_S = 1_000L
        private const val MS_PER_MIN = 60_000L

        /** The app's one. */
        val shared = PictureCloser()
    }
}

/**
 * The suspicion of [PictureCloser] and the count of the tries refused under it, as they are kept on disk. The count's time runs on the phone's clock since it started, checked against the
 * wall clock: with the two apart (the phone started again, the clock was set) how long it has run is not known, and it starts over. Not thread-safe: the closer's lock is its lock.
 */
internal class PictureWatch {
    /** When the suspicion was raised (the wall clock, to outlive the process); [NONE] with none. Read without the lock by [open]. */
    @Volatile private var suspectedAt = NONE

    var refusals = 0
        private set
    private var firstBoot = 0L
    private var firstWall = 0L
    private var lastBoot = 0L

    val open: Boolean get() = suspectedAt != NONE

    fun load(store: SharedPreferences) {
        suspectedAt = store.getLong(KEY_SUSPECTED_AT, NONE)
        refusals = store.getInt(KEY_REFUSALS, 0)
        firstBoot = store.getLong(KEY_FIRST_BOOT, 0L)
        firstWall = store.getLong(KEY_FIRST_WALL, 0L)
        lastBoot = store.getLong(KEY_LAST_BOOT, 0L)
    }

    fun save(editor: SharedPreferences.Editor) {
        editor.putLong(KEY_SUSPECTED_AT, suspectedAt).putInt(KEY_REFUSALS, refusals)
            .putLong(KEY_FIRST_BOOT, firstBoot).putLong(KEY_FIRST_WALL, firstWall).putLong(KEY_LAST_BOOT, lastBoot)
    }

    fun raise(wall: Long) {
        suspectedAt = wall
        refusals = 0
    }

    fun close() {
        suspectedAt = NONE
    }

    /** Whether a suspicion is open and too old, or from a time the wall clock has not come to. */
    fun expired(wall: Long): Boolean = open && wall - suspectedAt !in 0..PictureCloser.SUSPICION_MS

    /** One more try refused; how long from the first to this one. */
    fun refused(boot: Long, wall: Long): Long {
        if (abs((wall - firstWall) - (boot - firstBoot)) > CLOCKS_APART_MS || boot - lastBoot > GAP_MS) refusals = 0
        if (refusals == 0) {
            firstBoot = boot
            firstWall = wall
        }
        lastBoot = boot
        refusals++
        return boot - firstBoot
    }

    /** Starts the count over; false when there was none. */
    fun startOver(): Boolean {
        if (!open || refusals == 0) return false
        refusals = 0
        return true
    }

    /** [startOver] for a dash gone from the scan: [DashStuck.GONE_AFTER_MS] since it last refused. */
    fun startOverIfGone(boot: Long): Boolean = boot - lastBoot !in 0 until DashStuck.GONE_AFTER_MS && startOver()

    companion object {
        /** The two clocks of the count this far apart are not telling the same time. */
        const val CLOCKS_APART_MS = 5_000L

        /** Two refused tries further apart than this are not one stretch: under a hung dash they came 22 s apart at the most, and the app's longest pause and request together are 45 s. */
        const val GAP_MS = 60_000L

        const val KEY_SUSPECTED_AT = "suspected_at"
        private const val KEY_REFUSALS = "refusals"
        private const val KEY_FIRST_BOOT = "first_boot"
        private const val KEY_FIRST_WALL = "first_wall"
        private const val KEY_LAST_BOOT = "last_boot"
        private const val NONE = 0L
    }
}
