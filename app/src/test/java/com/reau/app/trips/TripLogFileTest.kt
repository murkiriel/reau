package com.reau.app.trips

import com.reau.app.data.LogFiles
import com.reau.app.data.RideDiagnostics
import java.io.File
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** When each projection of a file of the ride log was, worked out from the file alone: its lines say the hour, but neither the day nor the time zone. */
class TripLogFileTest {
    @get:Rule val tmp = TemporaryFolder()
    private val zone = TimeZone.getDefault()

    @After
    fun tearDown() {
        TimeZone.setDefault(zone)
        RideDiagnostics.testOnlyReset()
    }

    private fun read(file: File) = checkNotNull(TripLogFile.of(file) { true })

    @Test
    fun `the log that REau writes is read, and the made-up one of these tests is like it`() {
        val dir = tmp.newFolder("diag")
        RideDiagnostics.testOnlyUseDir(dir, today = { "20260321" })
        val before = System.currentTimeMillis()
        RideDiagnostics.startProcess("app")
        RideDiagnostics.log("ui", "before")
        RideDiagnostics.start("rider")
        val on = System.currentTimeMillis()
        RideDiagnostics.warn("wifi", "one")
        Thread.sleep(30)
        RideDiagnostics.log("detail", "two")
        RideDiagnostics.stop("rider")
        RideDiagnostics.logAndWait("ui", "after", timeoutMs = 20_000)
        val file = dir.listFiles()!!.single { it.name.startsWith("ride-") }
        val log = read(file)
        assertTrue(log.opensProcess)
        assertTrue("${log.startMs - before}", log.startMs - before in -50..2_000)
        val part = log.parts.single()
        assertTrue("${part.baseMs - on}", part.baseMs - on in -2_000..50)
        assertTrue(part.endMs - part.startMs in 30..2_000)
        val real = ArrayList<String>()
        TripLogReader.read(file, part.from, part.to) { real += it.text }
        assertEquals(listOf("[wifi] W: one", ""), real)

        val made = MadeUpPhone(tmp.newFolder()).process().say("[ui] before").turnOn().say("[wifi] W: one").pass(30).say("[detail] two").turnOff().say("[ui] after").file
        fun shape(of: File) = of.readLines().map { line -> line.replace(Regex("""^[\d:.]+  (\+[ \d]{6}ms)?"""), "") }.filterNot { it.startsWith("==== ") }
        assertEquals(shape(file).filterNot { "diag " in it }, shape(made))
        assertEquals("the hour and the offset are as wide", listOf(11, 11), listOf(file, made).map { of -> of.readLines().first { "W: one" in it }.let { it.indexOf('[') - it.indexOf('+') } })
    }

    @Test
    fun `each projection has its times, over midnight, whatever time zone the phone was in and the reader is`() {
        // Midnight comes in the first projection, or after the second.
        for (length in listOf(180_000, 60_000)) for ((offset, now) in listOf(-180 to "America/Sao_Paulo", 330 to "Pacific/Auckland", 0 to "Asia/Kolkata")) {
            TimeZone.setDefault(TimeZone.getTimeZone(now))
            // 23:58 there.
            val phone = MadeUpPhone(tmp.newFolder(), nowMs = FakeClock.NOON - (offset + 15 * 60 - (23 * 60 + 58)) * 60_000L, offsetMin = offset).process().pass(5_000)
            val first = phone.nowMs
            phone.turnOn().say("[ui] a").pass(length).say("[ui] b").turnOff().pass(7_000).say("[ui] between").pass(3_000)
            val second = phone.nowMs
            phone.turnOn().say("[ui] c").pass(10_000).say("[detail] d").pass(90_000).raw("---- x ----")
            val log = read(phone.file)
            assertEquals(now, listOf(first, second), log.parts.map { it.baseMs })
            assertEquals(listOf(first, second), log.parts.map { it.startMs })
            assertEquals(listOf(first + length, second + 10_000), log.parts.map { it.endMs })
            assertEquals(first - 5_000, log.startMs)
        }
    }

    @Test
    fun `a line some milliseconds out of order is that, and not a day later`() {
        val phone = MadeUpPhone(tmp.newFolder()).process().turnOn()
        val on = phone.nowMs
        phone.pass(5_000).say("[ui] a").turnOff().set(-20).raw("---- by another thread ----")
        assertEquals(listOf(on), read(phone.file).parts.map { it.baseMs })
        phone.pass(1_000).say("[ui] b")
        assertEquals(listOf(on), read(phone.file).parts.map { it.baseMs })
    }

    @Test
    fun `a clock set back or ahead in a projection leaves its start where it was`() {
        for (set in listOf(-3_600_000L, 5_400_000L)) {
            val phone = MadeUpPhone(tmp.newFolder()).process().turnOn()
            val on = phone.nowMs
            phone.pass(600_000).say("[ui] a").set(set).say("[ui] b").pass(60_000).say("[ui] c")
            val part = read(phone.file).parts.single()
            assertEquals(on, part.baseMs)
            assertEquals("the latest hour in it", maxOf(on + 600_000, phone.nowMs), part.endMs)
        }
    }

    @Test
    fun `a day that turned goes on in a file that no process began`() {
        val phone = MadeUpPhone(tmp.newFolder()).process().turnOn().pass(1_000).say("[ui] a").pass(60_000).roll().say("[ui] b").pass(5_000).say("[ui] c")
        val log = read(phone.file)
        assertFalse(log.opensProcess)
        assertEquals("the start of the projection, though it is in the other file", FakeClock.NOON, log.parts.single().baseMs)
        assertEquals(FakeClock.NOON + 61_000, log.parts.single().startMs)
    }

    @Test
    fun `how the ones before ended is kept with its place, and a file with no line says nothing`() {
        val phone = MadeUpPhone(tmp.newFolder()).process().say("[exit] past exit: x").say("[ui] a").say("[exit] past exit: y")
        val exits = read(phone.file).exits
        assertEquals(listOf("[exit] past exit: x", "[exit] past exit: y"), exits.map { it.text })
        assertEquals("12:00:00.000             [exit] past exit: y", MadeUpPhone.lineAt(LogFiles.Spot(phone.file, exits[1].at)))
        assertNull(TripLogFile.of(tmp.newFile("empty.log")) { true })
        assertNull(TripLogFile.of(tmp.newFile("dirt.log").apply { writeText("x\n\ny\n") }) { true })
    }
}
