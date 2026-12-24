package com.reau.app.settings

import com.reau.app.video.RectPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The factory window of the navigation fit (16/12/2026: 75% from x = 96, y = 62; it was 74% from x = 90). Android Auto 18.3 draws its floating bar of apps 10 to 90 px from the left of the 800 px
 * picture (or 710 to 790 px, at the right, in left-hand traffic). The 74% window (714 px wide) from x = 90 ended at 804, 4 px past the picture, and the dash showed a dark strip at its right edge.
 * The 75% window is 704 px wide: from x = 96 it ends at 800, with 6 px between it and the bar at the left; from x = 0 (the left-hand traffic's place, [LeftHandNavFit]) it ends at 704, 6 px before
 * the bar at the right. Both stay inside [0, 800], and the bottom of the factory window is at y = 467.
 */
class NavFitWindowTest {
    private val picture = 0..800
    private val gap = 6
    private val barAtTheLeft = 10..90
    private val barAtTheRight = 710..790

    private fun window(fit: FitParams) = REauSettings(navFit = fit).sanitized().navMapping.source

    @Test
    fun `the factory fit is 75 percent from x 96 and y 62`() {
        assertEquals(FitParams(Fit.CROP, 75, 96, 62, 0, 0), REauSettings.DEFAULT_NAV_FIT)
        assertEquals(REauSettings.DEFAULT_NAV_FIT, REauSettings().navFit)
        assertEquals(REauSettings.DEFAULT_NAV_FIT, REauSettings().sanitized().navFit)
    }

    @Test
    fun `the factory window is 704 by 405 from 96 to 800 and from 62 to 467, inside the picture, with no part past its edge`() {
        val s = REauSettings()
        val w = s.navMapping.source
        assertEquals(RectPx(96, 62, 704, 405), w)
        assertTrue("from ${w.x} to ${w.right}", w.x in picture && w.right in picture)
        assertEquals("the bottom of the window", 467, w.y + w.h)
        assertFalse("nothing of the window is past the picture", s.navMapping.pastEdge)
        assertTrue("${w.x - barAtTheLeft.last} px from the bar at the left", w.x - barAtTheLeft.last >= gap)
    }

    @Test
    fun `the window at the left-hand traffic's place goes from 0 to 704, 6 px before the bar at the right`() {
        val w = window(REauSettings.DEFAULT_NAV_FIT.copy(cropX = LeftHandNavFit.LEFT_HAND_CROP_X))
        assertEquals(RectPx(0, 62, 704, 405), w)
        assertTrue("from ${w.x} to ${w.right}", w.x in picture && w.right in picture)
        assertTrue("${barAtTheRight.first - w.right} px from the bar", barAtTheRight.first - w.right >= gap)
        assertEquals(467, w.y + w.h)
    }

    @Test
    fun `the 74 percent window from x 90 of before went 4 px past the picture, which was the dark strip`() {
        val old = REauSettings(navFit = FitParams(Fit.CROP, 74, 90, 62, 0, 0)).sanitized()
        assertEquals(804, old.navMapping.source.right)
        assertTrue(old.navMapping.pastEdge)
    }
}
