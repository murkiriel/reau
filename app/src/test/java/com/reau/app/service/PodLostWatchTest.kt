package com.reau.app.service

import com.reau.app.pod.PodSession
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The phrase "Pod lost" (the owner's decision D6 of 11/12/2026): said once for each loss of a pod that was ready, only after the link stayed gone for the window the session itself needs to try
 * by every way it has; a quick reconnection says nothing, and neither does a pod that never was ready, the dash mode or a stopped run.
 */
class PodLostWatchTest {
    /** A timer of the test: the actions wait for [advance]. */
    private class Timer {
        var now = 0L
        private class Due(val at: Long, val action: () -> Unit, var live: Boolean = true)
        private val dues = mutableListOf<Due>()
        fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
            val due = Due(now + delayMs, action)
            dues += due
            return { due.live = false }
        }
        fun advance(ms: Long) {
            now += ms
            for (due in dues.filter { it.live && it.at <= now }) { due.live = false; due.action() }
        }
    }

    private val timer = Timer()
    private var said = 0
    private val lines = mutableListOf<String>()
    private var moving = true
    private val watch = PodLostWatch(timer::schedule, { said++ }, { moving }, { lines += it })

    private val running = Projection(phase = Phase.RUNNING, podMode = true, pod = PodLink.READY, podWasReady = true)
    private fun link(link: PodLink, was: Boolean = true) = running.copy(pod = link, podWasReady = was)

    @Test
    fun `the window is the session's own scan and pause, 30 s`() {
        assertEquals(PodSession.SCAN_WINDOW_MS + PodSession.SCAN_PAUSE_MS, PodLostWatch.WINDOW_MS)
        assertEquals(30_000L, PodLostWatch.WINDOW_MS)
    }

    @Test
    fun `a link that stays gone is said once, at the end of the window, however many states it goes through`() {
        watch.changed(running)
        watch.changed(link(PodLink.DROPPED))
        timer.advance(10_000)
        watch.changed(link(PodLink.CONNECTING))
        timer.advance(10_000)
        watch.changed(link(PodLink.SCANNING))
        timer.advance(9_999)
        assertEquals("not yet", 0, said)
        timer.advance(1)
        assertEquals(1, said)
        timer.advance(10 * 60_000)
        watch.changed(link(PodLink.GAVE_UP))
        timer.advance(60_000)
        assertEquals("once for the loss", 1, said)
        assertEquals(1, lines.size)
    }

    @Test
    fun `a link that goes with the bike parked is not told, even after the full window, and the next loss while moving is`() {
        moving = false
        watch.changed(link(PodLink.DROPPED))
        watch.changed(link(PodLink.SCANNING))
        timer.advance(10 * 60_000)
        assertEquals("the ignition off at a parking", 0, said)
        assertTrue(lines.toString(), lines.single().contains("no sign that the bike was moving"))
        // The Pod is back (the ignition on) and the bike rides: a new loss is told, once.
        watch.changed(link(PodLink.READY))
        moving = true
        watch.changed(link(PodLink.DROPPED))
        timer.advance(PodLostWatch.WINDOW_MS)
        assertEquals(1, said)
    }

    @Test
    fun `the bike's motion is asked when the link goes and not again while the same loss goes on`() {
        var asked = 0
        val own = Timer()
        val counted = PodLostWatch(own::schedule, {}, { asked++; true })
        counted.changed(link(PodLink.DROPPED))
        counted.changed(link(PodLink.CONNECTING))
        counted.changed(link(PodLink.SCANNING))
        assertEquals(1, asked)
    }

    @Test
    fun `the voice is called with no lock of the watch held`() {
        var held: Boolean? = null
        lateinit var own: PodLostWatch
        own = PodLostWatch(timer::schedule, { held = Thread.holdsLock(own) })
        own.changed(link(PodLink.DROPPED))
        timer.advance(PodLostWatch.WINDOW_MS)
        assertEquals(false, held)
    }

    @Test
    fun `a quick reconnection says nothing`() {
        watch.changed(link(PodLink.DROPPED))
        timer.advance(15_000)
        watch.changed(link(PodLink.READY))
        timer.advance(10 * 60_000)
        assertEquals(0, said)
    }

    @Test
    fun `each new loss counts its own window, and says again only after the link was ready`() {
        watch.changed(link(PodLink.DROPPED))
        timer.advance(PodLostWatch.WINDOW_MS)
        assertEquals(1, said)
        watch.changed(link(PodLink.READY))
        watch.changed(link(PodLink.DROPPED))
        timer.advance(PodLostWatch.WINDOW_MS - 1)
        assertEquals(1, said)
        timer.advance(1)
        assertEquals(2, said)
    }

    @Test
    fun `the window of a second loss does not start from the first's count`() {
        watch.changed(link(PodLink.DROPPED))
        timer.advance(20_000)
        watch.changed(link(PodLink.READY))
        timer.advance(5_000)
        watch.changed(link(PodLink.DROPPED))
        timer.advance(25_000)
        assertEquals("the old count was called off", 0, said)
        timer.advance(5_000)
        assertEquals(1, said)
    }

    @Test
    fun `a pod that never was ready, the dash mode, a stopped run and the stop of the mode are not a loss, each on its own`() {
        val cases = mapOf(
            "scanning, never ready" to link(PodLink.SCANNING, was = false),
            "gave up, never ready" to link(PodLink.GAVE_UP, was = false),
            "the dash mode, even with a pod that was ready once" to Projection(phase = Phase.RUNNING, dash = DashLink.DROPPED, dashWasReady = true, pod = PodLink.DROPPED, podWasReady = true),
            "the stop of the mode" to link(PodLink.OFF),
            "a stopped run" to link(PodLink.DROPPED).copy(phase = Phase.STOPPED),
            "a run being prepared" to link(PodLink.DROPPED).copy(phase = Phase.PREPARING),
        )
        for ((what, state) in cases) {
            val own = Timer()
            var told = 0
            PodLostWatch(own::schedule, { told++ }, { true }).changed(state)
            own.advance(10 * 60_000)
            assertEquals(what, 0, told)
            assertFalse(what, PodLostWatch.lost(state))
        }
        assertFalse(PodLostWatch.lost(running))
        assertTrue(PodLostWatch.lost(link(PodLink.DROPPED)))
    }

    @Test
    fun `a pod that goes with nothing to show is not said, and a route that begins with it gone has a window of its own`() {
        val gone = link(PodLink.SCANNING).copy(podGoneAtRest = true)
        watch.changed(running)
        watch.changed(gone)
        timer.advance(10 * 60_000)
        watch.changed(gone.copy(pod = PodLink.CONNECTING))
        timer.advance(10 * 60_000)
        assertEquals(0, said)
        assertTrue("nor is it put aside in the log as a loss: $lines", lines.isEmpty())
        watch.changed(link(PodLink.SCANNING))
        timer.advance(PodLostWatch.WINDOW_MS - 1)
        assertEquals(0, said)
        timer.advance(1)
        assertEquals(1, said)
    }

    @Test
    fun `a run that ends while the count goes says nothing, and a release calls it off`() {
        watch.changed(link(PodLink.DROPPED))
        timer.advance(10_000)
        watch.changed(link(PodLink.DROPPED).copy(phase = Phase.STOPPED))
        timer.advance(10 * 60_000)
        assertEquals(0, said)
        watch.changed(link(PodLink.DROPPED))
        watch.release()
        timer.advance(10 * 60_000)
        assertEquals(0, said)
    }

    @Test
    fun `the phrase follows the rules of every phrase, and leaves the dash's own memory alone`() {
        val first = VoiceRules.decide(VoiceRules.Memory(), VoiceCue.POD_LOST, switchOn = true, nowMs = 1_000L)
        assertTrue(first.say)
        assertFalse("the dash's going is not told by the Pod's phrase", first.after.dashGoneSaid)
        assertEquals(VoiceRules.Why.SWITCH_OFF, VoiceRules.decide(VoiceRules.Memory(), VoiceCue.POD_LOST, switchOn = false, nowMs = 1_000L).why)
        assertEquals(VoiceRules.Why.REPEATED, VoiceRules.decide(first.after, VoiceCue.POD_LOST, switchOn = true, nowMs = 1_000L + VoiceRules.REPEAT_MS - 1).why)
        assertTrue(VoiceRules.decide(first.after, VoiceCue.POD_LOST, switchOn = true, nowMs = 1_000L + VoiceRules.REPEAT_MS).say)
        // The dash's phrases are what they were: the dash's return is said only after its going, whatever the Pod said.
        assertEquals(VoiceRules.Why.NO_GONE_BEFORE, VoiceRules.decide(first.after, VoiceCue.DASH_BACK, switchOn = true, nowMs = 5_000L).why)
        assertTrue(VoiceRules.decide(first.after, VoiceCue.DASH_GONE, switchOn = true, nowMs = 5_000L).after.dashGoneSaid)
    }

    @Test
    fun `the service feeds it with each state, speaks the pod's cue and lets it go with the voice`() {
        val service = File("src/main/java/com/reau/app/service/ProjectionService.kt").readText()
        assertTrue(service.contains("podLost = PodLostWatch(::scheduleOnWorker, { RiderVoice.speak(VoiceCue.POD_LOST) }, NavMotion.shared::movingRecently) { log(it) }"))
        assertTrue(service.contains("private fun tellTheRider(before: Projection, after: Projection) {\n        // The pod's link gone past the session's own tries: said once by the voice (nothing in the dash mode, where no state is a lost pod).\n        podLost.changed(after)"))
        assertTrue(service.contains("podLost.release()"))
        // Said only by that watch, and the cue is the pod's alone.
        val uses = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.filter { "VoiceCue.POD_LOST" in it.readText() }.map { it.name }.toSet()
        assertEquals(setOf("ProjectionService.kt", "RiderVoice.kt"), uses)
    }
}
