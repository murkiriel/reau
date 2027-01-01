package com.reau.app.trips

/** Over three thousand points, the better part of an hour of movement: far more than a trip of less than [TripRules.LEAST_TRIP_M] has. */
private const val MOST_LEFTOVER_BYTES = 64 * 1024L

/** What the time of day may be set by between the end of a trip and now. */
private const val CLOCK_LEEWAY_MS = 60_000L

/**
 * Erases the trip [id] if it is none to keep ([isKept]) and nothing else can be said for it: in doubt it stays, as one received, a part of one, one with a name or a note, one not read whole or one that REau may
 * still go on with ([TripWriter.resume]); and none while a copy is coming back, but for the [ownRestores] of who asks. Where the bike was left stays: the rider did not ask for an erasing. True when it was erased.
 */
internal fun TripStore.eraseLeftover(id: Long, nowMs: Long, ownRestores: Int = 0): Boolean = synchronized(this) {
    restoring.get() <= ownRestores && isLeftover(id, nowMs) && erase(id)
}

private fun TripStore.isLeftover(id: Long, nowMs: Long): Boolean {
    val entry = entry(id)?.takeIf { it.readable && it.totals.meters < TripRules.LEAST_TRIP_M && nowMs - it.endMs > TripRules.PAUSE_MS + CLOCK_LEEWAY_MS }
    // Received, a part of a ride, made of others or written on by the rider: none of these is what the recorder left behind.
    val brought = origins.isReceived(id) || partials.of(id) != null
    val worked = seams.fileOf(id).exists() || notes.fileOf(id).exists()
    if (entry == null || brought || worked) return false
    val points = read(id, keepPoints = false)?.takeIf { !it.damaged && it.sum.totals.meters < TripRules.LEAST_TRIP_M }
    // Read once, and decided by that reading: a second one that failed would give none.
    return points != null && marks.whole()?.let { places -> !isKept(id, entry.totals.meters) { places } } == true
}

/**
 * [eraseLeftover] for each one that may be one, before a new recording: a short one whose mark was taken back while REau might still go on with it. By the size of its file first: a larger one is not opened.
 */
internal fun TripStore.eraseLeftovers(nowMs: Long) {
    for (id in ownIds().filter { fileOf(it).length() <= MOST_LEFTOVER_BYTES }) eraseLeftover(id, nowMs)
}
