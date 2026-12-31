package com.reau.app.ui

import com.reau.app.trips.TripHiding
import com.reau.app.trips.TripOffer
import com.reau.app.trips.TripReel
import com.reau.app.trips.TripSent
import com.reau.app.trips.TripStore
import com.reau.app.trips.openGpx
import java.time.Instant
import java.util.Locale
import androidx.compose.runtime.mutableStateOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What goes to other people of a trip with no times: its picture, its video and the card of its file say no day, no hour, no time taken and no speed. */
class TripShareUntimedTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val numbers = TripNumbers(false, Locale.ROOT)

    /** Every day, hour and time taken is written as a word of its own, to be looked for. */
    private val say = TripSay({ "word$it" }, { _, _ -> "DATE" }, { _, _ -> "HOUR" }, { "TIME" })

    private fun offer(timed: Boolean): TripOffer {
        val points = (0 until 120).joinToString("") { i ->
            val time = if (timed) "<time>${Instant.ofEpochMilli(START + i * 1_000L)}</time>" else ""
            """<trkpt lat="${10 + i * 0.000135}" lon="${20 + i / 30 * 0.0005}"><ele>${100 + i}</ele>$time</trkpt>"""
        }
        return openGpx({ "<gpx><trk><trkseg>$points</trkseg></trk></gpx>".byteInputStream() }, { 0 }, START).offers.single()
    }

    private fun sent(timed: Boolean): TripSent {
        val offer = offer(timed)
        val reading = offer.reading()
        return TripSent.of(offer.entry, reading, TripHiding(TripHiding.endsOf(reading.points), 0))!!
    }

    /** With the numbers that the page gives to a trip of its kind when the rider picked none. */
    private fun words(sent: TripSent) = tripCardWordsOf(sent, numbers, if (sent.untimed) TripKpi.UNTIMED else TripKpi.DEFAULT, hidden = false, say)

    private fun shape(sent: TripSent) = com.reau.app.trips.TripShape.ofParts(sent.seen.parts)!!

    private fun picture(sent: TripSent): List<String> {
        val frame = TripFilmTest.Frame()
        TripCard(shape(sent), words(sent), numbers, Locale.ROOT, TripCardLook(null)).paint(frame)
        return frame.texts.map { it.first }
    }

    private fun video(sent: TripSent): List<String> {
        val story = TripFilmStory(sent, shape(sent), words(sent), numbers, Locale.ROOT)
        val frames = TripFilmFrames.of(story, TripFilmWish(solid = false, com.reau.app.trips.TripView()), TripFilmClock({ "TIME" }) { _, _ -> "HOUR" }) { "taller $it" }!!
        return listOf(0, TripFilmFrames.STILL, TripReel.FRAMES - 1).flatMap { at -> TripFilmTest.Frame().also { frames.card(at).paint(it) }.texts.map { it.first } }
    }

    private val told = Regex("""DATE|HOUR|TIME|km/h|\d:\d\d|\d ?(min|h)\b""")

    @Test
    fun `the picture says none of them, and a timed one does`() {
        val bare = picture(sent(timed = false))
        assertTrue(bare.toString(), bare.any { "km" in it || " m" in it })
        assertEquals(bare.toString(), emptyList<String>(), bare.filter(told::containsMatchIn))
        assertTrue(picture(sent(timed = true)).any(told::containsMatchIn))
    }

    @Test
    fun `nor does any frame of the video`() {
        val bare = video(sent(timed = false))
        assertTrue(bare.isNotEmpty())
        assertEquals(bare.toString(), emptyList<String>(), bare.filter(told::containsMatchIn))
        assertTrue(video(sent(timed = true)).any(told::containsMatchIn))
    }

    @Test
    fun `nor the card of its file, nor the numbers that the page offers for it`() {
        val card = fileCardOf(sent(timed = false), numbers, say.time)
        assertEquals("", card.time)
        assertTrue(card.distance.isNotEmpty())
        assertEquals(emptyList<String>(), listOf(card.called, card.fileName).filter(told::containsMatchIn))
        assertEquals("TIME", fileCardOf(sent(timed = true), numbers, say.time).time)
        val choice = TripChoiceOfPage(TripStore(folder.root) { 0 }.choices, mutableStateOf(false))
        for (kind in listOf(TripFile.PICTURE, TripFile.VIDEO)) {
            assertEquals(listOf(TripKpi.DISTANCE, TripKpi.CLIMB), listedOf(untimed = true, choice, kind))
            assertTrue(TripKpi.TOTAL_TIME in listedOf(untimed = false, choice, kind))
        }
    }

    private companion object {
        const val START = 1_700_000_000_000
    }
}
