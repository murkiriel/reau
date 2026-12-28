package com.reau.app.ui

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** The trips' numbers as they are written, in kilometres and in miles, in the language of the screen. */
class TripNumbersTest {
    private val brazil = Locale.forLanguageTag("pt-BR")
    private val km = TripNumbers(miles = false, brazil)
    private val mi = TripNumbers(miles = true, Locale.US)

    @Test
    fun `a distance has one decimal up to a hundred`() {
        assertEquals("0,2 km", km.distance(150))
        assertEquals("41,7 km", km.distance(41_720))
        assertEquals("99,9 km", km.distance(99_949))
        assertEquals("100 km", km.distance(99_950))
        assertEquals("12.346 km", km.distance(12_345_678))
        assertEquals("0 stays a distance", "0,0 km", km.distance(0))
    }

    @Test
    fun `and in miles`() {
        assertEquals("0.1 mi", mi.distance(150))
        assertEquals("25.9 mi", mi.distance(41_720))
        assertEquals("1.0 mi", mi.distance(1_609))
        assertEquals("100 mi", mi.distance(160_934))
        assertEquals("7,671 mi", mi.distance(12_345_678))
    }

    @Test
    fun `a speed kept in centimetres a second`() {
        assertEquals("54 km/h", km.speed(1_500))
        assertEquals("34 mph", mi.speed(1_500))
        assertEquals("0 km/h", km.speed(0))
        assertEquals("120 km/h", km.speed(3_333))
    }

    @Test
    fun `a height in metres or in feet`() {
        assertEquals("320 m", km.height(320))
        assertEquals("1.250 m", km.height(1_250))
        assertEquals("1,050 ft", mi.height(320))
        assertEquals("0 m", km.height(0))
    }

    @Test
    fun `the room on the phone in megabytes`() {
        assertEquals("0,0 MB", km.size(10_000))
        assertEquals("1,3 MB", km.size(1_363_149))
        assertEquals("250.0 MB", mi.size(250L * 1024 * 1024))
    }

    @Test
    fun `a time is to the nearest minute`() {
        assertEquals(listOf(0, 0, 1, 1, 2, 60), listOf(0L, 29_999, 30_000, 89_999, 90_000, 3_570_000).map(TripNumbers::minutesOf))
    }

    @Test
    fun `the digits are the same in all ten languages`() {
        for (tag in listOf("en", "pt", "es", "it", "fr", "de", "hi", "id", "ko", "th")) {
            val texts = TripNumbers(miles = false, Locale.forLanguageTag(tag)).run { listOf(distance(41_720), distance(12_345_678), height(1_250), size(1_363_149), speed(1_500)) }
            assertEquals("$tag: $texts", listOf("417", "12346", "1250", "13", "54"), texts.map { text -> text.filter(Char::isDigit) })
        }
    }
}
