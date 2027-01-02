package com.reau.app.ui.season

import java.time.LocalDate
import java.time.Month

/**
 * The days on which the name at the top of the main screen is dressed up (the owner's choice, 23/12/2026): Christmas on 24 and 25 December, the new year on 31 December and
 * 1 January, by the phone's own date. On every other day there is nothing: no drawing, no frame asked.
 */
enum class Season {
    CHRISTMAS, NEW_YEAR;

    companion object {
        fun of(day: LocalDate): Season? = when {
            day.month == Month.DECEMBER && day.dayOfMonth in 24..25 -> CHRISTMAS
            day.month == Month.DECEMBER && day.dayOfMonth == 31 -> NEW_YEAR
            day.month == Month.JANUARY && day.dayOfMonth == 1 -> NEW_YEAR
            else -> null
        }

        /** The year that begins: the next one on 31 December, this one on 1 January. */
        fun newYear(day: LocalDate): Int = if (day.month == Month.DECEMBER) day.year + 1 else day.year

        /** The two halves of the year, for the two sides of the name: 2027 is "20" and "27". */
        fun halves(year: Int): Pair<String, String> = "%02d".format(java.util.Locale.ROOT, year / 100) to "%02d".format(java.util.Locale.ROOT, year % 100)

        /**
         * How the drawing moves: always while the screen is seen, with the projection on too (the owner's choice of 01/01/2027), but then [SeasonPace.CALM], as an old phone needs its processor for the video. It stands still
         * only under REau's own lock ([covered]); with the phone's own lock, or another app in front, the page is stopped and asks for no frame.
         */
        fun pace(projecting: Boolean, covered: Boolean): SeasonPace = when {
            covered -> SeasonPace.STILL
            projecting -> SeasonPace.CALM
            else -> SeasonPace.FULL
        }
    }
}

/** How often the drawing of a [Season] is drawn again: never, or at the first thirtieth of a second ([com.reau.app.ui.CalmLoop]) after a rest of [restMs]. */
enum class SeasonPace(val restMs: Long) { STILL(0L), CALM(120L), FULL(0L) }
