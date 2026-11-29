package com.reau.app.aa

import com.reau.app.data.RideDiagnostics

/**
 * A nudge for Android Auto's frozen map, a debug build's tool (the owner's decision of 29/11/2026; nothing of it runs in a release). [StaleImage] already tells that
 * Android Auto's picture is stuck: no new picture for 15 s with the bike moving. When that happens and the maneuvers go on advancing (the route's distance still falls: it is
 * Android Auto's map that froze, not the guidance), the nudge takes the video focus away from Android Auto and gives it back, which makes it draw again and send a
 * keyframe (the transport's own focus cycle, the same that asks for a keyframe when the decoder breaks, through the same gate).
 *
 * Limits: one nudge every [MIN_GAP_MS] and [MAX_PER_TRIP] in a trip (a projection); past them it only records. Each nudge is recorded, and so is whether the picture came
 * back: a new picture of Android Auto within [BACK_WITHIN_MS] of it. Pure: the clock and the readings are passed in at each [tick] (once a second, from the loop that
 * watches Android Auto's video), so a JVM test runs it with no real time.
 */
internal class AaNudge(
    /** Takes the video focus away and gives it back, and asks for a keyframe. */
    private val nudge: () -> Unit,
    private val log: (String) -> Unit = { RideDiagnostics.log("projection", it) },
    /** Whether this is a debug build: in a release [tick] does nothing. */
    private val debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
) {
    private class Sent(val number: Int, val atMs: Long, val pictures: Long)

    private var count = 0
    private var lastAtMs: Long? = null
    private var waiting: Sent? = null
    private var limitSaid = false

    /** Nudges made in this trip. */
    val nudges: Int get() = count

    /**
     * One look, about once a second. [stale]: [StaleImage] says the picture is stuck. [kmh]: the bike's speed from the route (null: unknown). [maneuversAdvancing]: the route's
     * distance changed in the last seconds. [pictures]: Android Auto's pictures received so far (a count that only goes up).
     */
    fun tick(nowMs: Long, stale: Boolean, kmh: Double?, maneuversAdvancing: Boolean, pictures: Long) {
        if (!debugBuild) return
        measure(nowMs, pictures)
        if (stale && riding(kmh) && maneuversAdvancing) decide(nowMs, pictures) else limitSaid = false
    }

    /**
     * The dash shows its analog screen and Android Auto's video focus is taken away ([com.reau.app.service.AnalogHold]): no nudge is made and none is waited for (a picture
     * that does not come back because Android Auto was told not to draw is no failed nudge). The count of the trip stays.
     */
    fun pause() {
        waiting = null
    }

    private fun riding(kmh: Double?) = kmh != null && kmh >= StaleImage.MOVING_KMH

    /** The picture is stuck, the bike moves and the maneuvers advance: the limits of the trip and of the minute decide whether this look nudges. */
    private fun decide(nowMs: Long, pictures: Long) {
        val last = lastAtMs
        when {
            count >= MAX_PER_TRIP -> sayLimit()
            // The spacing is the normal pace of the tool, not worth a line: the nudge goes at the first look after the minute.
            last != null && nowMs - last < MIN_GAP_MS -> Unit
            else -> go(nowMs, pictures)
        }
    }

    /** The limit of the trip: it only records, and says so once for each time the picture is stuck. */
    private fun sayLimit() {
        if (!limitSaid) {
            log("Android Auto nudge held back: $MAX_PER_TRIP of $MAX_PER_TRIP nudges of this trip made, only recording (its picture is stuck again)")
        }
        limitSaid = true
    }

    private fun go(nowMs: Long, pictures: Long) {
        count++
        lastAtMs = nowMs
        waiting = Sent(count, nowMs, pictures)
        log(
            "Android Auto nudge $count of $MAX_PER_TRIP: its picture is stuck with the bike moving and the maneuvers advancing; " +
                "video focus taken away and given back, a keyframe asked for (debug build only)",
        )
        nudge()
    }

    /** Whether the picture of the last nudge came back: a new picture within [BACK_WITHIN_MS] (said once), or none (said once). */
    private fun measure(nowMs: Long, pictures: Long) {
        val sent = waiting ?: return
        val elapsed = nowMs - sent.atMs
        if (pictures > sent.pictures && elapsed <= BACK_WITHIN_MS) {
            waiting = null
            log("Android Auto nudge ${sent.number}: the picture came back, a new one $elapsed ms after it")
        } else if (elapsed >= BACK_WITHIN_MS) {
            waiting = null
            log("Android Auto nudge ${sent.number}: the picture did not come back, no new one in $BACK_WITHIN_MS ms")
        }
    }

    companion object {
        /** At most one nudge in this time. */
        const val MIN_GAP_MS = 60_000L

        /** At most this many in a trip. */
        const val MAX_PER_TRIP = 3

        /** A new picture of Android Auto within this of a nudge means it came back. */
        const val BACK_WITHIN_MS = 5_000L

        /** The route's distance changed within this long: the maneuvers are advancing ([com.reau.app.stream.NavSpeed.advancedWithin]). */
        const val ADVANCING_MS = 10_000L

        /** The tool of this build: none in a release (nothing is built, so nothing runs), the real one in a debug build. */
        fun forBuild(
            nudge: () -> Unit,
            debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
            log: (String) -> Unit = { RideDiagnostics.log("projection", it) },
        ): AaNudge? = if (debugBuild) AaNudge(nudge, log, debugBuild) else null
    }
}
