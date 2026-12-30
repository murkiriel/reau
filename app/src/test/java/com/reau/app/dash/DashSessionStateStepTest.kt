package com.reau.app.dash

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.concurrent.thread

/**
 * A session that ends on another thread just before one of its steps (AUTHENTICATING, READY, STREAMING) stays ended. The step used to be written whatever the state was: over the ERROR of a
 * failure it read as a dash that is there, on a closed socket and with no watchdog left, and since [DashSession.connect] only begins from IDLE or ERROR nothing could begin again.
 *
 * No timing here: [DashSession.testOnlyBeforeAdvance] runs the other thread's work in the gap itself, and the state is looked at when every coroutine of the session is over.
 */
class DashSessionStateStepTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var fakeDash: FakeDashPeer? = null
    private val session = DashSession(
        scope,
        socketFactory = { DashSocket(null, ctrlDest = fakeDash!!.ctrlDest, rtpDest = fakeDash!!.rtpDest) },
        clockMs = ::nowMs,
    )

    private fun nowMs() = System.nanoTime() / 1_000_000L

    @After
    fun tearDown() {
        session.testOnlyBeforeAdvance = null
        session.disconnect()
        scope.cancel()
        fakeDash?.close()
    }

    private fun await(what: String, until: () -> Boolean) {
        val end = nowMs() + 15_000
        while (!until()) {
            assertTrue("timed out waiting for $what (state ${session.state.value})", nowMs() < end)
            Thread.sleep(10)
        }
    }

    /** A link to a dash of its own, begun and followed until the state [to]. */
    private fun linkUpTo(to: DashState) {
        fakeDash?.close()
        fakeDash = FakeDashPeer(clock = ::nowMs)
        session.navEntryDelay = {}
        session.connect("DashFake")
        await("$to") { session.state.value == to }
    }

    /** What [other] does on another thread, once, right before the session's step to [step]. */
    private fun before(step: DashState, other: () -> Unit) {
        session.testOnlyBeforeAdvance = { to ->
            if (to == step) {
                session.testOnlyBeforeAdvance = null
                val t = thread(name = "other") { other() }
                t.join(JOIN_MS)
                assertFalse("the other thread never returned", t.isAlive)
            }
        }
    }

    private fun fails() = session.fail("Dash stopped responding — connection lost")

    private fun everyCoroutineEnds() = await("the ended session's coroutines") { scope.coroutineContext.job.children.none() }

    @Test
    fun `a failure right before the greeting stays, and the next link is made`() {
        before(DashState.AUTHENTICATING, ::fails)
        linkUpTo(DashState.ERROR)
        everyCoroutineEnds()
        assertEquals(DashState.ERROR, session.state.value)

        linkUpTo(DashState.READY)
    }

    @Test
    fun `a failure right before the session is ready stays, and the next link is made`() {
        before(DashState.READY, ::fails)
        linkUpTo(DashState.ERROR)
        everyCoroutineEnds()
        assertEquals(DashState.ERROR, session.state.value)

        linkUpTo(DashState.READY)
    }

    @Test
    fun `a failure right before the stream begins stays, nothing of the stream is launched, and the next link streams`() {
        linkUpTo(DashState.READY)
        before(DashState.STREAMING, ::fails)

        session.startStreaming()

        assertEquals(DashState.ERROR, session.state.value)
        everyCoroutineEnds()

        linkUpTo(DashState.READY)
        session.startStreaming()
        assertEquals(DashState.STREAMING, session.state.value)
    }

    @Test
    fun `a switch-off right before the session is ready ends it, and it can be turned on again`() {
        before(DashState.READY, session::disconnect)
        linkUpTo(DashState.IDLE)
        everyCoroutineEnds()
        assertEquals(DashState.IDLE, session.state.value)

        linkUpTo(DashState.READY)
    }

    private companion object {
        const val JOIN_MS = 10_000L
    }
}
