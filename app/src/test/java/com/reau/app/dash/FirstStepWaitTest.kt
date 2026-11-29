package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The wait for a route's first step ([FirstStepWait]), with the time handed in: nothing here sleeps. */
class FirstStepWaitTest {
    private val wait = FirstStepWait()

    @Test
    fun `with no state of a route there is nothing to wait for`() {
        assertFalse(wait.waiting(1_000))
        assertFalse(wait.due(1_000))
    }

    @Test
    fun `the first state with no step starts a wait of 300 ms`() {
        assertTrue(wait.noStep(1_000))
        assertTrue(wait.waiting(1_000))
        assertTrue(wait.waiting(1_299))
        assertFalse(wait.waiting(1_300))
        assertFalse(wait.due(1_299))
        assertTrue(wait.due(1_300))
        assertEquals(300L, FirstStepWait.WAIT_MS)
    }

    @Test
    fun `another state with no step does not move the start of the wait`() {
        wait.noStep(1_000)
        assertFalse(wait.noStep(1_200))
        assertFalse(wait.waiting(1_300))
    }

    @Test
    fun `a step in time ends the wait and says so`() {
        wait.noStep(1_000)
        assertTrue(wait.step(1_040))
        assertFalse(wait.waiting(1_041))
        assertFalse(wait.due(1_400))
    }

    @Test
    fun `a step after the wait was over ends nothing`() {
        wait.noStep(1_000)
        assertFalse(wait.step(1_400))
    }

    @Test
    fun `a step with no wait before it says nothing, and no wait starts after it in the same route`() {
        assertFalse(wait.step(1_000))
        assertFalse(wait.noStep(1_100))
        assertFalse(wait.waiting(1_100))
    }

    @Test
    fun `a route that ended makes the next one wait again`() {
        wait.noStep(1_000)
        wait.step(1_040)
        wait.reset()
        assertTrue(wait.noStep(5_000))
        assertTrue(wait.waiting(5_100))
    }
}
