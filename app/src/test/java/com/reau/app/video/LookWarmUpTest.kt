package com.reau.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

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

    @Test
    fun `the app's compile runs on a thread of its own, not on the one that starts it`() {
        // The launcher of [LookWarmUp.shared] itself, handed a task of the test's: its own compile needs Android.
        @Suppress("UNCHECKED_CAST")
        val launch = LookWarmUp::class.java.getDeclaredField("launch").apply { isAccessible = true }.get(LookWarmUp.shared) as (Runnable) -> Unit
        val ran = CountDownLatch(1)
        var on: Thread? = null
        launch(Runnable { on = Thread.currentThread(); ran.countDown() })
        assertTrue(ran.await(WAIT_S, TimeUnit.SECONDS))
        assertNotSame("compiled on the caller's thread, the compositor's", Thread.currentThread(), on)
        assertEquals("look-shader", on?.name)
        assertTrue("nothing waits for it", on?.isDaemon == true)
    }

    @Test
    fun `ready answers at once while the compile is running`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val compile = {
            entered.countDown()
            release.await(WAIT_S, TimeUnit.SECONDS)
            Unit
        }
        val warm = LookWarmUp(compile, { clock }, { thread(isDaemon = true) { it.run() } })
        warm.begin(said::add)
        assertTrue(entered.await(WAIT_S, TimeUnit.SECONDS))
        val answered = CountDownLatch(1)
        var ready = true
        thread(isDaemon = true) {
            ready = warm.ready()
            answered.countDown()
        }
        val atOnce = answered.await(AT_ONCE_S, TimeUnit.SECONDS)
        release.countDown()
        assertTrue("ready() waited for the compile: the compositor would stand still", atOnce)
        assertFalse(ready)
    }

    private companion object {
        const val WAIT_S = 10L
        const val AT_ONCE_S = 2L
    }
}
