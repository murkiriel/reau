package com.reau.app.trips

/**
 * The numbers of the trip history, in one place, and what a reading of the GPS says by them. They were chosen with made-up rides (TripRidesTest has them); a real ride may ask for others, and then
 * [VERSION] goes up, so that the totals of the trips already kept are worked out again from their points.
 */
internal object TripRules {
    const val VERSION = 1

    /** A reading less sure of the place than this is not used. */
    const val MOST_ERROR_M = 25f

    /** A reading older than this when it arrives is not used: the phone hands out its last known place, hours old and far away, when the GPS is asked for. */
    const val FRESH_MS = 10_000L

    /** How far ahead of now a reading may say it is: the GPS has a clock of its own. One further ahead would hold back every reading after it. */
    private const val AHEAD_MS = 1_000L

    /** The bike moves after this many readings in a row faster than this (a walk is slower), and has stopped after that many slower than that. Each is dated from its first reading. */
    const val GO_MPS = 2f
    const val GO_READINGS = 3
    const val STOP_MPS = 1f
    const val STOP_READINGS = 5

    /**
     * After a stop, a bike that never gets to [GO_MPS], as in a queue, moves too: when it is this far from where it stopped and this many readings of the last [CREPT_MS] say that it was not standing ([STOP_MPS]). A bad GPS
     * puts a parked bike as far as that now and then, but not with so many of them. The readings are given back from the first, so waiting for the distance loses nothing.
     */
    const val CREPT_M = 100.0
    const val CREPT_READINGS = 25
    const val CREPT_MS = 5 * 60_000L

    /** No bike goes faster than this: a reading that asks for it is wrong. */
    const val MOST_MPS = 70f

    /** With no good reading for longer than this in a movement, that stretch is one with no GPS. */
    const val LOST_MS = 10_000L

    /** The straight line over a stretch with no GPS counts as distance up to this long; a longer one counts nothing. */
    const val COUNTED_GAP_MS = 5 * 60_000L

    /** The pace taken for a bike that left a stop with nobody seeing: slow even for a town, since the way it took is longer than the straight line. */
    const val UNSEEN_MPS = 5.0

    /** The distance is added in steps of at least this, so that the wavering of the GPS adds nothing. */
    const val STEP_M = 8.0

    /** Found this close to where it was last seen, after a stop or a stretch with no GPS, the bike stood there all along. */
    const val AROUND_M = 150.0

    /** A stop up to this long is part of the trip; after a longer one the next movement is another trip. REau waits the same time for a dash that went before it turns itself off. */
    const val PAUSE_MS = 20 * 60_000L

    /**
     * The rider is told before sharing of a place on the drawing where the bike stayed this long ([TripSeen.hasLongStop]): longer than the lights, the traffic and most stops for fuel, and shorter than [PAUSE_MS], so that a
     * call at somebody's is told of too.
     */
    const val LONG_STOP_MS = 10 * 60_000L

    /**
     * With the dash or the Pod gone, how long the bike may stand and still be the one that moves next (a red light or a quick stop, with only the link fallen). After longer the rider may be in something else, and what moves is of the
     * trip only if the panel comes back while it does, or no later than [BACK_MS] after.
     */
    const val ALONE_MS = 5 * 60_000L

    /** How long after a movement the panel may come back for it to have been the bike's. Shorter than [ALONE_MS]: a ride in a car that brings the rider back to the parked bike ends minutes before the bike is turned on. */
    const val BACK_MS = 2 * 60_000L

    /**
     * How fast a bike must go to start again with nothing to say that it is the one that moves, in place of [GO_MPS]: with the dash or the Pod gone, and with the Pod on its clock, which goes on after the bike is
     * switched off. A walk is often read as faster than [GO_MPS], and the rider who leaves the parked bike would go on as the ride. This is more than a jog, and a bike is over it within seconds.
     */
    const val ALONE_GO_MPS = 4f

    /** A trip shorter than this is not kept. */
    const val LEAST_TRIP_M = 150.0

    /** Of the movement before the dash or the Pod connects, or is back, this much is remembered, and goes to the trip when it does. */
    const val EARLY_MS = 5 * 60_000L

    /** The longest a trip may be: its points count milliseconds in 4 bytes. */
    const val LONGEST_MS = 7 * 24 * 3_600_000L

    /** The highest speed is one seen in two readings in a row, this close: a single one may be an error. */
    const val PAIR_MS = 2_000L

    /** An altitude less sure than this is not used. */
    private const val MOST_ALTITUDE_ERROR_M = 20f
    private val ALTITUDES = -1_000.0..10_000.0

    private val LATITUDES = -90.0..90.0
    private val LONGITUDES = -180.0..180.0

    /** Whether [fix], arriving at [nowMs], may be used at all: it says where, is sure enough of it, and is of now. */
    fun isGood(fix: TripFix, nowMs: Long): Boolean =
        fix.errorM != null && fix.errorM in 0f..MOST_ERROR_M && nowMs - fix.atMs in -AHEAD_MS..FRESH_MS && fix.lat in LATITUDES && fix.lon in LONGITUDES

    /** The speed [fix] says, or null when it says none or one that no bike has. */
    fun speedOf(fix: TripFix): Float? = fix.speedMps?.takeIf { it in 0f..MOST_MPS }

    /** Whether [fix] itself says that the bike is not standing. What its place gives does not do: one after the other, the places of a parked bike are as far apart as those of a slow queue. */
    fun goes(fix: TripFix): Boolean = (speedOf(fix) ?: 0f) >= STOP_MPS

    /** Whether nothing good was heard for too long between [before] and [fix] ([LOST_MS]). */
    fun isGap(before: TripFix?, fix: TripFix): Boolean = before != null && fix.atMs - before.atMs > LOST_MS

    /** The speed [fix] says or, when it says none, the one its place gives; null right after a gap, or with nothing [before]. */
    fun speedAt(before: TripFix?, fix: TripFix): Float? =
        speedOf(fix) ?: before?.takeIf { !isGap(it, fix) }?.let { (TripGeo.meters(it, fix) / ((fix.atMs - it.atMs) / 1000.0)).toFloat() }

    /** The altitude [fix] says, or null when it says none or is too unsure of it. */
    fun altitudeOf(fix: TripFix): Double? = fix.altitudeM?.takeIf { it in ALTITUDES && (fix.altitudeErrorM ?: 0f) in 0f..MOST_ALTITUDE_ERROR_M }

    /** Whether no bike could have gone from [from] to [to] in the time between them, both errors taken off the distance; true too when [to] is not later. */
    fun isImpossible(from: TripFix, to: TripFix): Boolean {
        val seconds = (to.atMs - from.atMs) / 1000.0
        val meters = TripGeo.meters(from, to) - (from.errorM ?: 0f) - (to.errorM ?: 0f)
        return seconds <= 0 || meters / seconds > MOST_MPS
    }
}
