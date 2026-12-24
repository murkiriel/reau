package com.reau.app.devtools

import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.PodManeuverMap
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The Pod's arrow test (the owner's request of 11/12/2026, the pair of the dash's): its steps, what the screen writes for the photo, and when it may run. */
class PodArrowTrialTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var log: File

    @Before
    fun setUp() {
        PodArrowTrial.stop()
        log = tmp.newFile("ride-pod-arrow.log")
        RideDiagnostics.testOnlySetFile(log)
    }

    @After
    fun tearDown() {
        PodArrowTrial.clockMs = { System.nanoTime() / 1_000_000L }
        PodArrowTrial.stop()
        RideDiagnostics.testOnlyReset()
    }

    @Test
    fun `the test is off at the start, and the real guidance is the Pod's`() {
        assertNull(PodArrowTrial.guidance())
        assertNull(PodArrowTrial.now.value)
    }

    @Test
    fun `every step has an icon of the Pod's own table and a distance, and the sequence covers the families of the dash's test`() {
        for (step in PodArrowTrial.steps) {
            assertNotEquals("type ${step.type}", PodManeuverMap.UNKNOWN, step.icon)
            assertTrue(step.meters in 0..800)
        }
        val icons = PodArrowTrial.steps.map { it.icon }.toSet()
        // The straight, the turns, slight and sharp, the U-turns, keep and fork, the ramps off and on, the merges, a roundabout each way, the ferry and the arrivals.
        val families = listOf(
            PodManeuverMap.STRAIGHT, PodManeuverMap.TURN_LEFT, PodManeuverMap.TURN_RIGHT, PodManeuverMap.SLIGHT_LEFT, PodManeuverMap.SLIGHT_RIGHT, PodManeuverMap.SHARP_LEFT,
            PodManeuverMap.SHARP_RIGHT, PodManeuverMap.UTURN_LEFT, PodManeuverMap.UTURN_RIGHT, PodManeuverMap.KEEP_LEFT, PodManeuverMap.KEEP_RIGHT, PodManeuverMap.FORK_LEFT,
            PodManeuverMap.FORK_RIGHT, PodManeuverMap.OFF_RAMP_LEFT, PodManeuverMap.OFF_RAMP_RIGHT, PodManeuverMap.OFF_RAMP_SLIGHT_LEFT, PodManeuverMap.OFF_RAMP_SLIGHT_RIGHT,
            PodManeuverMap.ON_RAMP_LEFT, PodManeuverMap.ON_RAMP_RIGHT, PodManeuverMap.MERGE_FROM_LEFT, PodManeuverMap.MERGE_FROM_RIGHT, PodManeuverMap.ROUNDABOUT_CW + 1,
            PodManeuverMap.ROUNDABOUT_CCW + 2, PodManeuverMap.FERRY, PodManeuverMap.ARRIVE, PodManeuverMap.ARRIVE_LEFT, PodManeuverMap.ARRIVE_RIGHT, PodManeuverMap.DEPART,
        )
        assertEquals("missing: ${families.filterNot { it in icons }}", emptyList<Int>(), families.filterNot { it in icons })
        assertTrue("the short sequence stays short: ${PodArrowTrial.steps.size}", PodArrowTrial.steps.size in 20..40)
        // The distances cross the Pod's proximity bands (the far, the near and the turn itself, 0 m).
        assertTrue(PodArrowTrial.steps.map { it.meters }.toSet().containsAll(listOf(800, 300, 120, 60, 25, 0)))
    }

    @Test
    fun `next and previous step through the sequence and wrap, and each is a guidance of an active route with a distance`() {
        val steps = PodArrowTrial.steps
        PodArrowTrial.next()
        assertEquals(steps.first(), PodArrowTrial.now.value)
        val g = PodArrowTrial.guidance()!!
        assertTrue(g.active && !g.rerouting)
        assertEquals(steps.first().type, g.maneuverType)
        assertEquals(steps.first().meters, g.distanceToManeuverMeters)
        assertTrue("the route has its rest, so the bottom line has something to say", g.distanceRemainingMeters > 0)
        PodArrowTrial.next()
        assertEquals(steps[1], PodArrowTrial.now.value)
        PodArrowTrial.previous()
        PodArrowTrial.previous()
        assertEquals("the first's previous is the last", steps.last(), PodArrowTrial.now.value)
        PodArrowTrial.next()
        assertEquals("the last's next is the first", steps.first(), PodArrowTrial.now.value)
    }

    @Test
    fun `a test left alone for a minute ends by itself and gives the real guidance back, and a touch starts the count again`() {
        var now = 1_000L
        PodArrowTrial.clockMs = { now }
        PodArrowTrial.next()
        now += PodArrowTrial.IDLE_LIMIT_MS - 1
        assertEquals("not yet", PodArrowTrial.steps.first().guidance, PodArrowTrial.guidance())
        PodArrowTrial.next()
        now += PodArrowTrial.IDLE_LIMIT_MS - 1
        assertEquals("the touch counted from its own time", PodArrowTrial.steps[1].guidance, PodArrowTrial.guidance())
        now += 1
        assertNull("a minute with no touch: the real one", PodArrowTrial.guidance())
        assertNull(PodArrowTrial.now.value)
        RideDiagnostics.logAndWait("ui", "end")
        assertTrue(log.readText().contains("no touch for 60 s"))
        // It stays ended until a new touch.
        now += 5_000
        assertNull(PodArrowTrial.guidance())
        PodArrowTrial.next()
        assertEquals(PodArrowTrial.steps.first().guidance, PodArrowTrial.guidance())
    }

    @Test
    fun `previous with the test off starts at the last step`() {
        PodArrowTrial.previous()
        assertEquals(PodArrowTrial.steps.last(), PodArrowTrial.now.value)
    }

    @Test
    fun `stop gives the real guidance back, says so in the log, and says nothing when it was off`() {
        PodArrowTrial.stop()
        RideDiagnostics.logAndWait("ui", "end")
        assertTrue(log.readLines().none { "[debug]" in it })
        PodArrowTrial.next()
        PodArrowTrial.stop()
        assertNull(PodArrowTrial.guidance())
        RideDiagnostics.logAndWait("ui", "end")
        val text = log.readText()
        assertTrue(text, text.contains("pod arrow test: ") && text.contains("(debug build only)"))
        assertTrue(text, text.contains("pod arrow test ended: the real guidance goes back"))
    }

    @Test
    fun `the label is the icon byte with its name in the language, and the distance`() {
        val words = ArrowTrial.LabelWords("hides the bubble", "no name yet")
        val turn = PodArrowTrial.steps.first { it.icon == PodManeuverMap.TURN_RIGHT }
        assertEquals("${ArrowTrial.label(0x15, "en", words)}, ${turn.meters} m", PodArrowTrial.label(turn, "en", words))
        assertTrue(PodArrowTrial.label(turn, "en", words).startsWith("0x15  "))
        assertTrue(PodArrowTrial.label(turn, "pt", words).endsWith(", ${turn.meters} m"))
        assertTrue(PodArrowTrial.label(turn).startsWith("0x15  "))
        assertTrue(PodArrowTrial.label(turn).endsWith(", ${turn.meters} m"))
    }

    @Test
    fun `it may run only with the projection running in the pod mode and the Pod ready`() {
        assertTrue(DebugTriggers.podArrowTestAvailable(Phase.RUNNING, podMode = true, pod = PodLink.READY))
        assertFalse(DebugTriggers.podArrowTestAvailable(Phase.RUNNING, podMode = true, pod = PodLink.DROPPED))
        assertFalse(DebugTriggers.podArrowTestAvailable(Phase.RUNNING, podMode = true, pod = PodLink.PIN_NEEDED))
        assertFalse(DebugTriggers.podArrowTestAvailable(Phase.RUNNING, podMode = true, pod = PodLink.GAVE_UP))
        assertFalse("not in the dash mode", DebugTriggers.podArrowTestAvailable(Phase.RUNNING, podMode = false, pod = PodLink.READY))
        assertFalse(DebugTriggers.podArrowTestAvailable(Phase.PREPARING, podMode = true, pod = PodLink.READY))
        assertFalse(DebugTriggers.podArrowTestAvailable(Phase.STOPPED, podMode = true, pod = PodLink.READY))
    }
}
