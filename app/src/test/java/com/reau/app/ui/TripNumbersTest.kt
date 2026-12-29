package com.reau.app.ui

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun `a chart of speeds goes up to a round line over the highest of them, and half of it is round too`() {
        fun kmh(speed: Int) = speed * 100_000 / 3_600
        assertEquals(listOf(20, 20, 40, 60, 100, 120, 260), listOf(0, 19, 21, 60, 97, 119, 252).map { km.axis(kmh(it)).top })
        assertEquals("67 and 89 mph", listOf(80, 100), listOf(3_000, 3_980).map { mi.axis(it).top })
        for (numbers in listOf(km, mi)) for (most in 0..7_000 step 7) {
            val axis = numbers.axis(most)
            assertTrue("$most under ${axis.cms}", most <= axis.cms + 0.001 && axis.top % 20 == 0)
            assertEquals("the line is where its number is", "${axis.top} ${numbers.speedUnit}", numbers.speed(Math.round(axis.cms).toInt()))
        }
    }

    @Test
    fun `what is near a place is picked from four round distances of the rider's unit`() {
        assertEquals(listOf(200 to "200 m", 500 to "500 m", 1_000 to "1 km", 2_000 to "2 km"), km.nearby)
        assertEquals(listOf(161 to "0.1 mi", 483 to "0.3 mi", 805 to "0.5 mi", 1_609 to "1 mi"), mi.nearby)
        assertEquals("0,3 mi", TripNumbers(miles = true, brazil).nearby[1].second)
    }

    @Test
    fun `a height in metres or in feet`() {
        assertEquals("320 m", km.height(320))
        assertEquals("1.250 m", km.height(1_250))
        assertEquals("1,050 ft", mi.height(320))
        assertEquals("0 m", km.height(0))
    }

    @Test
    fun `the scale of a drawing is the longest round length that fits`() {
        assertEquals(listOf("20 m", "200 m", "500 m", "1 km", "2 km", "20 km", "1.000 km"), listOf(33.4, 499.9, 999.9, 1_000.0, 4_999.0, 49_999.0, 1_999_999.0).map { km.bar(it).text })
        assertEquals(listOf("100 ft", "1,000 ft", "5,000 ft", "1 mi", "2 mi", "50 mi"), listOf(33.4, 499.9, 1_609.0, 1_610.0, 7_999.0, 160_000.0).map { mi.bar(it).text })
        assertEquals(listOf(200.0, 2_000.0), listOf(499.9, 4_999.0).map { km.bar(it).meters })
        assertEquals("a foot is 0.3048 m", 304.8, mi.bar(499.9).meters, 0.01)
        assertEquals(3_218.688, mi.bar(7_999.0).meters, 0.001)
        for (numbers in listOf(km, mi)) for (most in generateSequence(5.0) { it * 1.07 }.takeWhile { it < 5e6 }) {
            val meters = numbers.bar(most).meters
            assertTrue("$meters of $most", meters <= most * 1.000001 && meters > most / 2.51)
        }
        assertEquals("with no size yet it is still a length", "1 m", km.bar(0.0).text)
    }

    @Test
    fun `the room on the phone in megabytes, and in kilobytes below one`() {
        assertEquals("0 KB", km.size(0))
        assertEquals("1 KB", km.size(1))
        assertEquals("1 KB", km.size(1024))
        assertEquals("10 KB", km.size(10_000))
        assertEquals("1024 KB", km.size(1024 * 1024 - 1))
        assertEquals("1,0 MB", km.size(1024 * 1024))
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
            val texts = TripNumbers(miles = false, Locale.forLanguageTag(tag)).run {
                listOf(distance(41_720), distance(12_345_678), height(1_250), size(1_363_149), speed(1_500), bar(3_000_000.0).text)
            }
            assertEquals("$tag: $texts", listOf("417", "12346", "1250", "13", "54", "2000"), texts.map { text -> text.filter(Char::isDigit) })
        }
    }
}
