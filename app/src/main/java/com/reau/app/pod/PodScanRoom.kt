package com.reau.app.pod

import com.reau.app.dash.ScanPace

/**
 * When a scan for the pod may begin, for the two searches of [PodSession]: the one of a screen that waits, and the light one of a pod at rest ([PodRestSearch]). Android refuses an app's sixth scan in
 * 30 s, and the window of one refused would listen to nothing. That many are asked for when a pod ends its links one after the other, when the Bluetooth goes off and on, or when the connection to a
 * pod that was found keeps failing.
 *
 * No lock of its own: the session calls it inside its own, and with its own time ([clockMs]).
 */
internal class PodScanRoom(private val clockMs: () -> Long) {
    private val pace = ScanPace(LIGHT_EVERY_MS, clockMs)

    /** When the last scans began, of both searches, [MOST] of them at most. */
    private val begun = ArrayDeque<Long>()

    /** How long until a scan may begin, 0 when it may now: as soon as Android takes one more, and for a [light] one not before its distance from the last one, whichever search that was of. */
    fun leftMs(light: Boolean): Long {
        val full = if (begun.size < MOST) 0L else (begun.first() + IN_MS - clockMs()).coerceAtLeast(0L)
        return if (light) maxOf(full, pace.leftMs()) else full
    }

    /** A scan begins now. */
    fun taken() {
        pace.take(onlyIfDue = false)
        begun.addLast(clockMs())
        if (begun.size > MOST) begun.removeFirst()
    }

    companion object {
        /** Four light scans and no more fit in any [IN_MS] at this pace, so the one of a screen asked for right after them has room too. */
        const val LIGHT_EVERY_MS = 7_800L

        /** The scans that Android takes from an app in [IN_MS], which has a second over its 30: it counts from when each one reached it. */
        const val MOST = 5
        const val IN_MS = 31_000L
    }
}
