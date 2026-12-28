package com.reau.app.trips

import com.reau.app.data.LogFiles

/** What may call the rider's attention in a trip: each is something a line of the ride log says outright (the GPS, the trip's own points). What the cause was is not guessed. */
internal enum class TripTrouble {
    /** The dash, or the Pod, was gone while the bike was on. Gone because the bike was switched off, it is no trouble. */
    DASH_GONE,
    POD_GONE,

    /** The dash said nothing for some seconds and spoke again by itself. */
    DASH_MUTE,

    /** Android Auto closed its session, with nobody asking for it; by the phone's USB plugged or unplugged, only when that was on the move. */
    AUTO_CLOSED,
    AUTO_USB,

    /** Android Auto did not answer, or sent no picture. */
    AUTO_NO_PICTURE,

    /** The picture on the dash stood still. */
    PICTURE_STILL,

    /** The picture had less quality than was chosen for a while, for its frames were too big. */
    PICTURE_POOR,
    WEAK_SIGNAL,
    PHONE_HOT,

    /** REau was ended from outside; by the clearing of the recent apps; by an error of its own. */
    ENDED,
    CLEARED,
    CRASHED,
    NO_GPS,
}

/** One [trouble], at [atMs] by the phone's clock, [offsetMin] ahead of UTC there and then, the [spot] of the log that tells of it, and the last [point] of the trip by then. */
internal class TripSign(val trouble: TripTrouble, val atMs: Long, val offsetMin: Int, val spot: LogFiles.Spot, val point: TripPoint?) {
    override fun toString(): String = "TripSign $trouble"
}

/**
 * What the ride log has of a trip. [spots]: where it begins to be about it, one for each of its files, in order; none when the log was off or has been erased. [whole]: it goes from the trip's start to its end.
 * [signs]: what may call attention, in order.
 */
internal class TripLog(val spots: List<LogFiles.Spot> = emptyList(), val whole: Boolean = false, val signs: List<TripSign> = emptyList()) {
    override fun toString(): String = "TripLog"
}
