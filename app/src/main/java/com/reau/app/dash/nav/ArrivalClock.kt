package com.reau.app.dash.nav

import com.reau.app.aa.NavGuidance
import com.reau.app.dash.protocol.DashCommands
import java.time.LocalTime
import java.util.Locale

/**
 * The arrival time of Android Auto's guidance as the 24-hour clock the panels take. The navigation app writes it as the phone writes any time, in its language and region: "14:35", "2:35 PM" and
 * "2:35 p. m.", but also "오후 2:35" (Korean), "14.35" (Indonesian), "14 h 35" (Canadian French), "2:35 PTG" (Malay) or "\u0968:\u0969\u096B PM" (Marathi, in its own digits). Those were read as
 * no time of day, and the dash's card kept the 03:03 of its template for the whole route (23/12/2026).
 */
internal object ArrivalClock {
    /** The hour and the minutes, in Latin digits, with a colon, a point or an "h" between them. */
    private val SHAPE = Regex("""([0-9]{1,2})[\s\u00A0\u202F]*[:.hH][\s\u00A0\u202F]*([0-9]{2})""")
    private const val DECIMAL = 10
    private const val LAST_TWELVE_HOUR = 12
    private const val HALF_MINUTE_S = 30L
    private const val SECONDS_PER_MINUTE = 60
    private const val DAY_MIN = 1_440

    /** An arrival up to this long ago is a route running late, not one of tomorrow. */
    private const val LATE_MIN = 30

    /** The arrival of [guidance]: the one its text says, else [now] and the seconds it says are left; null when it says neither. */
    fun of(guidance: NavGuidance, now: LocalTime): String? {
        val left = guidance.timeToArrivalSeconds
        return of(guidance.estimatedTimeAtArrival, now)
            ?: if (left < 0) null else now.plusSeconds(left + HALF_MINUTE_S).let { "%02d:%02d".format(Locale.US, it.hour, it.minute) }
    }

    /**
     * [text] in 24 hours; null when it is no time of day. A time with no word goes as it was said ("9:05"), and one with AM or PM is turned by [DashCommands.clock24]. Any other word beside an hour of
     * 1 to 12 is the half of the day in a language that is not told apart here: the time is then the first of the two that [now] reaches, which is right for every route under eleven hours.
     */
    fun of(text: String, now: LocalTime): String? {
        val latin = latinDigits(text)
        val clock = SHAPE.find(latin) ?: return null
        val (hour, minute) = clock.destructured
        val around = latin.removeRange(clock.range)
        val word = around.filter(Char::isLetter).lowercase(Locale.ROOT)
        val said = "$hour:$minute"
        return when {
            around.any(Char::isDigit) || DashCommands.etaDigits(said) == null -> null
            word.isEmpty() -> said
            word == "am" || word == "pm" -> DashCommands.clock24("$said $word")
            hour.toInt() !in 1..LAST_TWELVE_HOUR -> said
            else -> listOfNotNull(DashCommands.clock24("$said am"), DashCommands.clock24("$said pm")).minByOrNull { minutesAhead(it, now) }
        }
    }

    /** The four digits of the arrival [text] ([DashCommands.etaDigits]), read as [of] reads it. */
    fun digits(text: String, now: LocalTime): String? = DashCommands.etaDigits(of(text, now) ?: text)

    private fun minutesAhead(clock: String, now: LocalTime): Int =
        Math.floorMod((LocalTime.parse(clock).toSecondOfDay() - now.toSecondOfDay()) / SECONDS_PER_MINUTE + LATE_MIN, DAY_MIN)

    /** [text] with the digits of any alphabet as 0 to 9: the dash's card takes bytes, not letters. */
    private fun latinDigits(text: String): String = text.map { if (it.isDigit()) '0' + Character.digit(it, DECIMAL) else it }.joinToString("")
}
