package com.reau.app.trips

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The stop on the way that the rider is told of before sharing, and what it is not. */
class TripLongStopTest {
    @get:Rule val folder = TemporaryFolder()

    private val minute = 60_000

    /** North, a point every 10 s and 150 m, [before] of them; then a stop of [stopMs], and on from there for [after] more. */
    private fun stopped(stopMs: Int, before: Int = 100, after: Int = 100): List<TripPoint> {
        fun at(i: Int, tMs: Int, kind: TripKind = TripKind.MOVE) = TripPoint(kind, tMs, 100_000_000 + i * 13_500, 200_000_000, 1_500)
        val there = before * 10_000
        return (0 until before).map { at(it, it * 10_000) } + at(before, there, TripKind.STOP) + (0..after).map { at(before + it, there + stopMs + it * 10_000) }
    }

    private fun seen(points: List<TripPoint>, meters: Int = 0) = TripHiding(TripHiding.endsOf(points), meters).of(points)!!

    @Test
    fun `ten minutes in one place are told of, and less are not`() {
        assertEquals(10 * minute.toLong(), TripRules.LONG_STOP_MS)
        assertTrue(TripRules.LONG_STOP_MS < TripRules.PAUSE_MS)
        assertTrue(seen(stopped(10 * minute)).hasLongStop())
        assertFalse(seen(stopped(10 * minute - 1_000)).hasLongStop())
        assertFalse("a light", seen(stopped(2 * minute)).hasLongStop())
    }

    @Test
    fun `it is told of with the ends hidden too, and not when it is in what is hidden`() {
        val mid = stopped(15 * minute)
        assertTrue(seen(mid, 500).hasLongStop())
        // By the start: what is hidden takes it.
        assertFalse(seen(stopped(15 * minute, before = 3, after = 200), 500).hasLongStop())
        assertTrue("shown, it is told of", seen(stopped(15 * minute, before = 3, after = 200), 0).hasLongStop())
    }

    @Test
    fun `before sharing, a stop that the hiding takes is not told of`() {
        val store = TripStore(folder.newFolder("hidden")) { 0 }
        val records = listOf<TripRecord>(TripOffset(0, 0)) + stopped(15 * minute, before = 3, after = 200)
        store.fileOf(FakeClock.NOON).writeBytes(TripFormat.header(TripHeader(0)) + records.fold(ByteArray(0)) { all, record -> all + TripFormat.record(record) })
        val trips = listOf(store.entry(FakeClock.NOON)!!)
        assertTrue(told(store, trips.single(), 0))
        assertFalse(told(store, trips.single(), 500))
    }

    /** What the page of sharing [trip] alone is told, with [meters] hidden at each end. */
    private fun told(store: TripStore, trip: TripEntry, meters: Int): Boolean {
        val reading = store.read(trip.id)!!
        return TripSent.of(trip, reading, store.cuts.plan(mapOf(trip.id to TripHiding.endsOf(reading.points)), meters).hiding)?.seen?.hasLongStop() == true
    }

    @Test
    fun `short stops and slow goes around one place add up`() {
        // Twelve minutes going to and fro across 100 m, as looking for a place to park, with no point far enough apart in time.
        val around = (0..72).map { TripPoint(TripKind.MOVE, it * 10_000, 100_000_000 + (it % 2) * 9_000, 200_000_000, 100) }
        assertTrue(seen(around).hasLongStop())
        assertFalse("the same time on the way is not a stop", seen(stopped(0, before = 200)).hasLongStop())
    }

    @Test
    fun `a way with no GPS is no stop, and standing on it is`() {
        // 100 points to the north, nothing for [ms], and 100 more from [meters] further on.
        fun unheard(ms: Int, meters: Int): Boolean {
            fun way(fromMs: Int, north: Int) = (0 until 100).map { TripPoint(TripKind.MOVE, fromMs + it * 10_000, 100_000_000 + (north + it * 150) * 90, 200_000_000, 1_500) }
            val before = way(0, 0)
            return seen(before + way(before.last().tMs + ms, 99 * 150 + meters)).hasLongStop()
        }
        assertFalse("twelve minutes on a road, with no signal", unheard(12 * minute, 15_000))
        assertFalse("half an hour on a slow one", unheard(30 * minute, 9_000))
        assertTrue("found where it was", unheard(10 * minute, 100))
        assertTrue("found not far, as with the first metres lost", unheard(12 * minute, 400))
        assertFalse("too soon", unheard(10 * minute - 1_000, 100))
        assertTrue("hours, however far", unheard(3 * 60 * minute, 20_000))
    }

    @Test
    fun `a trip made of two with a while between them is told of`() {
        val store = TripStore(folder.newFolder("trips")) { 0 }
        fun file(id: Long, points: List<TripPoint>) {
            val bytes = TripFormat.header(TripHeader(0)) + (listOf<TripRecord>(TripOffset(0, 0)) + points).fold(ByteArray(0)) { all, record -> all + TripFormat.record(record) }
            store.fileOf(id).writeBytes(bytes)
        }
        fun way(from: Int) = (from..from + 100).map { TripPoint(TripKind.MOVE, (it - from) * 10_000, 100_000_000 + it * 13_500, 200_000_000, 1_500) }
        val first = FakeClock.NOON
        val second = FakeClock.NOON + 3 * 3_600_000L
        file(first, way(0))
        file(second, way(100))
        val both = store.ids().map { store.entry(it)!! }
        assertFalse("two trips are two drawings, with nothing between", both.any { told(store, it, 0) })
        assertFalse(File(folder.root, "trips/$first.cut").exists())
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, second)))
        val one = listOf(store.entry(first)!!)
        assertTrue(told(store, one.single(), 0))
        assertTrue(told(store, one.single(), 500))
        assertFalse("looking writes nothing", File(folder.root, "trips/$first.cut").exists())
    }
}
