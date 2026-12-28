package com.reau.app.trips

import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.settings.REauSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** One recording for each time REau projects with the trips wanted, and nothing at all otherwise. */
class TripRunsTest {
    private class Run : TripRun {
        var looks = 0
        var ends = 0
        override val movedMs: Long? = null

        override fun look() {
            looks++
        }

        override fun erase(id: Long?): Boolean? = null

        override fun end() {
            ends++
        }
    }

    private val projection = MutableStateFlow(Projection())
    private val startedAt = MutableStateFlow<Long?>(null)
    private val opened = ArrayList<Run>()
    private var fails = false

    // Everything runs at once, on the test's thread.
    private val runs = TripRuns(projection, startedAt, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)) {
        check(!fails) { "no thread to be had" }
        Run().also { opened += it }
    }
    private val on = REauSettings(tripHistory = true)

    /** As the service does it: the time first, the phase after. */
    private fun turnOn(atMs: Long) {
        startedAt.value = atMs
        projection.value = Projection(Phase.PREPARING)
        projection.value = Projection(Phase.RUNNING)
    }

    private fun turnOff() {
        projection.value = Projection(stopping = true)
        startedAt.value = null
        projection.value = Projection()
    }

    /** Whoever looks at the projection for the trips. */
    private fun watchers() = projection.subscriptionCount.value + startedAt.subscriptionCount.value

    @Test
    fun `with the switch off nobody looks at the projection and nothing is opened`() {
        runs.follow(REauSettings(), debugBuild = true)
        turnOn(1)
        assertEquals(0, watchers())
        assertEquals(0, opened.size)
        assertNull(runs.run)
    }

    @Test
    fun `in a release the stored switch opens nothing either`() {
        runs.follow(on, debugBuild = false)
        turnOn(1)
        assertEquals(0, watchers())
        assertEquals(0, opened.size)
    }

    @Test
    fun `one is opened with the projection running, looks at its changes and ends with it`() {
        runs.follow(on, debugBuild = true)
        startedAt.value = 1
        projection.value = Projection(Phase.PREPARING)
        assertEquals("not while it prepares", 0, opened.size)
        projection.value = Projection(Phase.RUNNING)
        val run = opened.single()
        assertSame(run, runs.run)
        projection.value = Projection(Phase.RUNNING, dash = DashLink.CONNECTING)
        projection.value = Projection(Phase.RUNNING, dash = DashLink.READY)
        assertEquals(2, run.looks)
        turnOff()
        assertEquals(1, run.ends)
        assertNull(runs.run)
        turnOn(9)
        assertEquals(2, opened.size)
    }

    @Test
    fun `another Ligar is another recording, even with the Desligar unseen`() {
        runs.follow(on, debugBuild = true)
        turnOn(1)
        startedAt.value = 2
        assertEquals(1, opened[0].ends)
        assertEquals(2, opened.size)
        assertEquals(0, opened[1].ends)
    }

    @Test
    fun `the switch turned on and off with REau projecting counts at once`() {
        turnOn(1)
        runs.follow(on, debugBuild = true)
        assertEquals(1, opened.size)
        runs.follow(REauSettings(), debugBuild = true)
        assertEquals(1, opened.single().ends)
        assertNull(runs.run)
        assertEquals("nobody is left looking", 0, watchers())
        runs.follow(on, debugBuild = true)
        assertEquals(2, opened.size)
        assertEquals(0, opened[1].ends)
    }

    @Test
    fun `another setting changed is another look, not another recording`() {
        runs.follow(on, debugBuild = true)
        turnOn(1)
        runs.follow(on.copy(useLocation = false), debugBuild = true)
        assertEquals(1, opened.single().looks)
        assertEquals(0, opened.single().ends)
    }

    @Test
    fun `a recording that cannot be opened is a trip lost and nothing else`() {
        fails = true
        runs.follow(on, debugBuild = true)
        turnOn(1)
        projection.value = Projection(Phase.RUNNING, dash = DashLink.READY)
        assertNull(runs.run)
        turnOff()
        fails = false
        turnOn(2)
        assertEquals(1, opened.size)
    }
}
