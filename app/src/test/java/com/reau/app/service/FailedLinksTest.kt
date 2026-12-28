package com.reau.app.service

import com.reau.app.dash.DashSession
import com.reau.app.dash.DashState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.SocketException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A dash session that fails at once, with the listener of its states too late to see it had tried again: the machine hears of the failure all the same and asks for the next try. The states' listener
 * runs here on a thread the test holds, as a busy phone does, so the session goes from ERROR to CONNECTING and back to ERROR with nobody looking.
 */
class FailedLinksTest {
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busyThread = Executors.newSingleThreadExecutor()
    private val busy = CoroutineScope(SupervisorJob() + busyThread.asCoroutineDispatcher())
    private val held = CountDownLatch(1)
    private val session = DashSession(io, socketFactory = { throw SocketException("Binding socket to network 454 failed: EPERM (Operation not permitted)") })

    private var projection = Projection()
    private val effects = mutableListOf<ProjectionEffect>()

    @After
    fun tearDown() {
        held.countDown()
        session.disconnect()
        io.cancel()
        busy.cancel()
        busyThread.shutdown()
    }

    @Synchronized
    private fun on(event: ProjectionEvent) {
        val step = ProjectionMachine.step(projection, event)
        projection = step.state
        effects += step.effects
    }

    @Synchronized
    private fun dash(): DashLink = projection.dash

    /** One try of the session, over when every coroutine of it is: whatever it had to tell was told. */
    private fun tryFails() {
        session.connect("DashFake")
        val end = System.nanoTime() + 10_000_000_000L
        while (session.state.value != DashState.ERROR || !io.coroutineContext.job.children.none()) {
            assertTrue("the try never failed (${session.state.value})", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    @Test
    fun `a try that fails before the listener of the states runs is still a drop, tried again`() {
        session.tellLinks(io, busy) { on(ProjectionEvent.DashChanged(it)) }
        on(ProjectionEvent.Start)
        on(ProjectionEvent.Prepared)
        tryFails()
        busyThread.submit {}.get()
        assertEquals(DashLink.DROPPED, dash())

        busyThread.execute { held.await() }
        on(ProjectionEvent.DashRetryDue)
        assertEquals(DashLink.CONNECTING, dash())
        effects.clear()
        tryFails()
        held.countDown()
        repeat(3) { busyThread.submit {}.get() }

        assertEquals("the machine waits for a link that already failed", DashLink.DROPPED, dash())
        assertTrue("and asks for no other try: $effects", effects.any { it is ProjectionEffect.RetryDashIn })
    }

    @Test
    fun `a failure told when the session is no longer in error is no drop of what came after it`() {
        val told = mutableListOf<DashLink>()
        session.tellLinks(io, busy) { told += it }

        session.onError?.invoke("told late")
        runBlocking { io.coroutineContext.job.children.forEach { it.join() } }

        assertEquals(DashState.IDLE, session.state.value)
        assertEquals(emptyList<DashLink>(), told)
    }

    /** The machine answers a drop by ending the video loop: its threads are interrupted first, and then it waits for the compositor's. The thread that fails here is one of those, as the video loop's are. */
    @Test
    fun `a failure told by a thread that the stop ends does not cut the stop in half`() {
        val watch = Executors.newSingleThreadExecutor()
        val stopped = CountDownLatch(1)
        session.tellLinks(io, busy) {
            if (it != DashLink.DROPPED) return@tellLinks
            watch.shutdownNow()
            CountDownLatch(1).await(20, TimeUnit.MILLISECONDS)
            stopped.countDown()
        }

        watch.execute { session.fail("lost by the video loop's thread", session.generation) }

        assertTrue("the stop was not carried out to its end", stopped.await(5, TimeUnit.SECONDS))
    }

    /** Every link told, in the order told; the machine takes them only when the test says, as the service's worker does. */
    private val heard = java.util.concurrent.LinkedBlockingQueue<DashLink>()

    private fun failures(count: Int): List<DashLink> {
        val got = mutableListOf<DashLink>()
        while (got.count { it == DashLink.DROPPED } < count) {
            got += checkNotNull(heard.poll(10, TimeUnit.SECONDS)) { "only $got" }
        }
        // Nothing late: whatever else was on its way is in by now.
        while (true) got += heard.poll(300, TimeUnit.MILLISECONDS) ?: return got
    }

    @Test
    fun `a drop heard both ways is one drop, even when the dash is tried again before the second`() {
        session.tellLinks(io, busy) { heard += it }
        on(ProjectionEvent.Start)
        on(ProjectionEvent.Prepared)
        // The dash is up and its Wi-Fi came back as another network just now: the drop is tried at once, so the machine is "connecting" when a second report comes.
        on(ProjectionEvent.DashChanged(DashLink.READY))
        on(ProjectionEvent.BikeNetworkAvailable)
        session.connect("DashFake")
        val told = failures(1)
        // A live session falls straight to ERROR: of what this short one said, only the drop is the machine's here.
        told.filter { it == DashLink.DROPPED }.forEach { on(ProjectionEvent.DashChanged(it)) }

        assertEquals("$told", 1, told.count { it == DashLink.DROPPED })
        assertEquals(DashLink.CONNECTING, dash())
        assertEquals("no try counted: $effects", 0, projection.dashRetries)
    }

    @Test
    fun `two sessions that fail one right after the other are two drops`() {
        session.tellLinks(io, busy) { heard += it }
        session.connect("DashFake")
        val first = failures(1)
        session.connect("DashFake")
        val second = failures(1)

        assertEquals("$first $second", 2, (first + second).count { it == DashLink.DROPPED })
    }

    /** The dash coming back after a drop: the session that failed is still the last one that did, and the machine needs the states of the new one all the same (the link that is ready begins the video). */
    @Test
    fun `the states of the try that follows a drop are told while it lives`() {
        val second = CountDownLatch(1)
        val tries = AtomicInteger()
        val session = DashSession(
            io,
            socketFactory = {
                if (tries.getAndIncrement() > 0) second.await()
                throw SocketException("Network is unreachable")
            },
        )
        session.tellLinks(io, busy) { heard += it }
        session.connect("DashFake")
        failures(1)

        session.connect("DashFake")
        val told = heard.poll(5, TimeUnit.SECONDS)
        second.countDown()

        assertEquals("the machine never hears of the dash that came back", DashLink.CONNECTING, told)
    }

    @Test
    fun `a state read before the failure and said after its drop does not reach the machine`() {
        var session = 1
        var error = true
        val told = mutableListOf<DashLink>()
        val links = ToldLinks({ session }, { error }) { told += it }

        links.tell(DashLink.DROPPED)
        links.tell(DashLink.CONNECTING)
        links.tell(DashLink.DROPPED)
        assertEquals(listOf(DashLink.DROPPED), told)

        // The next try is under way, then fails too.
        error = false
        links.tell(DashLink.CONNECTING)
        session = 2
        error = true
        links.tell(DashLink.DROPPED)
        assertEquals(listOf(DashLink.DROPPED, DashLink.CONNECTING, DashLink.DROPPED), told)
    }

    @Test
    fun `the projection hears them`() {
        val live = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue("session.tellLinks(scope) { report(ProjectionEvent.DashChanged(it)) }" in live)
        assertTrue("and nothing else reads the session's states as links", "ProjectionMachine.dashLinks(" !in live)
    }
}
