package com.reau.app.trips

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** How much of the calendar the page of the trips shows at a time. */
internal enum class TripSpan { WEEK, MONTH, YEAR, ALL }

/**
 * What the rider wants to see of the trips: one [span] of the calendar, the one that [day] is in (days since 1970, by the clock of where each trip began; null for the last one with a trip), and of it the trips with
 * all the [words] in their name or their note.
 */
internal data class TripWish(val span: TripSpan = TripSpan.ALL, val day: Long? = null, val words: String = "") {
    override fun toString(): String = "TripWish $span"
}

/** The [trips] that are as wished, the newest first, and the [days] that they are of. [before] and [after] are each a day of the nearest period to that side with trips as wished, null when there is none. */
internal class TripPicked(val trips: List<TripEntry>, val days: LongRange, val before: Long?, val after: Long?) {
    companion object {
        private val ALWAYS = Long.MIN_VALUE..Long.MAX_VALUE

        /** The accents of the Latin letters alone: in Hindi and in Thai such a mark is a vowel or a tone, and another one is another word. */
        private val ACCENTS = Regex("[\u0300-\u036F]+")
        private val BLANKS = Regex("\\s+")

        /** What [all] the trips have for [wish]. A period with no such trip is never shown while another has some: the nearest one before it is, or else the nearest after it. */
        fun of(all: List<TripEntry>, wish: TripWish, weekStart: DayOfWeek): TripPicked {
            val words = plain(wish.words).split(BLANKS)
            val said = all.filter { trip -> plain("${trip.note.name}\n${trip.note.text}").let { text -> words.all { it in text } } }
            val days = said.map { TripDays.dayOf(it.id, it.startOffsetMin) }
            val asked = wish.day?.let { periodOf(it, wish.span, weekStart) }
            val day = days.find { asked != null && it in asked } ?: days.filter { it <= (wish.day ?: it) }.maxOrNull() ?: days.minOrNull()
            val period = day?.let { periodOf(it, wish.span, weekStart) } ?: asked ?: ALWAYS
            val shown = said.filterIndexed { i, _ -> days[i] in period }
            return TripPicked(shown, period, days.filter { it < period.first }.maxOrNull(), days.filter { it > period.last }.minOrNull())
        }

        /** The days of the week, the month or the year that [day] is in; a week begins with [weekStart]. */
        fun periodOf(day: Long, span: TripSpan, weekStart: DayOfWeek): LongRange {
            val date = LocalDate.ofEpochDay(day)
            val first = when (span) {
                TripSpan.WEEK -> date.with(TemporalAdjusters.previousOrSame(weekStart))
                TripSpan.MONTH -> date.withDayOfMonth(1)
                TripSpan.YEAR -> date.withDayOfYear(1)
                TripSpan.ALL -> return ALWAYS
            }
            val next = when (span) {
                TripSpan.WEEK -> first.plusWeeks(1)
                TripSpan.MONTH -> first.plusMonths(1)
                else -> first.plusYears(1)
            }
            return first.toEpochDay()..<next.toEpochDay()
        }

        /** [text] with its capitals and its accents gone, so that "sao joao" finds "São João". */
        private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase(Locale.ROOT).trim()
    }
}
