package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Which surface the pod's video goes to, tried with fakes: the compositor's if it came up, else the drain's, the compositor let go at once and before the drain is made. */
class PodVideoSurfaceTest {
    private val calls = ArrayList<String>()
    private val notes = ArrayList<String>()
    private val compositorSurface = "compositor"
    private val drainSurface = "drain"

    private fun pick(
        start: () -> String? = { calls += "start"; compositorSurface },
        release: () -> Unit = { calls += "release" },
        drain: () -> String = { calls += "drain"; drainSurface },
    ) = PodVideoSurface.pick(start, release, drain) { notes += it }

    @Test
    fun `a compositor that came up has the video, and no drain is made nor the compositor let go`() {
        val picked = pick()
        assertSame(compositorSurface, picked.surface)
        assertTrue(picked.viaCompositor)
        assertEquals(listOf("start"), calls)
        assertEquals(emptyList<String>(), notes)
    }

    @Test
    fun `a compositor that says no is let go at once, before the drain, and the drain has the video`() {
        val picked = pick(start = { calls += "start"; null })
        assertSame(drainSurface, picked.surface)
        assertFalse(picked.viaCompositor)
        assertEquals(listOf("start", "release", "drain"), calls)
        assertEquals(1, notes.count { "did not start" in it })
    }

    @Test
    fun `a compositor that throws is let go and the drain has the video`() {
        val picked = pick(start = { calls += "start"; error("no GL") })
        assertSame(drainSurface, picked.surface)
        assertFalse(picked.viaCompositor)
        assertEquals(listOf("start", "release", "drain"), calls)
        assertTrue(notes.any { "failed to start" in it })
    }

    @Test
    fun `a compositor that cannot be let go does not keep the drain from being made`() {
        val picked = pick(start = { null }, release = { calls += "release"; error("stuck") })
        assertSame(drainSurface, picked.surface)
        assertEquals(listOf("release", "drain"), calls)
        assertTrue(notes.any { "letting the compositor go failed" in it })
    }

    @Test
    fun `a drain that cannot be made is the caller's failure, with the compositor already gone`() {
        try {
            pick(start = { calls += "start"; null }, drain = { calls += "drain"; error("no reader") })
            fail("the failure is the caller's")
        } catch (e: IllegalStateException) {
            assertEquals("no reader", e.message)
        }
        assertEquals(listOf("start", "release", "drain"), calls)
    }
}
