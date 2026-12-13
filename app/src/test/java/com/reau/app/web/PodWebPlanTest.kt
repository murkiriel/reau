package com.reau.app.web

import com.reau.app.video.PodOrientation
import com.reau.app.video.PodVideoPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The plan the pod's server serves holds still while the plan B is decided, and changes only when the server takes it ([PodWebPlan.adopt]). */
class PodWebPlanTest {
    private val upright = PodVideoPlan.plan(PodVideoPlan.REFERENCE_SCREEN, orientation = PodOrientation.DEG_0)

    @Test
    fun `the picture of the server is the announced rectangle fitted, and follows nothing until it adopts a plan`() {
        val served = PodWebPlan(upright)
        val before = served.picture
        assertEquals(upright.touchContent.let { WebPicture.forPod(it.w, it.h) }, before)
        // The plan B is decided: the plan of the screens is the landscape fallback, the server's has not changed yet.
        val planB = PodVideoPlan.landscapeFallback(upright, 160)
        assertNotEquals(upright.touchContent.w to upright.touchContent.h, planB.touchContent.w to planB.touchContent.h)
        assertEquals("the page's size, the strokes' pixels and the encoder's shape are still the old one", before, served.picture)
        assertSame(upright, served.plan)
        served.adopt(planB)
        assertEquals(planB.touchContent.let { WebPicture.forPod(it.w, it.h) }, served.picture)
        assertTrue(served.picture.width > served.picture.height)
        assertSame(planB, served.plan)
    }

    @Test
    fun `the real size of the frame changes what is cut and never the shape`() {
        val served = PodWebPlan(upright)
        val shape = served.picture
        val cutBefore = served.plan.content
        served.seen(1080, 1920)
        assertEquals("the shape", shape, served.picture)
        assertNotEquals("the cut follows the frame", cutBefore, served.plan.content)
        assertEquals("the announced rectangle is the one a finger is measured by", upright.touchContent, served.plan.touchContent)
    }

    @Test
    fun `the four positions have their shapes`() {
        for (o in PodOrientation.entries) {
            val plan = PodVideoPlan.plan(PodVideoPlan.REFERENCE_SCREEN, orientation = o)
            assertEquals(o.landscape, PodWebPlan(plan).picture.let { it.width > it.height })
        }
    }
}
