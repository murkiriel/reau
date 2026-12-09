package com.reau.app.card

/** How long each picture of the slides stays on the dash before the next one comes: the rider's choice of the four, 30 seconds when he has not chosen. */
enum class SlideInterval(val seconds: Int) {
    TEN_SECONDS(10),
    THIRTY_SECONDS(30),
    ONE_MINUTE(60),
    FIVE_MINUTES(300),
    ;

    val ms: Long get() = seconds * MS_PER_SECOND

    companion object {
        private const val MS_PER_SECOND = 1_000L

        val DEFAULT = THIRTY_SECONDS

        /** The interval of [seconds] (what the gallery's file keeps); [DEFAULT] for a number that is none of the four or none at all. */
        fun ofSeconds(seconds: Int?): SlideInterval = entries.firstOrNull { it.seconds == seconds } ?: DEFAULT
    }
}

/**
 * The slides of the wallpaper, as a state machine with no Android in it: of the pictures the rider marked (in a stable order), which one is on the dash now. One picture only is that
 * picture, with no clock. With two or more, the next one in the order (the first after the last) comes once [intervalMs] of SHOWING has passed on the current one: the clock only
 * walks while the picture is on the dash ([tick]'s `showing`; a dash that is not receiving video, or a projection that is paused, holds it). A current picture that is no longer marked is
 * left for the first one, with a clock of its own. The change is dry: the next picture is the next frame, nothing in between.
 */
class WallpaperSlideshow {
    private var current: String? = null
    private var shownMs = 0L
    private var lastTickMs: Long? = null

    /** The picture to have on the dash at [nowMs]: null when none is marked. [showing] is whether the dash is being sent the video now; the time that passes while it is not counts for nothing. */
    @Synchronized
    fun tick(ids: List<String>, intervalMs: Long, nowMs: Long, showing: Boolean): String? {
        val last = lastTickMs
        val elapsed = if (showing && last != null) (nowMs - last).coerceAtLeast(0L) else 0L
        // With less than two pictures there is no clock: the one that is marked next starts from now, not from the last time anything was looked at.
        lastTickMs = if (showing && ids.size >= 2) nowMs else null
        if (ids.isEmpty()) {
            current = null
            shownMs = 0L
            return null
        }
        val now = current
        when {
            ids.size == 1 -> arrive(ids[0])
            now == null || now !in ids -> arrive(ids[0])
            else -> {
                shownMs += elapsed
                if (shownMs >= intervalMs) arrive(ids[(ids.indexOf(now) + 1) % ids.size])
            }
        }
        return current
    }

    private fun arrive(id: String) {
        if (current != id) current = id
        shownMs = 0L
    }

    /** The picture that comes after the current one in [ids] (to have it ready); null when there is only one or none. */
    @Synchronized
    fun upcoming(ids: List<String>): String? {
        val now = current ?: return null
        if (ids.size < 2 || now !in ids) return null
        return ids[(ids.indexOf(now) + 1) % ids.size]
    }

    /** How long until the current picture's time is over, for [intervalMs]; null with nothing to wait for. */
    @Synchronized
    fun leftMs(ids: List<String>, intervalMs: Long): Long? = if (ids.size < 2 || current == null) null else (intervalMs - shownMs).coerceAtLeast(0L)
}
