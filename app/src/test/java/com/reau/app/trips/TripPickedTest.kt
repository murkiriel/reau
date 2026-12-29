package com.reau.app.trips

import com.reau.app.fuzz.Seeded
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the page of the trips shows of them: a week, a month, a year or all, from one with trips to the next, and only the ones with the words looked for. */
class TripPickedTest {
    /** A trip at 10 in the morning of [date], by a clock [offsetMin] ahead of UTC. */
    private fun trip(date: String, name: String = "", text: String = "", offsetMin: Int = -180, hour: Int = 10) = TripEntry(
        LocalDate.parse(date).toEpochDay() * TripDays.DAY_MS + hour * 3_600_000L - offsetMin * 60_000L, offsetMin, offsetMin, TripTotals(meters = 1_000), note = TripNote(name, text),
    )

    private val trips = listOf(
        trip("2027-01-02", "Praia"), trip("2026-12-28", "São João del-Rei", "Chuva na descida"), trip("2026-12-27"), trip("2026-12-20", "Serra do Mar"), trip("2026-11-30"), trip("2026-03-01", "serra gaúcha"),
        trip("2024-02-29"),
    )

    private fun pick(span: TripSpan, day: String? = null, words: String = "", weekStart: DayOfWeek = DayOfWeek.MONDAY, of: List<TripEntry> = trips) =
        TripPicked.of(of, TripWish(span, day?.let { LocalDate.parse(it).toEpochDay() }, words), weekStart)

    private fun days(picked: TripPicked) = picked.trips.map { date(TripDays.dayOf(it.id, it.startOffsetMin)) }
    private fun date(day: Long?) = day?.let { LocalDate.ofEpochDay(it).toString() }
    private fun TripPicked.period() = "${date(days.first)} ${date(days.last)}"

    @Test
    fun `at first they are all there, in their order, with nothing before nor after`() {
        val picked = TripPicked.of(trips, TripWish(), DayOfWeek.SUNDAY)
        assertEquals(trips, picked.trips)
        assertNull(picked.before)
        assertNull(picked.after)
    }

    @Test
    fun `a week, a month and a year are the calendar's, and the last one with a trip comes first`() {
        assertEquals("2026-12-28 2027-01-03", pick(TripSpan.WEEK).period())
        assertEquals(listOf("2027-01-02", "2026-12-28"), days(pick(TripSpan.WEEK)))
        assertEquals("where the week begins on Sunday", "2026-12-27 2027-01-02", pick(TripSpan.WEEK, weekStart = DayOfWeek.SUNDAY).period())
        assertEquals(3, pick(TripSpan.WEEK, weekStart = DayOfWeek.SUNDAY).trips.size)
        assertEquals("2027-01-01 2027-01-31", pick(TripSpan.MONTH).period())
        assertEquals("2026-01-01 2026-12-31", pick(TripSpan.YEAR, "2026-07-10").period())
        assertEquals(listOf("2026-12-28", "2026-12-27", "2026-12-20", "2026-11-30", "2026-03-01"), days(pick(TripSpan.YEAR, "2026-07-10")))
        assertEquals("a year with a day more", "2024-01-01 2024-12-31", pick(TripSpan.YEAR, "2024-02-29").period())
        assertEquals("2024-02-01 2024-02-29", pick(TripSpan.MONTH, "2024-02-29").period())
    }

    @Test
    fun `each arrow goes to the next period with a trip, over the ones with none, and back by the same ones`() {
        for (span in listOf(TripSpan.WEEK, TripSpan.MONTH, TripSpan.YEAR)) for (weekStart in DayOfWeek.entries) {
            val back = generateSequence(pick(span, weekStart = weekStart)) { now -> now.before?.let { pick(span, date(it), weekStart = weekStart) } }.toList()
            assertEquals("$span $weekStart: every trip is in one of them, once", trips, back.flatMap { it.trips })
            assertTrue(back.all { it.trips.isNotEmpty() })
            val forth = generateSequence(back.last()) { now -> now.after?.let { pick(span, date(it), weekStart = weekStart) } }.toList()
            assertEquals("$span $weekStart", back.map { it.days }, forth.map { it.days }.reversed())
        }
        assertEquals(listOf("2027-01-01 2027-01-31", "2026-12-01 2026-12-31", "2026-11-01 2026-11-30", "2026-03-01 2026-03-31", "2024-02-01 2024-02-29"),
            generateSequence(pick(TripSpan.MONTH)) { now -> now.before?.let { pick(TripSpan.MONTH, date(it)) } }.map { it.period() }.toList())
    }

    @Test
    fun `the trips of any calendar are each in one period of it`() {
        val random = Seeded.random(11)
        repeat(60) { theyAreEachInOne(random, it) }
    }

    private fun theyAreEachInOne(random: Random, round: Int) {
        val made = List(random.nextInt(40) + 1) { trip(LocalDate.ofEpochDay(20_000L + random.nextInt(900)).toString(), offsetMin = random.nextInt(1_600) - 700, hour = random.nextInt(24)) }.sortedByDescending { it.id }
        val span = TripSpan.entries[random.nextInt(3)]
        val weekStart = DayOfWeek.entries[random.nextInt(7)]
        val all = generateSequence(pick(span, weekStart = weekStart, of = made)) { now -> now.before?.let { pick(span, date(it), weekStart = weekStart, of = made) } }.toList()
        assertEquals("round $round", made.size, all.sumOf { it.trips.size })
        assertEquals("round $round", made.toSet(), all.flatMap { it.trips }.toSet())
        for ((new, old) in all.zipWithNext()) assertTrue("round $round", old.days.last < new.days.first)
    }

    @Test
    fun `the period stays when its day has no trip any more, and gives way to its neighbour when none of it is left`() {
        assertEquals("one of the two of the month was erased, the one that was asked for", listOf("2026-12-28", "2026-12-27", "2026-12-20"), days(pick(TripSpan.MONTH, "2026-12-01")))
        assertEquals("2026-11-01 2026-11-30", pick(TripSpan.MONTH, "2026-11-02").period())
        assertEquals("none in October: the one before it", "2026-03-01 2026-03-31", pick(TripSpan.MONTH, "2026-10-15").period())
        assertEquals("none before it: the one after", "2024-02-01 2024-02-29", pick(TripSpan.MONTH, "2023-05-01").period())
        assertEquals("2027-01-01 2027-01-31", pick(TripSpan.MONTH, "2031-01-01").period())
        val none = pick(TripSpan.MONTH, "2026-12-01", of = emptyList())
        assertEquals(emptyList<TripEntry>(), none.trips)
        assertNull(none.before ?: none.after)
    }

    @Test
    fun `from a month to a week or a year the calendar stays where it was`() {
        val november = pick(TripSpan.MONTH, "2026-12-28").before!!
        assertEquals("2026-11-30 2026-12-06", pick(TripSpan.WEEK, date(november)).period())
        assertEquals("2026-01-01 2026-12-31", pick(TripSpan.YEAR, date(november)).period())
    }

    @Test
    fun `a trip is of the day where it began, by the clock of there`() {
        val night = trip("2026-12-31", hour = 23)
        assertEquals("2026-12-01 2026-12-31", pick(TripSpan.MONTH, of = listOf(night)).period())
        assertEquals("the same moment, in Japan", "2027-01-01 2027-01-31", pick(TripSpan.MONTH, of = listOf(night.copy(startOffsetMin = 540))).period())
    }

    @Test
    fun `the words are looked for in the names and in the notes, with no care for capitals, accents nor order`() {
        fun found(words: String, span: TripSpan = TripSpan.ALL) = pick(span, words = words).trips.map { it.note.name }
        assertEquals(listOf("Serra do Mar", "serra gaúcha"), found("SERRA"))
        assertEquals(listOf("São João del-Rei"), found("joao sao"))
        assertEquals(listOf("São João del-Rei"), found(" JOÃO  sao\u0303 "))
        assertEquals("in its note", listOf("São João del-Rei"), found("chuva"))
        assertEquals("some of a word is enough", listOf("serra gaúcha"), found("gau"))
        assertEquals(emptyList<String>(), found("serra praia"))
        assertEquals("nothing to look for finds all", trips.size, found("  ").size)
        assertEquals("the periods are of the trips found", listOf("Serra do Mar"), found("serra", TripSpan.MONTH))
        assertEquals("2026-03-01", date(pick(TripSpan.MONTH, words = "serra").before))
        assertEquals("a name and a note are not read as one", emptyList<String>(), found("reichuva"))
    }

    @Test
    fun `only the accents of the Latin letters do not count, a mark in Hindi or in Thai makes another word`() {
        fun found(name: String, words: String) = pick(TripSpan.ALL, words = words, of = listOf(trip("2026-12-28", name))).trips.size
        assertEquals("a bridge, and not a moment", 1 to 0, found("पुल तक", "पुल") to found("पुल तक", "पल"))
        assertEquals("a home, and not something that opens", 1 to 0, found("กลับบ้าน", "บ้าน") to found("กลับบ้าน", "บาน"))
        assertEquals("a letter in one sign or in two is the same", 1, found("\u0938\u092B\u093C\u0930", "\u0938\u095E\u0930"))
    }

    @Test
    fun `its text has none of the words`() {
        assertEquals("TripWish MONTH", TripWish(TripSpan.MONTH, 20_000, "casa").toString())
        assertTrue(pick(TripSpan.ALL).toString().startsWith("com.reau.app.trips.TripPicked@"))
    }
}
