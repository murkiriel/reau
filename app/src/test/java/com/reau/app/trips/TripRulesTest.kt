package com.reau.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each rule of the trips at its edge, one at a time ([TripRidesTest] has them all together). */
class TripRulesTest {
    private val north = 1 / 111_195.0

    /** A reading [second] seconds in, [meters] to the north of the start. */
    private fun fix(second: Double, meters: Double = 0.0, mps: Float? = 10f, errorM: Float? = 5f) =
        TripFix((second * 1000).toLong(), 10.0 + meters * north, 20.0, errorM, mps)

    private fun TripMotion.at(fix: TripFix, panel: TripPanel = TripPanel.HERE) = take(fix, fix.atMs, panel).map { it.kind to it.fix.atMs / 1000 }

    /** A bike that moves since second 1, the last reading being second 3. */
    private fun moving() = TripMotion().apply { for (s in 1..3) at(fix(s.toDouble(), s * 10.0)) }

    @Test
    fun `the distance between two places`() {
        assertEquals("a degree of the meridian", 111_195.0, TripGeo.meters(0.0, 20.0, 1.0, 20.0), 1.0)
        assertEquals("a degree of a parallel at 60 is half", 55_597.0, TripGeo.meters(60.0, 20.0, 60.0, 21.0), 5.0)
        assertEquals("across the 180th meridian", 22_239.0, TripGeo.meters(0.0, 179.9, 0.0, -179.9), 1.0)
        assertEquals(0.0, TripGeo.meters(10.0, 20.0, 10.0, 20.0), 0.0)
        assertEquals("the other side of the world", 20_015_115.0, TripGeo.meters(0.0, 0.0, 0.0, 180.0), 1.0)
    }

    @Test
    fun `a reading that is old, from ahead, unsure or nowhere is refused`() {
        val good = fix(100.0)
        assertTrue(TripRules.isGood(good, 100_000))
        assertTrue("ten seconds old", TripRules.isGood(good, 110_000))
        assertFalse("older", TripRules.isGood(good, 110_001))
        assertTrue("a little ahead", TripRules.isGood(good, 99_000))
        assertFalse("further ahead", TripRules.isGood(good, 98_999))
        assertFalse(TripRules.isGood(good.copy(errorM = 25.01f), 100_000))
        assertFalse(TripRules.isGood(good.copy(errorM = Float.NaN), 100_000))
        assertFalse(TripRules.isGood(good.copy(errorM = -1f), 100_000))
        for (nowhere in listOf(Double.NaN, Double.POSITIVE_INFINITY, 181.0, -181.0)) assertFalse(TripRules.isGood(good.copy(lon = nowhere), 100_000))
        for (nowhere in listOf(Double.NaN, Double.NEGATIVE_INFINITY, 91.0, -91.0)) assertFalse(TripRules.isGood(good.copy(lat = nowhere), 100_000))
    }

    @Test
    fun `it moves at the third fast reading in a row, since the first`() {
        val motion = TripMotion()
        assertEquals(emptyList<Any>(), motion.at(fix(1.0, 10.0)))
        assertEquals(emptyList<Any>(), motion.at(fix(2.0, 20.0)))
        assertFalse(motion.moving)
        assertEquals(listOf(TripKind.MOVE to 1L, TripKind.MOVE to 2L, TripKind.MOVE to 3L), motion.at(fix(3.0, 30.0)))
        assertTrue(motion.moving)
        assertEquals(listOf(TripKind.MOVE to 4L), motion.at(fix(4.0, 40.0)))
    }

    @Test
    fun `a slow reading, or a hole, begins the count of the start again`() {
        val slow = TripMotion()
        slow.at(fix(1.0, 10.0))
        slow.at(fix(2.0, 20.0))
        assertEquals("exactly 2 m per second is a walk", emptyList<Any>(), slow.at(fix(3.0, 22.0, mps = 2f)))
        slow.at(fix(4.0, 32.0))
        assertEquals(emptyList<Any>(), slow.at(fix(5.0, 42.0)))
        assertEquals(3, slow.at(fix(6.0, 52.0)).size)
        val hole = TripMotion()
        hole.at(fix(1.0, 10.0))
        hole.at(fix(2.0, 20.0))
        assertEquals("after 11 s of silence", emptyList<Any>(), hole.at(fix(13.0, 130.0)))
        hole.at(fix(14.0, 140.0))
        assertEquals(listOf(TripKind.MOVE to 13L, TripKind.MOVE to 14L, TripKind.MOVE to 15L), hole.at(fix(15.0, 150.0)))
    }

    @Test
    fun `it has stopped at the fifth slow reading in a row, since the first`() {
        val motion = moving()
        for (s in 4..7) assertEquals(emptyList<Any>(), motion.at(fix(s.toDouble(), 30.0, mps = 0.9f)))
        assertTrue(motion.moving)
        assertEquals(listOf(TripKind.STOP to 4L), motion.at(fix(8.0, 30.0, mps = 0f)))
        assertFalse(motion.moving)
        assertEquals("standing says nothing more", emptyList<Any>(), motion.at(fix(9.0, 30.0, mps = 0f)))
    }

    @Test
    fun `four slow readings are only slow, and are given back`() {
        val motion = moving()
        for (s in 4..7) motion.at(fix(s.toDouble(), 30.0, mps = 0.5f))
        assertEquals((4L..8L).map { TripKind.MOVE to it }, motion.at(fix(8.0, 31.0, mps = 1f)))
        assertTrue(motion.moving)
    }

    @Test
    fun `slow readings on both sides of a hole are not a stop`() {
        val motion = moving()
        for (s in 4..7) motion.at(fix(s.toDouble(), 30.0, mps = 0f))
        assertEquals((4L..7L).map { TripKind.MOVE to it }, motion.at(fix(20.0, 30.0, mps = 0f)))
        assertTrue(motion.moving)
    }

    @Test
    fun `after a hole with the panel gone it has to start again, and with a Pod on its clock it goes on`() {
        for (panel in listOf(TripPanel.HERE, TripPanel.SILENT)) assertEquals("$panel", listOf(TripKind.MOVE to 14L), moving().at(fix(14.0, 60.0, mps = 1.3f), panel))
        val tunnel = moving()
        assertEquals("ten seconds are no hole", listOf(TripKind.MOVE to 13L), tunnel.at(fix(13.0, 130.0), TripPanel.GONE))
        assertEquals(emptyList<Any>(), tunnel.at(fix(24.0, 240.0), TripPanel.GONE))
        assertFalse(tunnel.moving)
        tunnel.at(fix(25.0, 250.0), TripPanel.GONE)
        assertEquals("a bike does at once, from its first reading", (24L..26L).map { TripKind.MOVE to it }, tunnel.at(fix(26.0, 260.0), TripPanel.GONE))
        val walk = moving()
        for (s in 14..60) assertEquals(emptyList<Any>(), walk.at(fix(s.toDouble(), 40 + s * 1.5, mps = 1.5f), TripPanel.GONE))
        val stopping = moving()
        stopping.at(fix(4.0, 32.0, mps = 0.5f), TripPanel.GONE)
        assertEquals("a stop that was beginning is one", listOf(TripKind.STOP to 4L), stopping.at(fix(20.0, 32.0, mps = 0f), TripPanel.GONE))
    }

    @Test
    fun `the end of the recording is a stop when one was beginning`() {
        val motion = moving()
        assertEquals(emptyList<Any>(), TripMotion().end())
        motion.at(fix(4.0, 30.0, mps = 0f))
        motion.at(fix(5.0, 30.0, mps = 0f))
        assertEquals(listOf(TripKind.STOP to 4L), motion.end().map { it.kind to it.fix.atMs / 1000 })
        assertFalse(motion.moving)
        assertEquals("and only once", emptyList<Any>(), motion.end())
        assertEquals("a bike at speed made no stop", emptyList<Any>(), moving().end())
    }

    @Test
    fun `one reading elsewhere is an error, two in a row are another place`() {
        val alone = moving()
        assertEquals(emptyList<Any>(), alone.at(fix(4.0, 5_000.0)))
        assertEquals(listOf(TripKind.MOVE to 5L), alone.at(fix(5.0, 50.0)))
        val gone = moving()
        gone.at(fix(4.0, 5_000.0))
        assertEquals(listOf(TripKind.JUMP to 5L), gone.at(fix(5.0, 5_010.0)))
        assertEquals(listOf(TripKind.MOVE to 6L), gone.at(fix(6.0, 5_020.0)))
        val wild = moving()
        wild.at(fix(4.0, 5_000.0))
        assertEquals("each reading elsewhere again", emptyList<Any>(), wild.at(fix(5.0, 9_000.0)))
        assertEquals(listOf(TripKind.MOVE to 6L), wild.at(fix(6.0, 60.0)))
    }

    @Test
    fun `two errors in the same place with a good reading between them are still errors`() {
        val motion = moving()
        motion.at(fix(4.0, 5_000.0))
        motion.at(fix(5.0, 50.0))
        assertEquals(emptyList<Any>(), motion.at(fix(6.0, 5_000.0)))
        assertEquals(listOf(TripKind.MOVE to 7L), motion.at(fix(7.0, 70.0)))
    }

    @Test
    fun `old readings handed over again are not another place`() {
        val motion = TripMotion()
        val readings = (1..20).map { fix(it.toDouble(), it * 60.0, mps = 60f) }
        readings.forEach { motion.at(it) }
        for (again in readings.subList(12, 17)) assertEquals(emptyList<Any>(), motion.take(again, 20_000, TripPanel.HERE))
        assertEquals(listOf(TripKind.MOVE to 21L), motion.at(fix(21.0, 1_260.0, mps = 60f)))
    }

    @Test
    fun `the place that changed while it stood is said at the next movement`() {
        val motion = TripMotion()
        motion.at(fix(1.0, 0.0, mps = 0f))
        motion.at(fix(2.0, 5_000.0, mps = 0f))
        assertEquals(emptyList<Any>(), motion.at(fix(3.0, 5_000.0, mps = 0f)))
        motion.at(fix(4.0, 5_010.0))
        motion.at(fix(5.0, 5_020.0))
        assertEquals(listOf(TripKind.JUMP to 4L, TripKind.MOVE to 5L, TripKind.MOVE to 6L), motion.at(fix(6.0, 5_030.0)))
    }

    @Test
    fun `the errors of both readings are taken off a jump`() {
        assertFalse("70 m in a second", TripRules.isImpossible(fix(1.0, 0.0, errorM = 0f), fix(2.0, 69.9, errorM = 0f)))
        assertTrue(TripRules.isImpossible(fix(1.0, 0.0, errorM = 0f), fix(2.0, 70.2, errorM = 0f)))
        assertFalse(TripRules.isImpossible(fix(1.0, 0.0, errorM = 20f), fix(2.0, 109.0, errorM = 20f)))
        assertTrue(TripRules.isImpossible(fix(1.0, 0.0, errorM = 20f), fix(2.0, 111.0, errorM = 20f)))
        assertTrue("no time between them", TripRules.isImpossible(fix(1.0), fix(1.0)))
    }

    @Test
    fun `a speed or an altitude that says nothing is left out of the point`() {
        fun point(fix: TripFix) = TripPoint.of(TripMark(TripKind.MOVE, fix), startMs = 0)
        assertEquals(1_235, point(fix(1.0, mps = 12.345f)).speedCms)
        assertEquals(7_000, point(fix(1.0, mps = 70f)).speedCms)
        for (odd in listOf(null, Float.NaN, -1f, 70.1f, Float.POSITIVE_INFINITY)) assertNull("$odd", point(fix(1.0, mps = odd)).speedCms)
        fun high(altitude: Double?, error: Float?) = point(fix(1.0).copy(altitudeM = altitude, altitudeErrorM = error)).altitudeHalfM
        assertEquals(1_247, high(623.4, 5f))
        assertEquals("one that does not say how sure it is", -61, high(-30.4, null))
        assertEquals(20, high(10.0, 20f))
        assertNull(high(10.0, 20.1f))
        for (odd in listOf(null, Double.NaN, 10_001.0, -1_001.0)) assertNull("$odd", high(odd, 5f))
        assertNull(high(10.0, Float.NaN))
    }

    @Test
    fun `a point is the reading, in whole numbers`() {
        val fix = TripFix(65_432, -10.125, 20.25, errorM = 7.6f, speedMps = 3f, altitudeM = 100.0, altitudeErrorM = 300f)
        assertEquals(TripPoint(TripKind.STOP, 5_432, -101_250_000, 202_500_000, 300, null, 8, 254), TripPoint.of(TripMark(TripKind.STOP, fix), startMs = 60_000))
        assertEquals(254, TripPoint.of(TripMark(TripKind.STOP, fix.copy(errorM = null)), startMs = 60_000).errorM)
        assertNull(TripPoint.of(TripMark(TripKind.STOP, fix.copy(altitudeErrorM = null)), startMs = 60_000).altitudeErrorM)
        assertEquals(-10.125, TripPoint.of(TripMark(TripKind.STOP, fix), startMs = 60_000).lat, 0.0)
    }

    @Test
    fun `nothing here says a place in a text`() {
        val fix = TripFix(65_432, -10.125, 20.25, errorM = 7f)
        val mark = TripMark(TripKind.MOVE, fix)
        assertEquals("TripFix", fix.toString())
        assertEquals("TripMark(kind=MOVE, fix=TripFix)", mark.toString())
        assertEquals("TripPoint MOVE", TripPoint.of(mark, 0).toString())
    }

    @Test
    fun `the codes in the files are for ever`() {
        assertEquals(listOf(1, 2, 3), TripKind.entries.map { it.code })
        assertEquals(TripKind.entries, TripKind.entries.map { TripKind.of(it.code) })
        assertNull("a stretch of zeros is no point", TripKind.of(0))
    }
}
