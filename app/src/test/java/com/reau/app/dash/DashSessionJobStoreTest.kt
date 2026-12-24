package com.reau.app.dash

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * connect() stores the session coroutine before it runs (10/12/2026): launched at once, the coroutine could end or call disconnect() before the store, and
 * the store would then keep a job the switch-off had already ended. The hooks of [DashSession] stop connect() in the gap, so the order is looked at, not waited for.
 * The sockets are a factory that refuses, so nothing opens: what matters is whether the session coroutine ran.
 */
class DashSessionJobStoreTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val opened = AtomicInteger()

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun session() = DashSession(scope, socketFactory = { opened.incrementAndGet(); throw IOException("no sockets in this test") })

    private fun await(what: String, until: () -> Boolean) {
        val end = System.nanoTime() + 8_000_000_000L
        while (!until()) {
            assertTrue("timed out waiting for $what", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    @Test
    fun `the session coroutine is stored before it runs, and runs once it is`() {
        val s = session()
        s.testOnlyBeforeSessionStart = {
            Thread.sleep(300) // a coroutine launched at once would have asked for its sockets by now
            assertEquals("the session coroutine ran before it was stored", 0, opened.get())
            assertTrue("the session coroutine was not stored when it was about to start", s.testOnlySessionJobHeld())
        }
        s.connect("DashFake")
        await("the session coroutine to run") { opened.get() == 1 }
        await("the refused sockets to fail the session") { s.state.value == DashState.ERROR }
    }

    @Test
    fun `a switch-off between the store and the start ends the coroutine before it runs`() {
        val s = session()
        s.testOnlyBeforeSessionStart = { s.disconnect() }
        s.connect("DashFake")
        Thread.sleep(300)
        assertEquals("the session ran after the switch-off", 0, opened.get())
        assertFalse("the ended session's job is still stored", s.testOnlySessionJobHeld())
        assertEquals(DashState.IDLE, s.state.value)
    }

    @Test
    fun `a switch-off before the store leaves no job of the session stored`() {
        val s = session()
        s.testOnlyBeforeSessionJobStored = { s.disconnect() }
        s.connect("DashFake")
        Thread.sleep(300)
        assertEquals("the session ran after the switch-off", 0, opened.get())
        assertFalse("a job stored after the switch-off stays for the next disconnect to find", s.testOnlySessionJobHeld())
        assertEquals(DashState.IDLE, s.state.value)
    }

    @Test
    fun `a failure of the session between the claim and the store leaves the session from running`() {
        val s = session()
        val told = java.util.concurrent.CopyOnWriteArrayList<String>()
        s.onError = { told += it }
        // fail() in the gap finds no job of this session to end (the earlier one's is all the slot holds), so the store must not start the session after it.
        s.testOnlyBeforeSessionJobStored = { s.fail("the link was lost in the gap") }
        s.connect("DashFake")
        Thread.sleep(300)
        assertEquals("the session ran after its failure", 0, opened.get())
        assertFalse("the failed session's job is still stored", s.testOnlySessionJobHeld())
        assertEquals(DashState.ERROR, s.state.value)
        assertEquals(listOf("the link was lost in the gap"), told.toList())
    }
}
