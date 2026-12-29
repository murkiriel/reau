package com.reau.app.ui

import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.geometry.Offset
import com.reau.app.trips.TripKind
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripReading
import com.reau.app.trips.TripStore
import com.reau.app.trips.TripView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Flat or in three dimensions: the choice the page opens with and keeps, the moment of the replay through a change, and which trips have the second. */
class TripViewerTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun reading(altitude: (Int) -> Int?) = TripReading(1, 0, keepPoints = true).apply {
        for (s in 0..600) add(TripPoint(TripKind.MOVE, s * 1_000, 100_000_000 + s * 1_350, 200_000_000, 1_500, altitude(s)))
    }

    @Test
    fun `it opens flat, and each choice is kept`() {
        val kept = ArrayList<Boolean>()
        val viewer = TripViewer { kept += it }
        assertFalse(viewer.solid)
        assertTrue(viewer.view.isHome)
        viewer.choose(true)
        viewer.choose(false)
        viewer.choose(true)
        assertTrue(viewer.solid)
        assertEquals(listOf(true, false, true), kept)
    }

    @Test
    fun `changing it in the middle of a replay keeps the moment, and whether it plays`() {
        val ride = TripPath.of(reading { 200 }).ride!!
        val player = TripPlayer(times = 1)
        val viewer = TripViewer()
        player.toggle(ride.replay)
        player.advance(ride.replay, 5_000)
        viewer.choose(true)
        assertEquals(5_000 to true, player.atMs to player.playing)
        viewer.choose(false)
        assertEquals(5_000 to true, player.atMs to player.playing)
    }

    @Test
    fun `from where it was seen is kept by the page, and the choice kept from before does not undo one just made`() {
        val kept = ArrayList<Boolean>()
        val saver = TripViewer.saver { kept += it }
        val viewer = TripViewer(solid = true, view = TripView(40f, 50f, 2f, 0.1f, -0.2f))
        val saved = with(saver) { SaverScope { true }.save(viewer) }!!
        val again = saver.restore(saved)!!
        assertEquals(viewer.view, again.view)
        again.opened(true)
        assertTrue("the choice is read again", again.solid)
        again.choose(false)
        again.opened(true)
        assertFalse(again.solid)
        assertEquals(listOf(false), kept)
    }

    @Test
    fun `the choice is in a file beside the trips, and flat until it is made`() {
        val store = TripStore(tmp.newFolder("trips")) { 0 }
        assertFalse(store.choices.solid)
        store.choices.solid = true
        assertTrue(TripStore(tmp.root.resolve("trips")) { 0 }.choices.solid)
        store.choices.solid = false
        assertFalse(store.choices.solid)
        assertEquals(emptyList<String>(), tmp.root.resolve("trips").list()!!.toList())
    }

    @Test
    fun `a trip with altitude for most of the way has the chart and the drawing in three dimensions, and another has neither`() {
        val with = TripPath.of(reading { 200 }).ride!!
        assertNotNull(with.land.solid)
        assertNotNull(with.heights)
        assertEquals(240, with.rise.size)
        for (without in listOf(reading { null }, reading { if (it < 200) 200 else null })) {
            val ride = TripPath.of(without).ride!!
            assertNull(ride.land.solid)
            assertNull(ride.heights)
            assertTrue(ride.rise.isEmpty())
        }
    }

    @Test
    fun `it is moving only while the fingers have it, however the gesture ends`() {
        val viewer = TripViewer()
        assertFalse(viewer.moving)
        viewer.moved {
            viewer.moving = true
            assertTrue(viewer.moving)
        }
        assertFalse(viewer.moving)
        assertThrows(IllegalStateException::class.java) {
            viewer.moved {
                viewer.moving = true
                error("cut short")
            }
        }
        assertFalse(viewer.moving)
    }

    @Test
    fun `the four corners of a piece of curtain are known to go with the clock or against it`() {
        val footA = Offset(10f, 100f)
        val a = Offset(10f, 40f)
        val b = Offset(30f, 50f)
        val footB = Offset(30f, 110f)
        assertTrue(goesClockwise(footA, a, b, footB))
        assertFalse("seen from the other side", goesClockwise(footB, b, a, footA))
        assertFalse("and going the other way on the screen", goesClockwise(Offset(30f, 100f), Offset(30f, 40f), Offset(10f, 50f), Offset(10f, 110f)))
    }
}
