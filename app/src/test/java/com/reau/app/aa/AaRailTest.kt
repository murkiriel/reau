package com.reau.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Where the side bar's shortcuts are in Android Auto's video (800×480): the two apps' shortcuts yes, the microphone and the grid's button no. In
 * Android Auto 18 the bar is at the left (x 0 to ~90): shortcuts at (45, 198) and (45, 275), microphone (45, 352), grid's button (45, 430).
 * (Android Auto 17 had it at the right, from x 700; the first version of these tests was measured there.)
 * With the floating bar of 18.3 at the right (x 710 to 790) they are at (750, 191) and (750, 273), the grid's button at (750, 350) and the assistant's at (750, 426).
 */
class AaRailTest {
    @Test
    fun `the two shortcuts of the bar, the navigation app's above the media app's`() {
        assertEquals(AaRail.Slot.NAVIGATION, AaRail.slot(45, 198))
        assertEquals(AaRail.Slot.MEDIA, AaRail.slot(45, 275))
    }

    @Test
    fun `the microphone and the grid's button are not shortcuts`() {
        assertNull("microphone", AaRail.slot(45, 352))
        assertNull("grid's button", AaRail.slot(45, 430))
    }

    @Test
    fun `the picture is not the bar, and neither is the right edge where Android Auto 17 had it`() {
        assertNull(AaRail.slot(400, 198))
        assertNull(AaRail.slot(AaRail.X_TO, 198))
        assertNull("the old bar", AaRail.slot(755, 198))
        assertNull("the old bar", AaRail.slot(755, 275))
    }

    @Test
    fun `with the bar at the right, its shortcuts are read there and the left edge is picture`() {
        assertEquals(AaRail.Slot.NAVIGATION, AaRail.slot(750, 191, atRight = true))
        assertEquals(AaRail.Slot.MEDIA, AaRail.slot(750, 273, atRight = true))
        assertNull("grid's button", AaRail.slot(750, 350, atRight = true))
        assertNull("assistant", AaRail.slot(750, 426, atRight = true))
        assertNull(AaRail.slot(45, 198, atRight = true))
        assertNull(AaRail.slot(45, 275, atRight = true))
        assertNull(AaRail.slot(400, 198, atRight = true))
    }

    @Test
    fun `the edges of the zones at the right are the video's last 90 columns`() {
        assertEquals(AaRail.Slot.NAVIGATION, AaRail.slot(710, AaRail.Y_FROM, atRight = true))
        assertEquals(AaRail.Slot.MEDIA, AaRail.slot(799, AaRail.Y_TO - 1, atRight = true))
        assertNull(AaRail.slot(709, AaRail.Y_FROM, atRight = true))
        assertNull(AaRail.slot(800, AaRail.Y_FROM, atRight = true))
    }

    @Test
    fun `the edges of the shortcuts' zones`() {
        assertEquals(AaRail.Slot.NAVIGATION, AaRail.slot(0, AaRail.Y_FROM))
        assertEquals(AaRail.Slot.NAVIGATION, AaRail.slot(AaRail.X_TO - 1, AaRail.Y_FROM))
        assertNull(AaRail.slot(AaRail.X_TO, AaRail.Y_FROM))
        assertNull(AaRail.slot(-1, AaRail.Y_FROM))
        assertNull(AaRail.slot(0, AaRail.Y_FROM - 1))
        assertEquals(AaRail.Slot.NAVIGATION, AaRail.slot(0, AaRail.Y_SPLIT - 1))
        assertEquals(AaRail.Slot.MEDIA, AaRail.slot(0, AaRail.Y_SPLIT))
        assertEquals(AaRail.Slot.MEDIA, AaRail.slot(AaRail.X_TO - 1, AaRail.Y_TO - 1))
        assertNull(AaRail.slot(0, AaRail.Y_TO))
    }
}
