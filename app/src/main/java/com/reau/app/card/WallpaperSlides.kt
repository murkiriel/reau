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
 * walks while the picture is on the dash ([tick]'s `showing`; a dash that is not receiving video, or a projection that is paused, holds it). A moving picture stays to the end of the round that is on when its time is over ([dueMs]). A current picture that is no longer marked is
 * left for the first one, with a clock of its own. The change is dry: the next picture is the next frame, nothing in between.
 */
class WallpaperSlideshow {
    private var current: String? = null
    private var shownMs = 0L
    private var lastTickMs: Long? = null

    /** The picture to have on the dash at [nowMs]: null when none is marked. [showing] is whether the dash is being sent the video now; the time that passes while it is not counts for nothing. */
    @Synchronized
    fun tick(ids: List<String>, intervalMs: Long, nowMs: Long, showing: Boolean, lapMs: (String) -> Long? = { null }): String? {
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
                if (shownMs >= dueMs(intervalMs, lapMs(now))) arrive(ids[(ids.indexOf(now) + 1) % ids.size])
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

    /**
     * How long until the current picture's time is over, for [intervalMs] and its round of [lapMs] (null: a still one); null with nothing to wait for. With nothing showing at the last [tick]
     * the time is held, so there is nothing to wait for either: the same rest said again and again would wake the clock every few milliseconds for as long as the dash is away.
     */
    @Synchronized
    fun leftMs(ids: List<String>, intervalMs: Long, lapMs: Long? = null): Long? =
        if (ids.size < 2 || current == null || lastTickMs == null) null else (dueMs(intervalMs, lapMs) - shownMs).coerceAtLeast(0L)

    /** The current picture begins again (a moving one that starts from its first picture): its time counts from here. */
    @Synchronized
    fun restart() {
        shownMs = 0L
    }

    companion object {
        /** How long a picture stays: the interval, and for a moving one (a round of [lapMs]) until the first end of a round at or after it, so a video is never cut in the middle. */
        fun dueMs(intervalMs: Long, lapMs: Long?): Long = if (lapMs == null || lapMs <= 0L) intervalMs else (intervalMs + lapMs - 1) / lapMs * lapMs
    }
}

/**
 * What the loop that runs the slides decides at the end of each round, with no Android in it so that it is tested as behavior (WallpaperSlideLoopTest): when it looks again, whether the picture
 * that is up needs drawing, and which failure of a round is said in the log (a round that fails fails again every second, so the same failure is said once, not at every round).
 */
object WallpaperSlideLoop {
    /** When the loop looks again. */
    enum class Pause {
        /** One tick of the clock: two or more pictures are marked, so the time to the next one is being counted. */
        ONE_TICK,

        /** Until the gallery changes or a while has passed: none is marked and the dash has the default road, which follows the sun and the weather ([RoadWallpaper]). */
        ROAD_TICK,

        /** Until the gallery changes: with fewer than two marked there is no clock to look at (a round that failed, with nothing known, is looked at again at the next tick). */
        UNTIL_GALLERY_CHANGES,
    }

    /** The pause after a round that left [marked] pictures in play (null: the round failed and nothing is known), [road] saying whether the default road is what the dash has. */
    fun pauseAfter(marked: Int?, road: Boolean = false): Pause = when {
        marked == null || marked >= 2 -> Pause.ONE_TICK
        road -> Pause.ROAD_TICK
        else -> Pause.UNTIL_GALLERY_CHANGES
    }

    /** Whether the picture [current] has to be drawn now: there is one, and it is not the one drawn last ([drawn]). */
    fun <T : Any> needsDraw(current: T?, drawn: T?): Boolean = current != null && current != drawn

    /**
     * The failures of the rounds, told in the log once for as long as they last: the same failure at every round is said the first time only, another failure is said, and a round that goes well
     * ends the episode (the same failure after it is said again). Safe from several threads.
     */
    class Failures {
        private var last: String? = null

        /** [failure] is what a round failed with: the line to say now, or null when the previous round failed with the same thing. */
        @Synchronized
        fun told(failure: String): String? = if (failure == last) null else failure.also { last = it }

        /** A round went well. */
        @Synchronized
        fun recovered() {
            last = null
        }
    }
}
