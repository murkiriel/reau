package com.reau.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookWarmUpTest {
    private var clock = 1_000L
    private val said = mutableListOf<String>()
    private val tasks = mutableListOf<Runnable>()
    private var compiled = 0

    private fun warmUp(compile: () -> Unit = { compiled++ }) = LookWarmUp(compile, { clock }, { tasks += it })

    @Test
    fun `with nothing started the looks are taken as before`() {
        assertTrue(warmUp().ready())
        assertTrue(tasks.isEmpty())
    }

    @Test
    fun `no look until the compile is over, and one line says how long it took`() {
        val warm = warmUp()
        warm.begin(said::add)
        assertFalse(warm.ready())
        assertEquals("the compile is not run by the caller", 0, compiled)
        clock += 250
        tasks.single().run()
        assertEquals(1, compiled)
        assertTrue(warm.ready())
        assertEquals(listOf("compositor: the look's shader compiled apart in 250 ms"), said)
    }

    @Test
    fun `it is compiled once, however many compositors start`() {
        val warm = warmUp()
        warm.begin(said::add)
        warm.begin(said::add)
        assertEquals(1, tasks.size)
        tasks.single().run()
        warm.begin(said::add)
        assertEquals(1, tasks.size)
        assertTrue(warm.ready())
    }

    @Test
    fun `a compile that fails leaves the looks as before`() {
        val warm = warmUp { error("no context") }
        warm.begin(said::add)
        tasks.single().run()
        assertTrue(warm.ready())
        assertTrue(said.single(), said.single().contains("not compiled apart") && said.single().contains("no context"))
    }

    @Test
    fun `a thread that does not start leaves the looks as before`() {
        val warm = LookWarmUp({ compiled++ }, { clock }, { throw OutOfMemoryError("no thread") })
        warm.begin(said::add)
        assertTrue(warm.ready())
        assertEquals(1, said.size)
    }

    @Test
    fun `a compile that never ends is waited for only so long`() {
        val warm = warmUp()
        warm.begin(said::add)
        clock += LookWarmUp.LIMIT_MS - 1
        assertFalse(warm.ready())
        clock += 1
        assertTrue(warm.ready())
        assertTrue(warm.ready())
        assertEquals("told once", 1, said.size)
    }
}
