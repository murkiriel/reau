package com.reau.app.trips

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sea level under an altitude: the table that the app carries against the full 15' model (EGM96), and what is shown of a trip with it. */
class TripGeoidTest {
    private val geoid = TripGeoid.phone

    /** Metres of the sea level over the ellipsoid, as the full grid has them: in Brazil, in India and at the corners of the world. */
    private val known = listOf(
        Triple(-23.55, -46.63, -2.2f), Triple(-22.90, -43.20, -5.5f), Triple(-15.80, -47.90, -12.5f), Triple(-1.45, -48.50, -23.9f), Triple(-30.0, -51.20, 4.7f),
        Triple(28.60, 77.20, -52.9f), Triple(19.07, 72.88, -69.3f), Triple(12.97, 77.59, -86.3f), Triple(13.08, 80.27, -92.2f), Triple(34.16, 77.58, -23.7f),
    )

    private fun at(lat: Double, lon: Double, halfM: Int?) = TripPoint(TripKind.MOVE, 0, Math.round(lat * 1e7).toInt(), Math.round(lon * 1e7).toInt(), 0, altitudeHalfM = halfM)

    @Test
    fun `the table is in the app, and says what the model says to some metres`() {
        assertTrue(geoid.known)
        // The values above are those of the node of the full grid nearest to the place, itself up to 1 m from what is between the nodes.
        for ((lat, lon, metres) in known) assertEquals("$lat $lon", metres, geoid.undulation(lat, lon), 3f)
    }

    @Test
    fun `it goes straight from node to node, around the world too, with no step`() {
        for (lat in listOf(-90.0, -45.2, 0.0, 33.3, 89.9, 90.0)) assertEquals("$lat", geoid.undulation(lat, -180.0), geoid.undulation(lat, 180.0), 0f)
        assertEquals(geoid.undulation(10.0, -179.99), geoid.undulation(10.0, 180.01), 0.01f)
        assertEquals(geoid.undulation(90.0, 0.0), geoid.undulation(90.0, 123.4), 0f)
        assertEquals("past a pole it is the pole", geoid.undulation(90.0, 5.0), geoid.undulation(91.0, 5.0), 0f)
        assertEquals(geoid.undulation(-90.0, 5.0), geoid.undulation(-99.0, 5.0), 0f)
        for (place in listOf(12.5 to 77.5, -23.5 to -46.5, 0.0 to 180.0, 0.0 to 0.0)) {
            val (lat, lon) = place
            assertEquals("$place, north and south", geoid.undulation(lat + 1e-6, lon), geoid.undulation(lat - 1e-6, lon), 0.01f)
            assertEquals("$place, east and west", geoid.undulation(lat, lon + 1e-6), geoid.undulation(lat, lon - 1e-6), 0.01f)
        }
        val half = (geoid.undulation(13.0, 77.0) + geoid.undulation(13.0, 77.5)) / 2
        assertEquals(half, geoid.undulation(13.0, 77.25), 0.01f)
        val middle = (geoid.undulation(13.0, 77.0) + geoid.undulation(12.5, 77.0)) / 2
        assertEquals(middle, geoid.undulation(12.75, 77.0), 0.01f)
    }

    @Test
    fun `an altitude of the phone is taken to the sea level, and none stays none`() {
        assertEquals("some 835 m over the ellipsoid in Bangalore are 920 over the sea", 920f, geoid.seaLevel(at(12.97, 77.59, 1_668))!!, 3f)
        assertNull(geoid.seaLevel(at(12.97, 77.59, null)))
    }

    @Test
    fun `with no table, or with a part of one, the altitude is the phone's`() {
        for (none in listOf(TripGeoid.NONE, TripGeoid.of(null), TripGeoid.of(ByteArray(100)))) {
            assertFalse(none.known)
            assertEquals(834f, none.seaLevel(at(12.97, 77.59, 1_668))!!, 0f)
        }
        val file = File("src/main/resources/geoid/egm96_half.bin").readBytes()
        assertEquals(361 * 720, file.size)
        assertArrayEquals(floatArrayOf(geoid.undulation(19.07, 72.88)), floatArrayOf(TripGeoid.of(file).undulation(19.07, 72.88)), 0f)
    }

    @Test
    fun `the chart and the moment have it, and the climb and the totals of the trip do not change`() {
        val points = route(0 to 0, 3_000 to 0, height = { 100.0 + it })
        val under = geoid.undulation(points.first().lat, points.first().lon)
        assertTrue("where these trips are it is not nothing", under > 1f || under < -1f)
        val shown = TripHeights.of(points)!!
        val raw = TripHeights.of(points, TripGeoid.NONE)!!
        for (point in points) assertEquals(raw.at(point.tMs) - under, shown.at(point.tMs), 0.6f)
        assertEquals(raw.low - under, shown.low, 0.6f)
        assertEquals(TripHeights.ofParts(listOf(points))!!.at(5_000), shown.at(5_000), 0f)
        val sum = TripSum().apply { points.forEach(::add) }
        assertEquals("the climb is of the altitudes as they were recorded", sentOf(points)!!.seen.totals, sum.totals)
    }
}
