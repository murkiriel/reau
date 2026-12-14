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
 * FIXED orientation is asked (an unspecified one leaves it where it is, which is what a phone did), and a screen that comes over REau turns it only when the test says so.
 */
class PodScreenHoldTest {
    private companion object {
        const val DEFAULT_CUTOUT = 0
    }

    private val unspecified = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private val whileOpen = ACTIVITY_CUTOUT_WHILE_OPEN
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
        val cutoutWrites = mutableListOf<Int?>()
        override var cutoutMode: Int? = DEFAULT_CUTOUT
            set(value) {
                field = value
                cutoutWrites += value
            }
    }

    private fun hold(host: FakeHost, later: FakeLater, lock: Int, restore: PodOrientationRestore = PodOrientationRestore(later)) =
        PodScreenHold(host, restore, lock)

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
        val screen = hold(host, later, landscape)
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
        assertEquals("the cutout mode is taken on and the one of before comes back, at each stay in front", listOf(whileOpen, DEFAULT_CUTOUT, whileOpen, DEFAULT_CUTOUT), host.cutoutWrites)
    }

    @Test
    fun `the screen closes while REau is behind another screen - the request is already back, nothing is written again and nothing waits`() {
        val later = FakeLater()
        val host = FakeHost(Surface.ROTATION_0, ActivityInfo.SCREEN_ORIENTATION_SENSOR)
        val screen = hold(host, later, landscape)
        screen.engage()
        screen.pause()
        assertEquals("the activity's own request, whatever it was", ActivityInfo.SCREEN_ORIENTATION_SENSOR, host.requestedOrientation)
        screen.end()
        later.advance(5_000)
        assertEquals(listOf(landscape, ActivityInfo.SCREEN_ORIENTATION_SENSOR), host.writes)
        assertEquals(0, later.waiting)
        assertEquals("the cutout mode of before was given back once, at the pause", listOf(whileOpen, DEFAULT_CUTOUT), host.cutoutWrites)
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
        val screen = hold(host, later, landscape)
        screen.pause()
        screen.end()
        assertEquals(emptyList<Int>(), host.writes)
        screen.engage()
        screen.engage()
        assertEquals(listOf(landscape), host.writes)
        assertEquals(listOf(whileOpen), host.cutoutWrites)
        assertTrue(screen.held)
    }

    @Test
    fun `an activity that is finishing or gone is not written to by the close, and nothing is left waiting`() {
        val later = FakeLater()
        val host = FakeHost(Surface.ROTATION_0, unspecified)
        val screen = hold(host, later, landscape)
        screen.engage()
        host.gone = true
        screen.end()
        assertEquals("only the lock was ever written", listOf(landscape), host.writes)
        assertEquals(0, later.waiting)
        // And the same for the activity that is paused and goes (a close with REau behind another screen).
        val paused = FakeHost(Surface.ROTATION_0, unspecified)
        val other = hold(paused, later, landscape)
        other.engage()
        other.pause()
        paused.gone = true
        other.end()
        assertEquals(listOf(landscape, unspecified), paused.writes)
    }

    @Test
    fun `the position changes with the screen open and with REau behind another screen, and the close gives back what the activity had`() {
        val later = FakeLater()
        val host = FakeHost(Surface.ROTATION_0, unspecified)
        val screen = hold(host, later, landscape)
        screen.engage()
        // The rider changes the position while the screen is open: the new lock is asked at once.
        val reverseLandscape = PodOrientation.DEG_270.activityOrientation
        screen.relock(reverseLandscape)
        assertEquals(reverseLandscape, host.requestedOrientation)
        assertEquals(Surface.ROTATION_270, host.rotationNow)
        // Another screen that does not turn the display comes over REau, and the position changes behind it: nothing is written, the new lock is kept.
        screen.pause()
        val written = host.writes.size
        screen.relock(portrait)
        assertEquals("nothing is asked of the activity behind another screen", written, host.writes.size)
        assertEquals(unspecified, host.requestedOrientation)
        assertEquals("the display stays where the old lock left it", Surface.ROTATION_270, host.rotationNow)
        screen.engage()
        assertEquals("back in front the lock that is current is asked", portrait, host.requestedOrientation)
        screen.relock(landscape)
        assertEquals(Surface.ROTATION_90, host.rotationNow)
        screen.end()
        later.advance(100)
        assertEquals("the home screen is upright again, as before the screen opened", Surface.ROTATION_0, host.rotationNow)
        assertEquals(unspecified, host.requestedOrientation)
    }

    @Test
    fun `the position changes behind another screen and the screen closes there - the activity has what it had`() {
        val later = FakeLater()
        val host = FakeHost(Surface.ROTATION_0, unspecified)
        val screen = hold(host, later, landscape)
        screen.engage()
        screen.pause()
        screen.relock(PodOrientation.DEG_180.activityOrientation)
        screen.end()
        later.advance(5_000)
        assertEquals(unspecified, host.requestedOrientation)
        assertEquals(0, later.waiting)
    }

    @Test
    fun `asking the lock that is already the current one writes nothing`() {
        val host = FakeHost(Surface.ROTATION_0, unspecified)
        val screen = hold(host, FakeLater(), landscape)
        screen.engage()
        screen.relock(landscape)
        assertEquals(listOf(landscape), host.writes)
    }

    @Test
    fun `the cutout mode the window had is read once and given back from every way out, whatever it was`() {
        val later = FakeLater()
        val host = FakeHost(Surface.ROTATION_0, unspecified)
        host.cutoutMode = 3 // ALWAYS: not the default
        host.cutoutWrites.clear()
        val screen = hold(host, later, landscape)
        screen.engage()
        assertEquals("the window draws into the cutout while the screen is open", whileOpen, host.cutoutMode)
        screen.pause()
        assertEquals("the mode it had is back while REau is behind another screen", 3, host.cutoutMode)
        screen.engage()
        assertEquals(whileOpen, host.cutoutMode)
        screen.end()
        assertEquals("and back at the close", 3, host.cutoutMode)
        assertEquals(listOf<Int?>(whileOpen, 3, whileOpen, 3), host.cutoutWrites)
    }

    @Test
    fun `a close behind another screen gives the cutout mode back once only`() {
        val host = FakeHost(Surface.ROTATION_0, unspecified)
        val screen = hold(host, FakeLater(), landscape)
        screen.engage()
        screen.pause()
        screen.end()
        assertEquals(listOf<Int?>(whileOpen, DEFAULT_CUTOUT), host.cutoutWrites)
    }

    @Test
    fun `a window that is not there has no cutout mode to take or give back, and the orientation goes on`() {
        val host = FakeHost(Surface.ROTATION_0, unspecified)
        host.cutoutMode = null
        host.cutoutWrites.clear()
        val screen = hold(host, FakeLater(), landscape)
        screen.engage()
        screen.end()
        assertEquals("the window's mode is taken on, and nothing was there to give back", listOf<Int?>(whileOpen), host.cutoutWrites)
    }

    @Test
    fun `the cutout is not given back to an activity that is gone, by the close or by the pause`() {
        val closing = FakeHost(Surface.ROTATION_0, unspecified)
        val closed = hold(closing, FakeLater(), landscape)
        closed.engage()
        closing.gone = true
        closed.end()
        assertEquals("only the window's mode of the lock was ever written", listOf<Int?>(whileOpen), closing.cutoutWrites)
        val pausing = FakeHost(Surface.ROTATION_0, unspecified)
        val paused = hold(pausing, FakeLater(), landscape)
        paused.engage()
        pausing.gone = true
        paused.pause()
        assertEquals(listOf<Int?>(whileOpen), pausing.cutoutWrites)
        assertEquals("nor the request", listOf(landscape), pausing.writes)
        assertFalse(paused.held)
    }

    @Test
    fun `the position that changes on an activity that is gone is not asked`() {
        val host = FakeHost(Surface.ROTATION_0, unspecified)
        val screen = hold(host, FakeLater(), landscape)
        screen.engage()
        host.gone = true
        screen.relock(PodOrientation.DEG_180.activityOrientation)
        assertEquals(listOf(landscape), host.writes)
    }
}
