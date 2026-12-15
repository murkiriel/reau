package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the pod's silence of Android Auto is told as sure: the plan B already in force, or still going after the grace. */
class PodSilenceGraceTest {
    private var landscape = false
    private val told = mutableListOf<Boolean>()
    private val pending = mutableListOf<Pair<Long, () -> Unit>>()
    private val grace = PodSilenceGrace(
        landscape = { landscape },
        schedule = { delay, action ->
            val entry = delay to action
            pending += entry
            ({ pending -= entry })
        },
        report = { told += it },
    )

    @Test
    fun `before the plan B the silence waits half a minute and is told only if it is still there`() {
        grace.silent(true)
        assertTrue(told.isEmpty())
        assertEquals(listOf(30_000L), pending.map { it.first })
        pending.single().second()
        assertEquals(listOf(true), told)
    }

    @Test
    fun `a silence that ends within the grace tells nothing`() {
        grace.silent(true)
        grace.silent(false)
        assertTrue(pending.isEmpty())
        assertTrue(told.isEmpty())
    }

    @Test
    fun `with the plan B in force the silence is told at once, with nothing waiting`() {
        landscape = true
        grace.silent(true)
        assertEquals(listOf(true), told)
        assertTrue(pending.isEmpty())
    }

    @Test
    fun `a new silence replaces the wait of the old one, and the end of the run calls it off`() {
        grace.silent(true)
        grace.silent(true)
        assertEquals(1, pending.size)
        grace.cancel()
        assertTrue(pending.isEmpty())
        assertTrue(told.isEmpty())
    }
}
