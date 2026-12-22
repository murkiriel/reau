package com.reau.app.ui

import android.content.pm.ActivityInfo
import android.view.Surface
import com.reau.app.pod.PodRoute
import com.reau.app.service.PodLink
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
    fun `the shape chosen, or one that cannot be read, is obeyed and nothing is asked`() {
        val guard = PodRotationGuard()
        for (o in PodOrientation.entries) assertEquals(obeyed, guard.look(o, o.landscape, false))
        assertEquals(obeyed, guard.look(PodOrientation.DEG_90, null, false))
        assertEquals(0, guard.asks)
    }

    @Test
    fun `the display's own size says how it is shown, whatever its natural position, and an inverted sense is the same shape`() {
        assertEquals(false, PodRotationGuard.landscapeOf(1080, 2400))
        assertEquals(true, PodRotationGuard.landscapeOf(2400, 1080))
        assertEquals(null, PodRotationGuard.landscapeOf(0, 0))
        assertEquals(null, PodRotationGuard.landscapeOf(1000, 1000))
        // A tablet whose natural position is on its side shows 2560x1600 at rotation 0: on its side, as 90 and 270 ask.
        val tablet = PodRotationGuard.landscapeOf(2560, 1600)
        for (o in listOf(PodOrientation.DEG_90, PodOrientation.DEG_270)) assertTrue("$o", PodRotationGuard.agrees(o, tablet, false))
        for (o in listOf(PodOrientation.DEG_0, PodOrientation.DEG_180)) assertFalse("$o", PodRotationGuard.agrees(o, tablet, false))
        // A phone left upright when on its side was asked, and the other way round, is not obeyed.
        assertFalse(PodRotationGuard.agrees(PodOrientation.DEG_90, false, false))
        assertFalse(PodRotationGuard.agrees(PodOrientation.DEG_0, true, false))
    }

    @Test
    fun `another shape is asked twice and then only told, however long it lasts and whatever it does between`() {
        val guard = PodRotationGuard()
        fun off() = guard.look(PodOrientation.DEG_90, false, false)
        assertEquals(listOf(again, again, gaveUp, gaveUp), List(4) { off() })
        assertEquals(obeyed, guard.look(PodOrientation.DEG_90, true, false))
        assertEquals("a flapping display gets no new round of requests", gaveUp, off())
        assertEquals(2, guard.asks)
    }

    @Test
    fun `a shared screen is not obeyed even with the shape as chosen`() {
        assertEquals(again, PodRotationGuard().look(PodOrientation.DEG_0, false, true))
        assertEquals(again, PodRotationGuard().look(PodOrientation.DEG_0, null, true))
    }

    @Test
    fun `nothing is judged while the display turns after a lock, and one look is not enough`() {
        var now = 10_000L
        val watcher = PodRotationWatcher({ now })
        fun look(landscape: Boolean) = watcher.look(PodOrientation.DEG_90, landscape, false)
        fun pass() {
            now += PodRotationWatcher.LOOK_MS
        }
        watcher.locked()
        now += PodRotationWatcher.SETTLE_MS - 1
        assertEquals("still turning", null, look(false))
        now += 1
        assertEquals("the first look says nothing", null, look(false))
        pass()
        assertEquals(again, look(false))
        assertEquals(1, watcher.asks)
        pass()
        assertEquals("the lock was just asked again", null, look(false))
        now += PodRotationWatcher.SETTLE_MS
        assertEquals(null, look(false))
        pass()
        assertEquals(obeyed, look(true))
        pass()
        assertEquals("the agreement between them starts the count again", null, look(false))
        pass()
        assertEquals(again, look(false))
    }

    @Test
    fun `coming back from another screen or the keyboard spends no request`() {
        var now = 0L
        val watcher = PodRotationWatcher({ now })
        repeat(20) {
            // REau back in front: the lock is put, the display is still the keyboard's upright one for a moment, and then it has turned.
            watcher.locked()
            now += PodRotationWatcher.LOOK_MS
            assertEquals(null, watcher.look(PodOrientation.DEG_90, false, false))
            now += PodRotationWatcher.SETTLE_MS
            assertEquals(obeyed, watcher.look(PodOrientation.DEG_90, true, false))
        }
        assertEquals(0, watcher.asks)
    }

    @Test
    fun `one notice at a time, each until closed, the wait only with the Pod ready, and the tip waits for them`() {
        fun up(
            disobeyed: Boolean = false, rotationClosed: Boolean = false, fallback: Boolean = false, fallbackClosed: Boolean = false,
            route: PodRoute = PodRoute.NONE, pod: PodLink = PodLink.READY,
        ) = podNotice(disobeyed, rotationClosed, fallback, fallbackClosed, route, pod)
        assertEquals(null, up())
        val all = PodRoute.WAITING_DISTANCE
        assertEquals(PodNotice.ROTATION, up(disobeyed = true, fallback = true, route = all))
        assertEquals(PodNotice.FALLBACK, up(disobeyed = true, rotationClosed = true, fallback = true, route = all))
        assertEquals(PodNotice.WAITING, up(disobeyed = true, rotationClosed = true, fallback = true, fallbackClosed = true, route = all))
        for (link in PodLink.entries.filter { it != PodLink.READY }) assertEquals("$link", null, up(route = all, pod = link))
        assertEquals(null, up(route = PodRoute.ARROWS))
        assertTrue(podHintUp(show = true, waits = false))
        assertFalse(podHintUp(show = true, waits = true))
        assertFalse(podHintUp(show = false, waits = false))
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
