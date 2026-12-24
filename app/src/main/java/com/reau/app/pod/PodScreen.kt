package com.reau.app.pod

/** The unit of a distance on the pod's screen; [code] is the byte the pod reads in the frame. */
enum class PodUnit(val code: Int) {
    METERS(1),

    /** Tenths of a kilometre: 22.9 km is 229. */
    KM_TENTHS(2),

    /** Tenths of a mile (only seen in the pod's own protocol, not yet drawn on a real pod). */
    MILE_TENTHS(3),

    /** Feet (idem). */
    FEET(4);

    companion object {
        fun ofCode(code: Int): PodUnit? = entries.firstOrNull { it.code == code }
    }
}

/** A distance as the pod reads it: an unsigned 16-bit [value] and its [unit]. */
data class PodDistance(val value: Int, val unit: PodUnit) {
    companion object {
        val ZERO = PodDistance(0, PodUnit.METERS)
    }
}

/** What the pod's bottom line shows (three bytes of the navigation frame, which the pod draws in the mode the frame says). */
sealed interface PodBottom {
    /** Nothing known: the three bytes are FF. */
    data object None : PodBottom

    /** The distance to the end of the route. */
    data class Total(val distance: PodDistance) : PodBottom

    /**
     * The time of arrival, [hour] 0..23 and [minute] 0..59; [twelveHour] sends it as 1..12 with an AM/PM flag. On the wire the third byte (zero) is what says
     * it is a time of arrival.
     */
    data class Arrival(val hour: Int, val minute: Int, val twelveHour: Boolean) : PodBottom

    /**
     * The time left, [hours] and [minutes] (0..59). EXPERIMENTAL: the wire has no mode for it (a zero in the third byte is the time of arrival), so it is
     * the same frame as [Arrival] and the pod may draw it as a clock time. Not the default; for the bench (E5) to see what the pod writes.
     */
    data class Remaining(val hours: Int, val minutes: Int) : PodBottom
}

/** The eight sectors of the pod's compass, clockwise from north; [code] is the byte the pod reads. E, W and NW are not yet seen drawn on a real pod. */
enum class PodCompass(val code: Int) {
    N(0x10), NE(0x50), E(0x20), SE(0x70), S(0x40), SW(0x80), W(0x30), NW(0x60);

    companion object {
        private const val FULL_CIRCLE = 360f
        private const val SECTOR_DEGREES = 45f
        private const val HALF_SECTOR = 22.5f

        /** The sector of a heading in degrees clockwise from north (any value, also negative or past 360; NaN is north). */
        fun ofHeading(degrees: Float): PodCompass {
            if (degrees.isNaN() || degrees.isInfinite()) return N
            val normalized = ((degrees % FULL_CIRCLE) + FULL_CIRCLE) % FULL_CIRCLE
            return entries[((normalized + HALF_SECTOR) / SECTOR_DEGREES).toInt() % entries.size]
        }
    }
}

/**
 * How the pod's own clock is set ([PodProtocol.setTime]) and how the time of arrival goes. It follows the phone's own setting, which the caller reads (this
 * package knows nothing of Android): [ofPhone].
 */
enum class PodClockFormat {
    H24, H12;

    companion object {
        /** The format of a phone whose clock is in 24 hours ([is24Hour]) or in 12. */
        fun ofPhone(is24Hour: Boolean): PodClockFormat = if (is24Hour) H24 else H12
    }
}

/**
 * Bytes 8 to 10 of the navigation frame. [FILLER] is `FF FF 41`, which every pod seen draws, and the default. [REPEATED] is the other form seen on the wire:
 * the distance again in 8..9 and `(unit << 4) | flag` in 10, the flag being 2 when the turn is 1 to 60 m away (in metres) and 1 otherwise. What a pod does
 * with either is not known (nothing has been seen to change on the screen): [REPEATED] is for the bench (E5).
 */
enum class PodNavLayout { FILLER, REPEATED }

/** The call states the pod has a frame for. Only [RINGING] is known to draw something (the incoming-call overlay). */
enum class PodCallState(val code: Int) { ACCEPTED(1), REJECTED(2), ENDED(3), MISSED(4), RINGING(5) }

/** What the pod should show now. [Clock] is "nothing": the pod's own clock, which comes back only when the screens stop. */
sealed interface PodScreen {
    /**
     * The navigation screen: the big arrow [icon] (a code of [PodManeuverMap]), the [distance] to the maneuver, the proximity band
     * [proximity] (0..15; what the pod does with it is not known, 0 is accepted), [night], the small arrow of the maneuver after the
     * next [next] ([PodScreen.NO_NEXT] for none) and the [bottom] line. [layout]: bytes 8 to 10.
     */
    data class Nav(
        val icon: Int, val distance: PodDistance, val proximity: Int, val night: Boolean, val next: Int, val bottom: PodBottom,
        val layout: PodNavLayout = PodNavLayout.FILLER,
    ) : PodScreen

    /** A status screen: a lone [icon] ([PodManeuverMap.RECALCULATING], [PodManeuverMap.NO_DATA] or [PodManeuverMap.LOW_BATTERY]) and no distance. */
    data class Status(val icon: Int, val night: Boolean) : PodScreen

    /** The compass, for when there is no route. The pod drops the link by itself some seconds after the last time it was sent. */
    data class Compass(val sector: PodCompass, val night: Boolean) : PodScreen

    /** No screen: the pod's own clock. */
    data object Clock : PodScreen

    companion object {
        /** The small arrow when there is no maneuver after the next. */
        const val NO_NEXT = 0xFF
    }
}
