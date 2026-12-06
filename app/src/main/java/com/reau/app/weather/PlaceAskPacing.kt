package com.reau.app.weather

/**
 * How often a current location is asked of Android before a weather fetch: at most once in [gapMs] (five minutes). The fetch itself is every
 * ten minutes, so each one has its own ask; this only stops the minute-by-minute look of the projection from asking again and again while
 * there is no place at all and none can be had (the permission given, the location on, but no fix indoors), and a fetch that failed and
 * is tried again after the backoff's minute from asking twice. Pure: the caller hands in the monotonic clock and touches it only inside the keeper's lock.
 */
internal class PlaceAskPacing(private val gapMs: Long = GAP_MS) {
    private var lastAskMs: Long? = null

    /** Whether a location may be asked at [nowMs]: the first time always, then only [gapMs] after the last ask. */
    fun mayAsk(nowMs: Long): Boolean = lastAskMs?.let { nowMs - it >= gapMs } ?: true

    /** A location was asked at [nowMs]. */
    fun asked(nowMs: Long) {
        lastAskMs = nowMs
    }

    fun reset() {
        lastAskMs = null
    }

    companion object {
        const val GAP_MS = 5 * 60_000L
    }
}
