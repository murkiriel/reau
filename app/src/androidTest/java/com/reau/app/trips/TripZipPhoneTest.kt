package com.reau.app.trips

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A zip of shared trips brought back with the phone's own parser: the file of all the trips is left at its mark, by an exception of REau's own thrown from within the parser, which the computer's parser lets through and
 * the phone's has to as well.
 */
@RunWith(AndroidJUnit4::class)
class TripZipPhoneTest {
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "trip_zip_test")

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    /** A trip of 200 seconds at 15 m/s to the north that began at [id]. */
    private fun keep(store: TripStore, id: Long) {
        val points = List(200) { TripPoint(TripKind.MOVE, it * 1_000, 100_000_000 + it * 1_350, 200_000_000, errorM = 5) }
        val records = ByteArrayOutputStream().apply { (listOf(TripOffset(0, 0)) + points).forEach { write(TripFormat.record(it)) } }.toByteArray()
        val sum = TripSum().apply { points.forEach(::add) }
        store.fileOf(id).also { it.parentFile!!.mkdirs() }.writeBytes(TripFormat.header(TripHeader(0, 0, sum.totals, records.size)) + records)
    }

    @Test
    fun theFileOfAllTheTripsIsPassedOverAndNothingIsSaidToBeLacking() {
        val from = TripStore(File(folder, "from")) { 0 }
        val first = 1_774_105_200_000L
        keep(from, first)
        keep(from, first + 3_600_000)
        val shared = ByteArrayOutputStream().also { TripExport(from, 0).writeZip(from.entries(), it) }.toByteArray()
        val gpx = ZipInputStream(ByteArrayInputStream(shared)).use { zip -> generateSequence { zip.nextEntry }.map { zip.readBytes().decodeToString() }.toList() }
        assertEquals("the file of all, and one of each", 3, gpx.size)

        val tracks = ArrayList<TripGpxTrack>()
        val passed = TripGpxReader({ 0 }) { tracks += it }.read(ByteArrayInputStream(gpx.first().toByteArray()), passTogether = true)
        assertEquals("passed over, and nothing of it read", true to 0, passed.passed to tracks.size)

        val back = TripCopy(TripStore(File(folder, "to")) { 0 }).read({ ByteArrayInputStream(shared) })
        assertEquals(2, back.added)
        assertEquals(0, back.had)
        assertFalse("${back.why}", back.lacking)
    }
}
