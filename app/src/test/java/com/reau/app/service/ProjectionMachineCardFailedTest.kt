package com.reau.app.service

import com.reau.app.aa.AaLinkState
import com.reau.app.service.ProjectionEffect.FinishStop
import com.reau.app.service.ProjectionEffect.Release
import com.reau.app.service.ProjectionEffect.StopAndroidAuto
import com.reau.app.service.ProjectionEffect.StopDash
import com.reau.app.service.ProjectionEffect.StopVideo
import com.reau.app.service.ProjectionEvent.AndroidAutoChanged
import com.reau.app.service.ProjectionEvent.CardFailed
import com.reau.app.service.ProjectionEvent.DashChanged
import com.reau.app.service.ProjectionEvent.Prepared
import com.reau.app.service.ProjectionEvent.Start
import com.reau.app.service.ProjectionEvent.StartCard
import com.reau.app.service.ProjectionEvent.Stop
import com.reau.app.service.ProjectionEvent.StopDone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A card that could not be drawn, not even the default picture, never leaves the wallpaper at "Conectando / Esperando o painel": the projection stops as a Desligar does, and the
 * screen says the reason, as it does for a start that failed.
 */
class ProjectionMachineCardFailedTest {
    private var state = Projection()

    private fun on(event: ProjectionEvent): List<ProjectionEffect> {
        val step = ProjectionMachine.step(state, event)
        state = step.state
        return step.effects
    }

    private fun runningCard() {
        on(StartCard)
        on(Prepared)
    }

    @Test
    fun `a card that cannot be drawn stops the projection with the reason, the way a Desligar does`() {
        runningCard()
        assertEquals(Headline.CONNECTING, state.headline)
        assertEquals(listOf(StopAndroidAuto, StopDash, Release, FinishStop), on(CardFailed("no picture")))
        assertEquals(Phase.STOPPED, state.phase)
        assertTrue(state.stopping)
        assertEquals("no picture", state.problem)
        assertEquals(Headline.STOPPING, state.headline)
    }

    @Test
    fun `with the dash ready its video is stopped too`() {
        runningCard()
        on(DashChanged(DashLink.READY))
        assertEquals(listOf(StopVideo, StopAndroidAuto, StopDash, Release, FinishStop), on(CardFailed("no picture")))
    }

    @Test
    fun `once the stop is done the headline is the problem and the reason stays to be read`() {
        runningCard()
        on(CardFailed("no picture"))
        assertTrue(on(StopDone).isEmpty())
        assertEquals(Projection(problem = "no picture"), state)
        assertEquals(Headline.PROBLEM, state.headline)
    }

    @Test
    fun `a Desligar of the rider's leaves no problem behind`() {
        runningCard()
        on(Stop)
        on(StopDone)
        assertEquals(Projection(), state)
        assertNull(state.problem)
    }

    @Test
    fun `the next start leaves the old problem behind`() {
        runningCard()
        on(CardFailed("no picture"))
        on(StopDone)
        on(StartCard)
        assertNull(state.problem)
        assertEquals(Phase.PREPARING, state.phase)
    }

    @Test
    fun `a card that fails while another failure's stop is going on changes nothing`() {
        runningCard()
        on(CardFailed("first"))
        assertTrue(on(CardFailed("second")).isEmpty())
        assertEquals("first", state.problem)
    }

    @Test
    fun `it is for a running card only`() {
        assertTrue("stopped", on(CardFailed("x")).isEmpty())
        assertEquals(Projection(), state)
        on(StartCard)
        assertTrue("still preparing", on(CardFailed("x")).isEmpty())
        assertEquals(Phase.PREPARING, state.phase)
        assertNull(state.problem)
    }

    @Test
    fun `a projection with Android Auto is not touched by it`() {
        on(Start)
        on(Prepared)
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        val before = state
        assertTrue(on(CardFailed("x")).isEmpty())
        assertEquals(before, state)
    }
}
