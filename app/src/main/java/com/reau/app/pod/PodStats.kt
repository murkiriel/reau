package com.reau.app.pod

/** What the pod's writer has done, counted from its start: screen frames written well, frames the guard refused, screens a newer one took the place of, and writes that failed. */
data class PodCounters(val frames: Int = 0, val refused: Int = 0, val dropped: Int = 0, val failed: Int = 0) {
    operator fun minus(other: PodCounters) = PodCounters(frames - other.frames, refused - other.refused, dropped - other.dropped, failed - other.failed)
}

/**
 * The line of the pod mode that comes every [everyMs] (as the `aa-stats` of Android Auto's side does), for the ride log: what the window sent to the pod, the state of the link, the
 * last maneuver (the icon's code) with its distance, and whether a call is ringing, then the totals of the run. It says nothing that identifies the pod (no address, no serial, no PIN).
 * Called from one thread (the pod's handler); a run starts with [restart].
 */
class PodStats(private val everyMs: Long = EVERY_MS) {
    private var lastAtMs = NEVER
    private var base = PodCounters()
    private var last = PodCounters()

    /** A new run: the counters count from [counters]. */
    fun restart(now: Long, counters: PodCounters) {
        lastAtMs = now
        base = counters
        last = counters
    }

    /** The line for the window that ends at [now], or null when [everyMs] have not passed since the last (or since [restart]). */
    fun line(now: Long, counters: PodCounters, state: PodState, nav: PodScreen.Nav?, ringing: Boolean): String? {
        if (lastAtMs == NEVER || now - lastAtMs < everyMs) return null
        val window = counters - last
        val total = counters - base
        val seconds = (now - lastAtMs) / MS_PER_S
        lastAtMs = now
        last = counters
        val every = "pod-stats ${"%.1f".format(java.util.Locale.ROOT, seconds)}s: link=$state frames=${window.frames} refused=${window.refused} " +
            "dropped=${window.dropped} failed=${window.failed}"
        val maneuver = "maneuver=${maneuver(nav)} dist=${distance(nav)} ringing=${if (ringing) "yes" else "no"}"
        return "$every $maneuver | total frames=${total.frames} refused=${total.refused} dropped=${total.dropped} failed=${total.failed}"
    }

    companion object {
        const val EVERY_MS = 5_000L
        private const val NEVER = -1L
        private const val MS_PER_S = 1_000.0
        private const val TENTH = 10

        /** The icon code of the last maneuver as `0x14`, `none` before any. */
        fun maneuver(nav: PodScreen.Nav?): String = if (nav == null) "none" else "0x%02X".format(nav.icon)

        /** The distance of the last maneuver as `30m`, `2.4km`, `98ft`, `0.3mi`; `-` before any. */
        fun distance(nav: PodScreen.Nav?): String {
            val d = nav?.distance ?: return "-"
            return when (d.unit) {
                PodUnit.METERS -> "${d.value}m"
                PodUnit.KM_TENTHS -> "${d.value / TENTH}.${d.value % TENTH}km"
                PodUnit.MILE_TENTHS -> "${d.value / TENTH}.${d.value % TENTH}mi"
                PodUnit.FEET -> "${d.value}ft"
            }
        }
    }
}
