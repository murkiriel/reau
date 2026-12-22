package com.reau.app.ui

import android.content.pm.ActivityInfo
import android.view.Surface
import com.reau.app.settings.REauSettings
import com.reau.app.video.PodOrientation
import com.reau.app.video.PodVideoPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The position the system does not follow (the owner's decision of 22/12/2026): asked again a few times and no more, told to the rider meanwhile; and no change of it with the projection on. */
class PodRotationGuardTest {
    private val obeyed = PodRotationGuard.Verdict.OBEYED
    private val again = PodRotationGuard.Verdict.ASK_AGAIN
    private val gaveUp = PodRotationGuard.Verdict.GIVE_UP

    @Test
    fun `the chosen rotation, or one that cannot be read, is obeyed and nothing is asked`() {
        val guard = PodRotationGuard()
        for (o in PodOrientation.entries) assertEquals(obeyed, guard.look(o, o.displayRotation, false))
        assertEquals(obeyed, guard.look(PodOrientation.DEG_90, null, false))
        assertEquals(0, guard.asks)
    }

    @Test
    fun `another rotation is asked twice and then only told, however long it lasts and whatever it does between`() {
        val guard = PodRotationGuard()
        fun off() = guard.look(PodOrientation.DEG_90, Surface.ROTATION_0, false)
        assertEquals(listOf(again, again, gaveUp, gaveUp), List(4) { off() })
        assertEquals(obeyed, guard.look(PodOrientation.DEG_90, Surface.ROTATION_90, false))
        assertEquals("a flapping display gets no new round of requests", gaveUp, off())
        assertEquals(2, guard.asks)
    }

    @Test
    fun `a shared screen is not obeyed even with the rotation as chosen`() {
        assertEquals(again, PodRotationGuard().look(PodOrientation.DEG_0, Surface.ROTATION_0, true))
        assertEquals(again, PodRotationGuard().look(PodOrientation.DEG_0, null, true))
    }

    @Test
    fun `asking again lets the lock go and puts it back, only while it is on the activity`() {
        val writes = mutableListOf<Int>()
        val host = object : OrientationHost {
            override var requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                set(value) {
                    field = value
                    writes += value
                }
            override fun rotation() = Surface.ROTATION_0
            override val gone = false
            override var cutoutMode: Int? = null
        }
        val later = object : Later {
            override fun postDelayed(step: Runnable, delayMs: Long) = Unit
            override fun remove(step: Runnable) = Unit
            override fun nowMs() = 0L
        }
        val lock = PodOrientation.DEG_90.activityOrientation
        val hold = PodScreenHold(host, PodOrientationRestore(later), lock)
        hold.reask()
        assertTrue("nothing before the lock", writes.isEmpty())
        hold.engage()
        writes.clear()
        hold.reask()
        assertEquals(listOf(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, lock), writes)
        hold.pause()
        writes.clear()
        hold.reask()
        assertTrue("another screen in front is not fought", writes.isEmpty())
    }

    @Test
    fun `with the projection on the position stays, whatever else changes, and stopped it changes`() {
        val before = REauSettings(podOrientation = PodOrientation.DEG_0)
        val after = before.copy(podOrientation = PodOrientation.DEG_90, podDensity = 150)
        val on = keepPodOrientation(before, after, projectionOn = true)
        assertEquals(PodOrientation.DEG_0, on.podOrientation)
        assertEquals(150, on.podDensity)
        assertEquals(after, keepPodOrientation(before, after, projectionOn = false))
    }

    @Test
    fun `only the plan B's picture is called the reserve one`() {
        for (o in PodOrientation.entries) for (resolution in PodVideoPlan.RESOLUTIONS) {
            val plan = PodVideoPlan.plan(PodVideoPlan.REFERENCE_SCREEN, resolution, orientation = o)
            assertFalse(plan.fallback)
            assertTrue(PodVideoPlan.landscapeFallback(plan, 160).fallback)
        }
    }
}
