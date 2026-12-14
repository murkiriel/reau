package com.reau.app.ui

import android.content.pm.ActivityInfo
import android.view.Surface
import com.reau.app.video.PodOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the pod's full screen does to the activity's orientation as REau goes behind other screens and comes back, and when it closes, with a fake activity and a fake clock: the display only turns when a
 * FIXED orientation is asked (an unspecified one leaves it where it is, which is what the owner's phone did), and a screen that comes over REau turns it only when the test says so.
 */
class PodScreenHoldTest {
    private val unspecified = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private val landscape = PodOrientation.DEG_90.activityOrientation
    private val portrait = PodOrientation.DEG_0.activityOrientation

    private class FakeLater : Later {
        var now = 0L
        private val queue = mutableListOf<Pair<Long, Runnable>>()
        override fun postDelayed(step: Runnable, delayMs: Long) {
            queue += (now + delayMs) to step
        }
        override fun remove(step: Runnable) {
            queue.removeAll { it.second === step }
        }
        override fun nowMs() = now
        val waiting get() = queue.size

        fun advance(ms: Long) {
            val end = now + ms
            while (true) {
                val next = queue.filter { it.first <= end }.minByOrNull { it.first } ?: break
                queue.remove(next)
                now = maxOf(now, next.first)
                next.second.run()
            }
            now = end
        }
    }

    private class FakeHost(var rotationNow: Int, request: Int, private val obeys: Boolean = true) : OrientationHost {
        val writes = mutableListOf<Int>()
        override var requestedOrientation: Int = request
            set(value) {
                field = value
                writes += value
                if (obeys) PodOrientation.entries.firstOrNull { it.activityOrientation == value }?.let { rotationNow = it.displayRotation }
            }
        override fun rotation(): Int = rotationNow
        override var gone = false
    }

    private class Hooks {
        var entered = 0
        var left = 0
    }

    private fun hold(host: FakeHost, later: FakeLater, lock: Int, hooks: Hooks = Hooks(), restore: PodOrientationRestore = PodOrientationRestore(later)) =
        PodScreenHold(host, restore, lock, enter = { hooks.entered++ }, leave = { hooks.left++ })

    @Test
    fun `position 90, a screen that does not turn comes over REau and goes, the screen closes - the request and the upright rotation of before are given back`() {
        val later = FakeLater()
        val host = FakeHost(Surface.ROTATION_0, unspecified)
        val screen = hold(host, later, landscape)
        screen.engage()
        assertEquals(Surface.ROTATION_90, host.rotationNow)
        // A permission dialog, another app, the Home screen with the auto-rotation off: nothing turns the display.
        screen.pause()
        assertEquals("the lock is let go at once, with no hold (REau is not the top screen)", unspecified, host.requestedOrientation)
        assertEquals(0, later.waiting)
        assertEquals("and the display stays where the lock left it, as nothing turned it", Surface.ROTATION_90, host.rotationNow)
        screen.engage()
        assertEquals(landscape, host.requestedOrientation)
        screen.end()
        assertEquals("held upright first, for the display is not where it was", portrait, host.requestedOrientation)
        later.advance(100)
        assertEquals("the display is back at the rotation of before it was opened", Surface.ROTATION_0, host.rotationNow)
        assertEquals("and the activity asks what it asked before", unspecified, host.requestedOrientation)
        assertEquals(listOf(landscape, unspecified, landscape, portrait, unspecified), host.writes)
        assertEquals(0, later.waiting)
    }

    @Test
    fun `an upright screen over REau, as Android Auto's keyboard of the phone is - the lock goes while it is in front and comes back after, the close is as ever`() {
        val later = FakeLater()
        val host = FakeHost(Surface.ROTATION_0, unspecified)
        val hooks = Hooks()
        val screen = hold(host, later, landscape, hooks)
        screen.engage()
        screen.pause()
        // The keyboard is upright and turns the display to it.
        host.rotationNow = Surface.ROTATION_0
        assertEquals(unspecified, host.requestedOrientation)
        assertEquals("nothing of the lock stands against the other screen", listOf(landscape, unspecified), host.writes)
        screen.engage()
        assertEquals(landscape, host.requestedOrientation)
        assertEquals(Surface.ROTATION_90, host.rotationNow)
        screen.end()
        later.advance(100)
        assertEquals(Surface.ROTATION_0, host.rotationNow)
        assertEquals(unspecified, host.requestedOrientation)
        assertEquals("the cutout mode is taken on and let go with each stay in front", 2 to 2, hooks.entered to hooks.left)
    }

    @Test
    fun `the screen closes while REau is behind another screen - the request is already back, nothing is written again and nothing waits`() {
        val later = FakeLater()
        val host = FakeHost(Surface.ROTATION_0, ActivityInfo.SCREEN_ORIENTATION_SENSOR)
        val hooks = Hooks()
        val screen = hold(host, later, landscape, hooks)
        screen.engage()
        screen.pause()
        assertEquals("the activity's own request, whatever it was", ActivityInfo.SCREEN_ORIENTATION_SENSOR, host.requestedOrientation)
        screen.end()
        later.advance(5_000)
        assertEquals(listOf(landscape, ActivityInfo.SCREEN_ORIENTATION_SENSOR), host.writes)
        assertEquals(0, later.waiting)
        assertEquals(1, hooks.left)
        assertFalse(screen.held)
    }

    @Test
    fun `what the activity had is read once, so a request of the screen's own seen when REau is back is never taken for the activity's`() {
        val later = FakeLater()
        val host = FakeHost(Surface.ROTATION_0, unspecified)
        val screen = hold(host, later, landscape)
        screen.engage()
        screen.pause()
        // Behind the other screen the display is still on its side and the request is the activity's own again; reading it now would say "unspecified, rotation 90".
        screen.engage()
        screen.pause()
        screen.engage()
        screen.end()
        later.advance(100)
        assertEquals(Surface.ROTATION_0, host.rotationNow)
        assertEquals(unspecified, host.requestedOrientation)
    }

    @Test
    fun `a display that does not obey is let go of after the cap, and a destroyed activity is not written to`() {
        val stubborn = FakeLater()
        val hostA = FakeHost(Surface.ROTATION_0, unspecified, obeys = false)
        val a = hold(hostA, stubborn, landscape)
        a.engage()
        // Turned on its side by something else and kept there: the display never comes back by itself.
        hostA.rotationNow = Surface.ROTATION_90
        a.end()
        assertEquals(portrait, hostA.requestedOrientation)
        stubborn.advance(PodOrientation.HOLD_MAX_MS - 200)
        assertEquals("still held before the cap", portrait, hostA.requestedOrientation)
        stubborn.advance(400)
        assertEquals("and let go after it", unspecified, hostA.requestedOrientation)
        assertEquals(0, stubborn.waiting)

        val later = FakeLater()
        val hostB = FakeHost(Surface.ROTATION_0, unspecified, obeys = false)
        val b = hold(hostB, later, landscape)
        b.engage()
        hostB.rotationNow = Surface.ROTATION_90
        b.end()
        hostB.gone = true
        later.advance(5_000)
        assertEquals("a destroyed activity is not written to by the wait", listOf(landscape, portrait), hostB.writes)
        assertEquals(0, later.waiting)
    }

    @Test
    fun `a screen opened again before the hold of the last one ends keeps the values of the first, and the hold's own lock is never kept`() {
        val later = FakeLater()
        val restore = PodOrientationRestore(later)
        val sensor = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        val host = FakeHost(Surface.ROTATION_0, sensor, obeys = false)
        val first = hold(host, later, landscape, restore = restore)
        first.engage()
        host.rotationNow = Surface.ROTATION_90
        first.end()
        assertEquals(portrait, host.requestedOrientation)
        val second = hold(host, later, landscape, restore = restore)
        second.engage()
        assertEquals("the pending hold is stopped", 0, later.waiting)
        second.end()
        later.advance(2_000)
        assertEquals("what is given back is what the first one found, not the hold's portrait lock", sensor, host.requestedOrientation)
    }

    @Test
    fun `engaging twice or pausing with no lock on does nothing, and the screen's own request is the one asked`() {
        val later = FakeLater()
        val host = FakeHost(Surface.ROTATION_0, unspecified)
        val hooks = Hooks()
        val screen = hold(host, later, landscape, hooks)
        screen.pause()
        screen.end()
        assertEquals(emptyList<Int>(), host.writes)
        screen.engage()
        screen.engage()
        assertEquals(listOf(landscape), host.writes)
        assertEquals(1, hooks.entered)
        assertTrue(screen.held)
    }
}
