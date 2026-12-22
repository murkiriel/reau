package com.reau.app.pod

import com.reau.app.dash.nav.DrivingSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android Auto's maneuver types 0 to 42 as the pod's icon codes: one line per type, then the roundabouts, the small arrow and the types with no icon. */
class PodManeuverMapTest {
    /** Type to icon, for every type that has one, written out by hand from the table of icons (not from the code under test). */
    private val table: Map<Int, Int> = mapOf(
        1 to 0x3C,
        2 to 0x09,
        3 to 0x28, 4 to 0x27,
        5 to 0x18, 6 to 0x19,
        7 to 0x14, 8 to 0x15,
        9 to 0x16, 10 to 0x17,
        11 to 0x3D, 12 to 0x1A,
        13 to 0x20, 14 to 0x1F,
        15 to 0x1E, 16 to 0x1D,
        17 to 0x22, 18 to 0x21,
        19 to 0x3D, 20 to 0x1A,
        21 to 0x2E, 22 to 0x2D,
        23 to 0x08, 24 to 0x07,
        25 to 0x06, 26 to 0x05,
        27 to 0x04, 28 to 0x03,
        29 to 0x1B,
        36 to 0x09,
        37 to 0x3E, 38 to 0x3F,
        47 to 0x3E, 48 to 0x3E, 49 to 0x3F, 50 to 0x3F,
        39 to 0x00, 40 to 0x00, 41 to 0x01, 42 to 0x02,
    )

    @Test
    fun `each type of the table has its icon`() {
        for ((type, icon) in table) assertEquals("type $type", icon, PodManeuverMap.iconFor(type))
    }

    @Test
    fun `the side of a turn is the side of the icon`() {
        // left then right, in each of the pairs: slight, normal, sharp.
        assertEquals(listOf(0x18, 0x19, 0x14, 0x15, 0x16, 0x17), (5..10).map { PodManeuverMap.iconFor(it) })
    }

    @Test
    fun `the driving side does not change anything that is not a roundabout with no direction`() {
        for (type in table.keys) {
            assertEquals("type $type", PodManeuverMap.iconFor(type, 0, DrivingSide.RIGHT_HAND), PodManeuverMap.iconFor(type, 0, DrivingSide.LEFT_HAND))
        }
    }

    @Test
    fun `the exit number does not change anything that is not a roundabout`() {
        for (type in table.keys) for (exit in listOf(0, 1, 5, 9, 15)) {
            assertEquals("type $type exit $exit", table[type], PodManeuverMap.iconFor(type, exit))
        }
    }

    @Test
    fun `the types with no icon are null, the known unknown and everything out of range`() {
        for (type in listOf(0, 51, 100, 255, 1000, -1, -100, Int.MIN_VALUE, Int.MAX_VALUE)) {
            assertNull("type $type", PodManeuverMap.iconFor(type))
            assertNull("type $type as the small arrow", PodManeuverMap.nextIconFor(type))
            assertFalse("type $type", PodManeuverMap.knows(type))
        }
    }

    @Test
    fun `every type from 0 to 51 is either in the table, a roundabout or without an icon`() {
        for (type in 0..51) {
            val icon = PodManeuverMap.iconFor(type)
            val roundabout = type in 30..35 || type in 43..46
            if (type in table) assertEquals(table[type], icon) else if (roundabout) assertTrue(icon != null) else assertNull("type $type", icon)
            assertEquals("knows $type", icon != null, PodManeuverMap.knows(type))
        }
    }

    @Test
    fun `an icon is a byte`() {
        for (type in 0..51) for (exit in -2..12) {
            PodManeuverMap.iconFor(type, exit)?.let { assertTrue("type $type exit $exit", it in 0..0xFE) }
        }
    }

    // ---- Roundabouts ----

    @Test
    fun `a roundabout that Android Auto says goes counter-clockwise is 31 plus the exit, clockwise 0A plus the exit`() {
        for (exit in 1..9) {
            assertEquals(0x31 + exit, PodManeuverMap.iconFor(34, exit))
            assertEquals(0x31 + exit, PodManeuverMap.iconFor(35, exit))
            assertEquals(0x0A + exit, PodManeuverMap.iconFor(32, exit))
            assertEquals(0x0A + exit, PodManeuverMap.iconFor(33, exit))
        }
    }

    @Test
    fun `the roundabouts entered or left with no exit are the plain circle in the direction said, whatever the side of the road`() {
        for (side in DrivingSide.entries) {
            for (type in 43..44) assertEquals("type $type", PodManeuverMap.ROUNDABOUT_CW, PodManeuverMap.iconFor(type, 0, side))
            for (type in 45..46) assertEquals("type $type", PodManeuverMap.ROUNDABOUT_CCW, PodManeuverMap.iconFor(type, 0, side))
        }
    }

    @Test
    fun `a roundabout with no direction goes the way the traffic does`() {
        for (type in listOf(30, 31)) for (exit in 1..9) {
            assertEquals(0x31 + exit, PodManeuverMap.iconFor(type, exit, DrivingSide.RIGHT_HAND))
            assertEquals(0x0A + exit, PodManeuverMap.iconFor(type, exit, DrivingSide.LEFT_HAND))
        }
    }

    @Test
    fun `the direction Android Auto says wins over the side of the road`() {
        assertEquals(0x31 + 2, PodManeuverMap.iconFor(34, 2, DrivingSide.LEFT_HAND))
        assertEquals(0x0A + 2, PodManeuverMap.iconFor(32, 2, DrivingSide.RIGHT_HAND))
    }

    @Test
    fun `the exit of a roundabout is limited to 0 to 9`() {
        assertEquals(0x31, PodManeuverMap.iconFor(34, 0))
        assertEquals(0x0A, PodManeuverMap.iconFor(32, 0))
        assertEquals(0x31, PodManeuverMap.iconFor(34, -4))
        assertEquals(0x31 + 9, PodManeuverMap.iconFor(34, 10))
        assertEquals(0x31 + 9, PodManeuverMap.iconFor(34, 40))
        assertEquals(0x0A + 9, PodManeuverMap.iconFor(32, 10))
        assertEquals(0x3A, PodManeuverMap.roundabout(99, clockwise = false))
        assertEquals(0x13, PodManeuverMap.roundabout(99, clockwise = true))
    }

    @Test
    fun `all four directed roundabout types and the two undirected are known`() {
        for (type in 30..35) assertTrue("type $type", PodManeuverMap.knows(type))
    }

    // ---- The small arrow ----

    @Test
    fun `the small arrow is the same icon except keep left and keep right, which are the slight turns`() {
        for (type in table.keys - setOf(1, 3, 4)) assertEquals("type $type", table[type], PodManeuverMap.nextIconFor(type))
        assertEquals(0x18, PodManeuverMap.nextIconFor(3))
        assertEquals(0x19, PodManeuverMap.nextIconFor(4))
    }

    @Test
    fun `the generic keep arrows 2B and 2C are only the experiment`() {
        assertEquals(0x2B, PodManeuverMap.nextIconFor(3, genericKeep = true))
        assertEquals(0x2C, PodManeuverMap.nextIconFor(4, genericKeep = true))
        assertEquals(0x14, PodManeuverMap.nextIconFor(7, genericKeep = true))
        // As the big icon keep stays the mirrored branches, and the generic ones are never a big icon.
        assertEquals(0x28, PodManeuverMap.iconFor(3))
        assertEquals(0x27, PodManeuverMap.iconFor(4))
        for (type in 0..51) assertFalse("type $type", PodManeuverMap.iconFor(type) in setOf(0x2B, 0x2C))
    }

    @Test
    fun `the small arrow is never the departure, which the pod draws as something else when small`() {
        assertNull(PodManeuverMap.nextIconFor(1))
        assertEquals(0x3C, PodManeuverMap.iconFor(1))
    }

    @Test
    fun `the small arrow of a roundabout has the exit and the direction`() {
        assertEquals(0x31 + 3, PodManeuverMap.nextIconFor(34, 3))
        assertEquals(0x0A + 3, PodManeuverMap.nextIconFor(30, 3, DrivingSide.LEFT_HAND))
        assertEquals(0x31 + 3, PodManeuverMap.nextIconFor(30, 3, DrivingSide.RIGHT_HAND))
    }

    @Test
    fun `the codes of the status icons`() {
        assertEquals(0x1C, PodManeuverMap.RECALCULATING)
        assertEquals(0x42, PodManeuverMap.NO_DATA)
        assertEquals(0x44, PodManeuverMap.LOW_BATTERY)
        assertEquals(0xFF, PodManeuverMap.UNKNOWN)
    }

    @Test
    fun `no maneuver icon is a status icon`() {
        val status = setOf(0x1C, 0x42, 0x44, 0xFF)
        for (type in 0..51) for (exit in 0..9) assertFalse("type $type", PodManeuverMap.iconFor(type, exit) in status)
    }
}
