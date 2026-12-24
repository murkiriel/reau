package com.reau.app.dash.nav

import com.reau.app.aa.NavGuidance
import com.reau.app.dash.protocol.DashCommands
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The arrival time as each phone writes it, read as the 24-hour clock of the panels: the card of the dash showed 03:03 for the whole route when it was not in the English or the Spanish way. */
class ArrivalClockTest {
    private val early = LocalTime.of(1, 10)
    private val afternoon = LocalTime.of(13, 5)

    /** 2:35 in the afternoon, and at night, as Android writes it in each language and region. */
    private val byLanguage = mapOf(
        "Korean" to ("오후 2:35" to "오전 2:35"), "Thai" to ("2:35 หลังเที่ยง" to "2:35 ก่อนเที่ยง"), "Hindi" to ("2:35 pm" to "2:35 am"), "Hindi of Android 10" to ("2:35 अपराह्न" to "2:35 पूर्वाह्न"),
        "Indonesian, 12 hours" to ("2.35 PM" to "2.35 AM"), "Spanish" to ("2:35\u202Fp.\u00A0m." to "2:35\u202Fa.\u00A0m."), "Malay" to ("2:35 PTG" to "2:35 PG"), "Tamil" to ("பிற்பகல் 2:35" to "முற்பகல் 2:35"),
        "Marathi" to ("२:३५ PM" to "२:३५ AM"), "Bengali" to ("২:৩৫ PM" to "২:৩৫ AM"), "Kannada" to ("02:35 ಅಪರಾಹ್ನ" to "02:35 ಪೂರ್ವಾಹ್ನ"), "Chinese" to ("下午2:35" to "凌晨2:35"),
        "Greek" to ("2:35 μ.μ." to "2:35 π.μ."), "Arabic" to ("\u200F٢:٣٥ م" to "\u200F٢:٣٥ ص"), "English" to ("2:35\u202FPM" to "2:35\u202FAM"),
    )

    @Test
    fun `half past two and five in the afternoon, and at night, in every way a phone writes them`() {
        for ((language, said) in byLanguage) {
            assertEquals(language, "1435", ArrivalClock.digits(said.first, afternoon))
            assertEquals("$language, at night", "0235", ArrivalClock.digits(said.second, early))
        }
    }

    @Test
    fun `a 24-hour clock is the same whatever its digits and what stands between them`() {
        for (said in listOf("14:35", "14.35", "14 h 35", "14h35", "\u200E14:35", "14:35 ч.", "١٤:٣٥", "१४:३५", "۱۴:۳۵")) {
            assertEquals(said, "14:35", ArrivalClock.of(said, early))
        }
        assertEquals("as it was said", "9:05", ArrivalClock.of("9:05", afternoon))
        assertEquals("the card's bytes are digits of the Latin alphabet", "1435", ArrivalClock.digits("१४:३५", early))
    }

    @Test
    fun `a word that is not told apart is the half of the day the rider arrives in`() {
        assertEquals("twelve and a half, at noon", "12:30", ArrivalClock.of("오후 12:30", LocalTime.of(11, 50)))
        assertEquals("five past midnight, the night before", "00:05", ArrivalClock.of("오전 12:05", LocalTime.of(23, 30)))
        assertEquals("a long route", "02:35", ArrivalClock.of("오전 2:35", LocalTime.of(15, 40)))
        assertEquals("a route running a few minutes late is not one of tomorrow", "14:35", ArrivalClock.of("오후 2:35", LocalTime.of(14, 41, 20)))
    }

    @Test
    fun `a text that is no time of day is none`() {
        for (bad in listOf("", "soon", "오후", "오후 25:10", "2:3 오후", "14:35:20", "오후 2:75", "PM 14:35", "2023 12 24")) assertNull(bad, ArrivalClock.of(bad, afternoon))
        assertEquals("four digits are the card's own way", "1845", ArrivalClock.digits("1845", afternoon))
    }

    @Test
    fun `without a time in the text the dash shows now and the seconds left, not the card's 03 03`() {
        val g = NavGuidance(active = true, maneuverType = 36, timeToArrivalSeconds = 1_800L)
        assertEquals("14:05:10 and half an hour, to the nearest minute", "14:35", AaManeuvers.toDash(g, now = LocalTime.of(14, 5, 10))?.eta)
        assertEquals("over midnight", "00:20", AaManeuvers.toDash(g.copy(estimatedTimeAtArrival = "soon"), now = LocalTime.of(23, 50))?.eta)
        assertEquals("the text comes first", "14:40", AaManeuvers.toDash(g.copy(estimatedTimeAtArrival = "14:40"), now = LocalTime.of(14, 5, 10))?.eta)
        assertNull("neither the time nor the seconds", AaManeuvers.toDash(g.copy(timeToArrivalSeconds = -1L), now = afternoon)?.eta)
    }

    @Test
    fun `the time left is counted from the arrival in any language`() {
        val g = NavGuidance(active = true, maneuverType = 36, estimatedTimeAtArrival = "오후 2:35")
        val nav = AaManeuvers.toDash(g, now = LocalTime.of(14, 20, 30))!!
        assertEquals("14:35", nav.eta)
        assertEquals(900L, nav.remainingSeconds)
        assertEquals(DashCommands.REMAINING_OMIT, AaManeuvers.toDash(g.copy(estimatedTimeAtArrival = "오후"), now = afternoon)!!.remainingSeconds)
    }
}
