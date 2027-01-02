package com.reau.app.dash.nav

import com.reau.app.aa.NavGuidance
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType
import com.reau.app.pod.PodManeuverMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A U-turn whose side Android Auto did not say: each screen turns it to the side of the traffic. */
class UTurnNoSideTest {
    private val type = NavGuidance.U_TURN_NO_SIDE

    @Test
    fun `the dash turns it by the left where one rides on the right, and the other way round`() {
        assertTrue(AaManeuvers.knowsType(type))
        assertEquals(DashManeuverGlyphs.UTURN_LEFT, AaManeuvers.glyphFor(type, 0, drivingSide = DrivingSide.RIGHT_HAND))
        assertEquals(DashManeuverGlyphs.UTURN_RIGHT, AaManeuvers.glyphFor(type, 0, drivingSide = DrivingSide.LEFT_HAND))
    }

    @Test
    fun `the pod does the same, as the big icon and as the small arrow`() {
        assertTrue(PodManeuverMap.knows(type))
        for ((side, icon) in listOf(DrivingSide.RIGHT_HAND to PodManeuverMap.UTURN_LEFT, DrivingSide.LEFT_HAND to PodManeuverMap.UTURN_RIGHT)) {
            assertEquals(icon, PodManeuverMap.iconFor(type, drivingSide = side))
            assertEquals(icon, PodManeuverMap.nextIconFor(type, drivingSide = side))
        }
    }

    @Test
    fun `its number is none of Android Auto's`() = assertNull(NavigationType.forNumber(type))
}
