package com.reau.app.devtools

import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.PodFailure
import com.reau.app.service.PodLink
import com.reau.app.service.PodLostWatch
import com.reau.app.service.ProjectionEvent
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The Pod's cases of "Simulate failures" (13/12/2026): each case is what the pod's session would tell the machine; pressed once is served once, in order, and a new run starts clean. */
class PodFaultInjectionTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var log: File

    @Before
    fun setUp() {
        PodFaultInjection.reset()
        log = tmp.newFile("ride-pod-fault.log")
        RideDiagnostics.testOnlySetFile(log)
    }

    @After
    fun tearDown() {
        PodFaultInjection.reset()
        RideDiagnostics.testOnlyReset()
    }

    @Test
    fun `nothing armed answers none`() {
        assertNull(PodFaultInjection.take())
        assertEquals(emptyList<PodFaultInjection.Case>(), PodFaultInjection.armedNow())
    }

    @Test
    fun `each case is the state the pod's session gives for it`() {
        assertEquals(ProjectionEvent.PodChanged(PodLink.DROPPED), PodFaultInjection.Case.LOST.event)
        assertEquals(ProjectionEvent.PodChanged(PodLink.GAVE_UP, PodFailure.PIN_REFUSED), PodFaultInjection.Case.PIN_REFUSED.event)
        assertEquals(ProjectionEvent.PodChanged(PodLink.GAVE_UP, PodFailure.PIN_TIMEOUT), PodFaultInjection.Case.PIN_TIMEOUT.event)
        assertEquals(ProjectionEvent.PodChanged(PodLink.GAVE_UP, PodFailure.NOT_FOUND), PodFaultInjection.Case.NOT_FOUND.event)
    }

    @Test
    fun `a press is served once, in the order of the presses, and says so in the log`() {
        PodFaultInjection.arm(PodFaultInjection.Case.PIN_REFUSED)
        PodFaultInjection.arm(PodFaultInjection.Case.LOST)
        assertEquals(listOf(PodFaultInjection.Case.PIN_REFUSED, PodFaultInjection.Case.LOST), PodFaultInjection.armedNow())
        assertEquals(PodFaultInjection.Case.PIN_REFUSED.event, PodFaultInjection.take())
        assertEquals(PodFaultInjection.Case.LOST.event, PodFaultInjection.take())
        assertNull(PodFaultInjection.take())
        RideDiagnostics.logAndWait("ui", "end")
        val text = log.readText()
        assertTrue(text, text.contains("pod fault injection armed: PIN_REFUSED (debug build only)"))
        assertTrue(text, text.contains("pod fault injection served: PIN_REFUSED"))
    }

    @Test
    fun `a new run starts clean`() {
        PodFaultInjection.arm(PodFaultInjection.Case.NOT_FOUND)
        PodFaultInjection.reset()
        assertNull(PodFaultInjection.take())
    }

    @Test
    fun `a simulated loss is kept longer than the window of the Pod lost phrase, so the voice can be heard`() {
        assertTrue(PodFaultInjection.HOLD_MS > PodLostWatch.WINDOW_MS)
    }

    @Test
    fun `the sides tell the machine the case, then the real link after the hold, and drop that call at the end of the run`() {
        val sides = File("src/main/java/com/reau/app/service/PodSides.kt").readText()
        assertTrue(sides.contains("com.reau.app.devtools.PodFaultInjection.take()?.let(::simulate)"))
        assertTrue(sides.contains("report(fake)"))
        assertTrue(sides.contains("handler.postDelayed(tellTheRealLink, com.reau.app.devtools.PodFaultInjection.HOLD_MS)"))
        assertTrue(sides.contains("if (podOn) report(ProjectionEvent.PodChanged(PodLinks.of(session.state), session.failure.takeIf { session.state == PodState.GAVE_UP }))"))
        assertTrue(sides.contains("handler.removeCallbacks(tellTheRealLink)\n        handler.postDelayed(tellTheRealLink,"))
        // The end of the run drops the call that was waiting, before it ends the session.
        assertTrue(sides.contains("handler.removeCallbacks(ticker)\n        handler.removeCallbacks(tellTheRealLink)\n        session.stop()"))
        assertTrue(sides.contains("com.reau.app.devtools.PodFaultInjection.reset()"))
        // The session itself is not touched by a case: no drop, no stop, no give-up from here.
        val simulate = sides.substringAfter("private fun simulate(").substringBefore("/** Whether a session of Android Auto is up")
        assertTrue(simulate, !simulate.contains("session.") && !simulate.contains("transport"))
    }
}
