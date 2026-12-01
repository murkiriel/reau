package com.reau.app.service

/**
 * The ride log's lines of REau's lock mode (0.3.99 test build; 0.4.1 adds the black screen and its reasons, `blackout on/off`, and the light by a touch anywhere,
 * `free-touch`; and the brightness goes down with the black, not with the fade), with no Android in it, under the tag [ScreenLock.TAG] (`[lock]`): the window's brightness going down and coming
 * back, the rider's touches on the unlock track (a line each, at most one in [GROUP_MS], with the count so far), a drag let go short of the end, the drag that unlocked, Back
 * pressed in vain, REau losing the focus or the front, the proximity sensor, and the summary at the way out. States, numbers and times only. The state lines (the lock screen, the
 * display, the snapshot) are [LockLog]'s.
 */
@Suppress("TooManyFunctions") // one small function per line of the log; splitting them would only scatter the same thing
internal object ScreenLockLog {
    /** At most one line of a kind (a touch on the track, Back) in this long; the line says how many there were so far, and the summary says the total. */
    const val GROUP_MS = 2_000L

    /** Why the window's brightness went back: the mode began, a touch on the track, a drag that went on, or the mode left. */
    const val BRIGHT_ENTER = "enter"
    const val BRIGHT_TOUCH = "touch"
    const val BRIGHT_DRAG = "drag"
    const val BRIGHT_EXIT = "exit"

    /** REau came back to the front with the mode on: the brightness and the texts are normal again. */
    const val BRIGHT_FRONT = "front"

    /** A touch ANYWHERE on the screen, in the 5 s after the fade, lit it again (0.4.1); the touch on the track is [BRIGHT_TOUCH]. */
    const val BRIGHT_FREE = "free-touch"

    /** The notice of the guided repair of Android Auto went up (or out) with the mode on: the screen is lit at once, with the phone's own brightness (0.4.1, 01/12/2026). */
    const val BRIGHT_NOTICE = "repair-notice"

    /** The line of the track taking a new slot when the screen is lit: `track=2 reason=touch` (the slot counted from 1, the lowest). Numbers and a word only. */
    fun trackLine(slot: Int, reason: String) = "track=${slot + 1} reason=$reason"

    /** Why the screen went black (0.4.1): [ScreenLock.BLACKOUT_AFTER_MS] after the light with nothing lighting it. */
    const val BLACK_IDLE = "idle"

    /** Why it went down: the time with no touch ran out. */
    const val DIM_IDLE = "idle"

    /** The brightness changing: `brightness dim reason=idle`, `brightness bright reason=touch`; [label] is `brightness` (the lock mode) or `lockui brightness` (the screen over the lock screen). */
    fun brightnessLine(label: String, dim: Boolean, reason: String) = "$label ${if (dim) "dim" else "bright"} reason=$reason"

    /**
     * Follows the window's brightness (dim or not) and says each CHANGE once, with the time spent dim. The first call always changes (the state before is not known), so
     * the way in is said (`bright reason=enter`).
     */
    class DimTrack(private val label: String = "brightness") {
        private var dim: Boolean? = null
        private var dimSinceMs = 0L
        private var dimTotalMs = 0L
        private var black = false
        private var blackSinceMs = 0L

        /** The brightness is asked to be [on] (dim) at [nowMs] for [reason] (null: [DIM_IDLE] going dim, [BRIGHT_EXIT] coming back); the line, or null when nothing changed. */
        fun set(on: Boolean, reason: String?, nowMs: Long): String? {
            if (dim == on) return null
            if (dim == true) dimTotalMs += (nowMs - dimSinceMs).coerceAtLeast(0L)
            dim = on
            if (on) dimSinceMs = nowMs
            return brightnessLine(label, on, reason ?: if (on) DIM_IDLE else BRIGHT_EXIT)
        }

        /** How long the brightness has been dim, up to [nowMs]. */
        fun dimMs(nowMs: Long): Long = dimTotalMs + if (dim == true) (nowMs - dimSinceMs).coerceAtLeast(0L) else 0L

        /**
         * The lock screen went black ([on], 0.4.1) or was lit again at [nowMs], for [reason] (null: [BLACK_IDLE] going black, [BRIGHT_EXIT] coming back); the line, or null when
         * nothing changed: `blackout on reason=idle`, `blackout off reason=touch after=12s`.
         */
        fun blackout(on: Boolean, reason: String?, nowMs: Long): String? {
            if (black == on) return null
            black = on
            if (on) {
                blackSinceMs = nowMs
                return blackoutLine(true, reason ?: BLACK_IDLE, 0L)
            }
            return blackoutLine(false, reason ?: BRIGHT_EXIT, (nowMs - blackSinceMs).coerceAtLeast(0L))
        }
    }

    /** The screen going black or coming back (0.4.1): `blackout on reason=idle`; coming back says how long it was black, `blackout off reason=touch after=12s`. */
    fun blackoutLine(on: Boolean, reason: String, blackMs: Long) =
        if (on) "blackout on reason=$reason" else "blackout off reason=$reason after=${blackMs / MS_PER_S}s"

    /**
     * Counts events and says when a line is due: the first at once, then not before [minGapMs] has passed since the last said; the count it says is the total so far (what
     * was left out is in it). Said or not, every [hit] is counted.
     */
    class Grouper(private val minGapMs: Long = GROUP_MS) {
        var total = 0L
            private set
        private var lastSaidMs: Long? = null

        /** One more at [nowMs]; the total so far when a line is due, else null. */
        fun hit(nowMs: Long): Long? {
            total++
            val last = lastSaidMs
            if (last != null && nowMs - last in 0 until minGapMs) return null
            lastSaidMs = nowMs
            return total
        }
    }

    /** A touch on the track, [count] so far: `slide touch n=7`. */
    fun touchLine(count: Long) = "slide touch n=$count"

    /** A drag of the thumb let go short of the end, [percent] of the way at its farthest: `slide aborted at 47%`. */
    fun abortLine(percent: Int) = "slide aborted at $percent%"

    /** The drag that unlocked, [dragMs] from the finger down to the end: `slide done after 1.4s of drag`. */
    fun doneLine(dragMs: Long): String {
        val ms = dragMs.coerceAtLeast(0L)
        return "slide done after ${ms / MS_PER_S}.${ms % MS_PER_S / TENTH_MS}s of drag"
    }

    /** The share of the track, 0 to 1, as a whole percent. */
    fun percent(progress: Float): Int = (progress.coerceIn(0f, 1f) * PERCENT).toInt()

    /** Back pressed in the mode, [count] so far: the first says `back ignored`, the next ones (not closer than [GROUP_MS]) `back ignored n=5`. */
    fun backLine(count: Long) = if (count <= 1L) ScreenLock.BACK_LINE else "${ScreenLock.BACK_LINE} n=$count"

    /** The window lost or got back the focus while the mode is on (the notification shade, a system dialog, a call): `focus lost`, `focus regained after=3s`. */
    fun focusLine(hasFocus: Boolean, lostForMs: Long?): String =
        if (hasFocus) "focus regained" + (lostForMs?.let { " after=${it.coerceAtLeast(0L) / MS_PER_S}s" } ?: "") else "focus lost"

    /** The activity's own lifecycle while the mode is on. */
    const val PAUSED = "paused"
    const val RESUMED = "resumed"
    const val STOPPED = "stopped"

    /** `activity paused`, `activity resumed after=3s` ([awayMs] since it paused, when it did), `activity stopped`. */
    fun activityLine(event: String, awayMs: Long?): String =
        "activity $event" + (if (event == RESUMED && awayMs != null) " after=${awayMs.coerceAtLeast(0L) / MS_PER_S}s" else "")

    /** The proximity sensor changed while the lock is held: `sensor proximity=near value=0.0`; [count] changes so far when the line is not the first of a [Grouper]: `... n=7`. */
    fun sensorLine(near: Boolean, value: Float, count: Long = 1L) =
        "sensor proximity=${if (near) "near" else "far"} value=$value" + if (count > 1L) " n=$count" else ""

    /** The sensor listener was registered (said once per registration): `sensor proximity registered max=5.0`. */
    fun sensorRegisteredLine(maxRange: Float) = "sensor proximity registered max=$maxRange"

    /**
     * What a sensor says of itself, written when it is registered (28/11/2026): whether a phone's proximity sensor is a real one or one made up from other readings
     * shows in its name, its vendor and its type's own name, so each rider's log says which his phone has. Nothing of the phone or the rider is in it.
     */
    data class SensorInfo(
        val name: String, val vendor: String, val type: Int, val typeName: String, val maximumRange: Float, val wakeUp: Boolean, val reportingMode: Int,
    ) {
        companion object {
            fun of(sensor: android.hardware.Sensor) = SensorInfo(
                sensor.name.orEmpty(), sensor.vendor.orEmpty(), sensor.type, sensor.stringType.orEmpty(), sensor.maximumRange,
                sensor.isWakeUpSensor, sensor.reportingMode,
            )
        }
    }

    /** `Sensor.REPORTING_MODE_*` as a word. */
    fun reportingName(mode: Int): String = when (mode) {
        0 -> "continuous"
        1 -> "on-change"
        2 -> "one-shot"
        3 -> "special-trigger"
        else -> "mode$mode"
    }

    /** The line of a sensor's own description: `sensor proximity info: name='…' vendor='…' type=8 (android.sensor.proximity) maximumRange=5.0 isWakeUpSensor=true reportingMode=on-change`. */
    fun sensorInfoLine(kind: String, info: SensorInfo): String =
        "sensor $kind info: name='${info.name}' vendor='${info.vendor}' type=${info.type} (${info.typeName}) maximumRange=${info.maximumRange} " +
            "isWakeUpSensor=${info.wakeUp} reportingMode=${reportingName(info.reportingMode)}"

    /** What brought the brightness back when the screen was lit again out of a pocket (the proximity uncovered, or the light back). */
    const val BRIGHT_POCKET = "pocket"

    /** What took the brightness down when the pocket's plan B went in. */
    const val DIM_POCKET = "pocket-dark"

    /** The numbers of one lock mode, for the line it leaves with. Times in milliseconds are said in whole seconds. */
    data class Summary(
        val afterMs: Long,
        val dimMs: Long,
        val proximityOffMs: Long,
        val wakes: Long,
        val touches: Long,
        val aborted: Long,
        val backs: Long,
        val keyguardLocks: Long,
        val focusLost: Long,
    ) {
        /** `summary after=62s dim=41s proximity-off=0s wakes=1 slide-touches=7 slide-aborted=2 back-ignored=3 keyguard-locks=0 focus-lost=1` */
        fun line(): String =
            "summary after=${s(afterMs)}s dim=${s(dimMs)}s proximity-off=${s(proximityOffMs)}s wakes=$wakes slide-touches=$touches slide-aborted=$aborted " +
                "back-ignored=$backs keyguard-locks=$keyguardLocks focus-lost=$focusLost"

        private fun s(ms: Long) = ms.coerceAtLeast(0L) / MS_PER_S
    }

    /**
     * What one lock mode counts for its summary: the touches on the track (a [Grouper]), the drags let go short, the losses of the focus, the time the display
     * was off by the proximity lock, and where the keeper's wakes and the lock screen's comings up stood when it began (the summary says the difference).
     */
    class Counters(private val startMs: Long, private val wakesAtStart: Long, private val locksAtStart: Long) {
        val touches = Grouper()
        var aborted = 0L
            private set
        var focusLost = 0L
            private set
        private var focusLostAtMs: Long? = null
        private var pausedAtMs: Long? = null
        private var proximityOffSinceMs: Long? = null
        private var proximityOffTotalMs = 0L

        /** A drag was let go short of the end. */
        fun abort() {
            aborted++
        }

        /** The focus changed at [nowMs]; the line to log, or null for a change that is not one (gained while not lost). */
        fun focus(hasFocus: Boolean, nowMs: Long): String? {
            if (hasFocus) {
                val lostAt = focusLostAtMs ?: return null
                focusLostAtMs = null
                return focusLine(true, nowMs - lostAt)
            }
            if (focusLostAtMs != null) return null
            focusLostAtMs = nowMs
            focusLost++
            return focusLine(false, null)
        }

        /** The activity's [event] at [nowMs]: the line; `resumed` says how long it was away since `paused`. */
        fun activity(event: String, nowMs: Long): String {
            val away = pausedAtMs?.let { nowMs - it }
            when (event) {
                PAUSED -> pausedAtMs = nowMs
                RESUMED -> pausedAtMs = null
            }
            return activityLine(event, away)
        }

        /** The display went off by the proximity lock at [nowMs] (said again, it counts once). */
        fun proximityOff(nowMs: Long) {
            if (proximityOffSinceMs == null) proximityOffSinceMs = nowMs
        }

        /** The display is on again, or the mode left, at [nowMs]. */
        fun proximityOn(nowMs: Long) {
            val since = proximityOffSinceMs ?: return
            proximityOffSinceMs = null
            proximityOffTotalMs += (nowMs - since).coerceAtLeast(0L)
        }

        /** The summary at [nowMs], given the time dim ([DimTrack.dimMs]), the Back count of the mode's state and where the keeper's wakes and the lock screen's counts are now. */
        fun summary(nowMs: Long, dimMs: Long, backs: Long, wakes: Long, keyguardLocks: Long): Summary {
            proximityOn(nowMs)
            return Summary(
                afterMs = nowMs - startMs, dimMs = dimMs, proximityOffMs = proximityOffTotalMs, wakes = wakes - wakesAtStart, touches = touches.total,
                aborted = aborted, backs = backs, keyguardLocks = keyguardLocks - locksAtStart, focusLost = focusLost,
            )
        }
    }

    private const val MS_PER_S = 1_000L
    private const val TENTH_MS = 100L
    private const val PERCENT = 100
}
