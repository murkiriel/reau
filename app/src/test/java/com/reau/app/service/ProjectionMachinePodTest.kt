package com.reau.app.service

import com.reau.app.aa.AaLinkState
import com.reau.app.pod.PodFailure
import com.reau.app.service.ProjectionEffect.StartAndroidAuto
import com.reau.app.service.ProjectionEffect.StartDash
import com.reau.app.service.ProjectionEffect.StartPod
import com.reau.app.service.ProjectionEffect.StopAndroidAuto
import com.reau.app.service.ProjectionEffect.StopDash
import com.reau.app.service.ProjectionEffect.StopPod
import com.reau.app.service.ProjectionEffect.StopVideo
import com.reau.app.service.ProjectionEvent.AndroidAutoChanged
import com.reau.app.service.ProjectionEvent.AndroidAutoVideo
import com.reau.app.service.ProjectionEvent.DashChanged
import com.reau.app.service.ProjectionEvent.NetworkServer
import com.reau.app.service.ProjectionEvent.PodChanged
import com.reau.app.service.ProjectionEvent.Prepared
import com.reau.app.service.ProjectionEvent.Start
import com.reau.app.service.ProjectionEvent.StartPodMode
import com.reau.app.service.ProjectionEvent.Stop
import com.reau.app.service.ProjectionEvent.WifiRadio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Tripper Pod mode in the machine: Android Auto and the pod start together, nothing of the dash is started, looked for or said, and the headline follows the pod. The mode is
 * the start's (a [StartPodMode] in place of a [Start]); every other start is as it always was.
 */
class ProjectionMachinePodTest {
    private var state = Projection()

    private fun on(event: ProjectionEvent): List<ProjectionEffect> {
        val step = ProjectionMachine.step(state, event)
        state = step.state
        return step.effects
    }

    private fun running() {
        on(StartPodMode)
        on(Prepared)
    }

    @Test
    fun `the start in the pod mode prepares first and keeps the mode`() {
        assertEquals(listOf(ProjectionEffect.Prepare), on(StartPodMode))
        assertEquals(Phase.PREPARING, state.phase)
        assertTrue(state.podMode)
        assertEquals(Headline.PREPARING, state.headline)
    }

    @Test
    fun `prepared, Android Auto and the pod start together, with no dash and no video`() {
        on(StartPodMode)
        assertEquals(listOf(StartAndroidAuto, StartPod), on(Prepared))
        assertEquals(DashLink.OFF, state.dash)
        assertEquals(PodLink.SCANNING, state.pod)
        assertEquals(AaLinkState.CONNECTING, state.androidAuto)
        assertFalse(state.networkServer)
    }

    @Test
    fun `the plain start is not the pod mode, whatever the pod link says`() {
        on(Start)
        assertEquals(listOf(StartAndroidAuto, StartDash), on(Prepared))
        assertFalse(state.podMode)
        assertEquals(PodLink.OFF, state.pod)
        assertTrue(on(PodChanged(PodLink.READY)).isEmpty())
        assertEquals(PodLink.OFF, state.pod)
        assertFalse(state.podWasReady)
    }

    @Test
    fun `the dash is never looked for in the pod mode, whatever Android Auto or the dash side say`() {
        running()
        assertTrue(on(AndroidAutoChanged(AaLinkState.ACTIVE)).isEmpty())
        assertTrue(on(DashChanged(DashLink.READY)).isEmpty())
        assertTrue(on(DashChanged(DashLink.DROPPED)).isEmpty())
        assertTrue(on(AndroidAutoChanged(AaLinkState.DROPPED)).isEmpty())
        assertTrue(on(AndroidAutoChanged(AaLinkState.ACTIVE)).isEmpty())
        assertEquals(DashLink.OFF, state.dash)
        assertFalse(state.streaming)
    }

    @Test
    fun `the network server switch is not heard in the pod mode`() {
        running()
        assertTrue(on(NetworkServer(true)).isEmpty())
        assertFalse(state.networkServer)
        assertTrue(on(NetworkServer(false)).isEmpty())
        assertEquals(DashLink.OFF, state.dash)
    }

    @Test
    fun `a network server that is on does not take the pod mode's place in the headline or the alarms`() {
        val state = Projection(
            phase = Phase.RUNNING, podMode = true, networkServer = true, androidAuto = AaLinkState.ACTIVE, pod = PodLink.READY, podWasReady = true,
            wifiOff = true, aaNoVideo = true,
        )
        assertEquals(Headline.POD_READY, state.headline)
        assertFalse(state.wifiOffAlarm)
        assertFalse(state.noVideoAlarm)
        assertEquals(Headline.POD_SEARCHING, state.copy(pod = PodLink.SCANNING, podWasReady = false).headline)
    }

    @Test
    fun `the pod link follows what the session says, and ready counts as having been`() {
        running()
        on(PodChanged(PodLink.CONNECTING))
        assertEquals(PodLink.CONNECTING, state.pod)
        assertFalse(state.podWasReady)
        on(PodChanged(PodLink.READY))
        assertTrue(state.podWasReady)
        on(PodChanged(PodLink.DROPPED))
        assertEquals(PodLink.DROPPED, state.pod)
        assertTrue("a drop after a ready link is a loss", state.podWasReady)
    }

    @Test
    fun `a pod link heard before running or after the stop changes nothing`() {
        on(StartPodMode)
        assertTrue(on(PodChanged(PodLink.READY)).isEmpty())
        assertEquals(PodLink.OFF, state.pod)
        on(Prepared)
        on(Stop)
        on(ProjectionEvent.StopDone)
        assertTrue(on(PodChanged(PodLink.READY)).isEmpty())
        assertEquals(Projection(), state)
    }

    @Test
    fun `the headline goes from searching to ready, with the PIN in between and Android Auto first`() {
        running()
        assertEquals("Android Auto is not up yet", Headline.CONNECTING, state.headline)
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        assertEquals(Headline.POD_SEARCHING, state.headline)
        on(PodChanged(PodLink.CONNECTING))
        assertEquals(Headline.POD_SEARCHING, state.headline)
        on(PodChanged(PodLink.PIN_NEEDED))
        assertEquals(Headline.POD_PIN_NEEDED, state.headline)
        on(PodChanged(PodLink.READY))
        assertEquals(Headline.POD_READY, state.headline)
        on(PodChanged(PodLink.DROPPED))
        assertEquals(Headline.POD_LOST, state.headline)
        on(PodChanged(PodLink.SCANNING))
        assertEquals("searching again after a loss is still a loss", Headline.POD_LOST, state.headline)
    }

    @Test
    fun `after a loss the headline stays lost while the pod is searched, connected and handshaken again, until it is ready`() {
        running()
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        on(PodChanged(PodLink.READY))
        for (link in listOf(PodLink.DROPPED, PodLink.SCANNING, PodLink.CONNECTING, PodLink.DROPPED, PodLink.SCANNING)) {
            on(PodChanged(link))
            assertEquals("$link", Headline.POD_LOST, state.headline)
        }
        on(PodChanged(PodLink.READY))
        assertEquals(Headline.POD_READY, state.headline)
        on(PodChanged(PodLink.SCANNING))
        assertEquals("a second loss is a loss again", Headline.POD_LOST, state.headline)
    }

    @Test
    fun `a pod gone with nothing to show is lost in the headline, from the instant it went to its clock, until it is linked again`() {
        fun at(nowMs: Long, event: ProjectionEvent): List<ProjectionEffect> {
            val step = ProjectionMachine.step(state, event, nowMs)
            state = step.state
            return step.effects
        }
        running()
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        at(1_000L, PodChanged(PodLink.READY))
        at(5_000L, PodChanged(PodLink.READY, onClock = true))
        assertTrue(state.podOnClock)
        assertTrue(state.podAtRest)
        assertEquals(Headline.POD_READY, state.headline)
        for ((nowMs, link) in listOf(9_000L to PodLink.SCANNING, 20_000L to PodLink.CONNECTING, 21_000L to PodLink.SCANNING)) {
            assertTrue(at(nowMs, PodChanged(link, goneAtRest = true)).isEmpty())
            assertEquals("$link", Headline.POD_LOST, state.headline)
            assertEquals("$link", 5_000L, state.podLostAtMs)
            assertTrue("$link", state.podAtRest)
            assertFalse("$link", state.podOnClock || state.podLinked)
        }
        at(30_000L, PodChanged(PodLink.READY))
        assertEquals(Headline.POD_READY, state.headline)
        assertTrue(state.podLinked)
        assertFalse(state.podAtRest)
        assertEquals(null, state.podLostAtMs)
    }

    @Test
    fun `the time with no link runs from the end of the last one of either kind, and a quiet link on the clock ends it`() {
        fun at(nowMs: Long, event: PodChanged) {
            val step = ProjectionMachine.step(state, event, nowMs)
            state = step.state
            assertTrue(step.effects.isEmpty())
        }
        val clock = PodChanged(PodLink.READY, onClock = true)
        running()
        at(500L, PodChanged(PodLink.CONNECTING))
        assertEquals("there was none yet", null, state.podUnlinkedAtMs)
        assertFalse(state.podConnected)
        at(1_000L, PodChanged(PodLink.READY))
        assertEquals(null, state.podUnlinkedAtMs)
        assertTrue(state.podConnected)
        at(5_000L, clock)
        assertEquals(5_000L, state.podUnlinkedAtMs)
        assertFalse("its clock with no link", state.podConnected)
        at(8_000L, clock.copy(quietLink = true))
        assertEquals(null, state.podUnlinkedAtMs)
        assertTrue(state.podConnected)
        assertTrue("for the screen and the trips it is on its clock all along", state.podOnClock && !state.podLinked)
        assertEquals(5_000L, state.podLostAtMs)
        at(60_000L, clock)
        assertEquals("the quiet link is over", 60_000L, state.podUnlinkedAtMs)
        for ((i, link) in listOf(PodLink.SCANNING, PodLink.CONNECTING, PodLink.SCANNING, PodLink.BLUETOOTH_OFF).withIndex()) {
            at(70_000L + i * 1_000L, PodChanged(link, goneAtRest = true))
            assertEquals("$link: the same absence", 60_000L, state.podUnlinkedAtMs)
            assertFalse("$link", state.podConnected)
        }
        at(95_000L, PodChanged(PodLink.READY))
        assertEquals(null, state.podUnlinkedAtMs)
        at(99_000L, PodChanged(PodLink.DROPPED))
        assertEquals("a link lost with something to show counts too", 99_000L, state.podUnlinkedAtMs)
        assertEquals(99_000L, state.podLostAtMs)
    }

    @Test
    fun `a route that begins with the quiet link up makes the pod a linked one, on the same link`() {
        running()
        on(PodChanged(PodLink.READY))
        on(PodChanged(PodLink.READY, onClock = true))
        on(PodChanged(PodLink.READY, onClock = true, quietLink = true))
        assertTrue(state.podOnClock && state.podConnected)
        assertFalse(state.podLinked)
        on(PodChanged(PodLink.READY))
        assertTrue(state.podLinked && state.podConnected)
        assertFalse(state.podOnClock || state.podIdle)
    }

    @Test
    fun `a route that begins with the pod gone makes it a lost one, though the link told is the same`() {
        running()
        on(PodChanged(PodLink.READY, onClock = true))
        on(PodChanged(PodLink.SCANNING, goneAtRest = true))
        assertTrue(state.podAtRest && state.podIdle)
        on(PodChanged(PodLink.SCANNING))
        assertFalse(state.podGoneAtRest || state.podGoneFromClock)
        assertFalse(state.podAtRest || state.podIdle)
        assertEquals(PodLink.SCANNING, state.pod)
        on(PodChanged(PodLink.SCANNING, goneAtRest = true))
        assertTrue("the route over with the pod not back: nothing to show", state.podIdle)
        assertFalse("but it did not go from its clock", state.podAtRest)
    }

    @Test
    fun `a pod lost with something to show that is over since is not one at rest, whatever its link goes through, until it is on its clock`() {
        running()
        on(PodChanged(PodLink.READY))
        on(PodChanged(PodLink.DROPPED))
        assertFalse(state.podIdle)
        for (link in listOf(PodLink.DROPPED, PodLink.SCANNING, PodLink.CONNECTING, PodLink.SCANNING, PodLink.BLUETOOTH_OFF, PodLink.SCANNING)) {
            on(PodChanged(link, goneAtRest = true))
            assertTrue("$link", state.podGoneAtRest && state.podIdle)
            assertFalse("$link", state.podGoneFromClock || state.podAtRest)
        }
        on(PodChanged(PodLink.READY))
        assertFalse("linked", state.podIdle || state.podAtRest)
        on(PodChanged(PodLink.READY, onClock = true))
        assertTrue(state.podIdle && state.podAtRest)
        for (link in listOf(PodLink.BLUETOOTH_OFF, PodLink.SCANNING, PodLink.CONNECTING)) {
            on(PodChanged(link, goneAtRest = true))
            assertTrue("$link", state.podGoneFromClock && state.podAtRest && state.podIdle)
        }
        on(PodChanged(PodLink.READY))
        assertFalse("and nothing of that is left once it is linked", state.podGoneAtRest || state.podGoneFromClock)
    }

    @Test
    fun `a pod that was ready and asks for a PIN or gave up says that, not lost`() {
        running()
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        on(PodChanged(PodLink.READY))
        on(PodChanged(PodLink.SCANNING))
        on(PodChanged(PodLink.PIN_NEEDED))
        assertEquals(Headline.POD_PIN_NEEDED, state.headline)
        on(PodChanged(PodLink.GAVE_UP, PodFailure.NOT_FOUND))
        assertEquals(Headline.POD_GAVE_UP, state.headline)
    }

    @Test
    fun `a link that never was ready and searches is searching, not lost`() {
        running()
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        on(PodChanged(PodLink.SCANNING))
        assertEquals(Headline.POD_SEARCHING, state.headline)
    }

    @Test
    fun `a loss with Android Auto down says connecting, as before`() {
        running()
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        on(PodChanged(PodLink.READY))
        on(AndroidAutoChanged(AaLinkState.DROPPED))
        on(PodChanged(PodLink.SCANNING))
        assertEquals(Headline.CONNECTING, state.headline)
    }

    @Test
    fun `a link that never was ready and dropped is still searching, not lost`() {
        running()
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        on(PodChanged(PodLink.DROPPED))
        assertEquals(Headline.POD_SEARCHING, state.headline)
    }

    @Test
    fun `a session that gave up says so, with why, and the headline is its own whatever Android Auto does`() {
        running()
        on(PodChanged(PodLink.GAVE_UP, PodFailure.PIN_TIMEOUT))
        assertEquals(PodLink.GAVE_UP, state.pod)
        assertEquals(PodFailure.PIN_TIMEOUT, state.podFailure)
        assertEquals("Android Auto is not up and it is still the pod's to say", Headline.POD_GAVE_UP, state.headline)
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        assertEquals(Headline.POD_GAVE_UP, state.headline)
        assertFalse("nothing tries again by itself", state.streaming)
        on(PodChanged(PodLink.GAVE_UP, PodFailure.NOT_FOUND))
        assertEquals("another reason is another state", PodFailure.NOT_FOUND, state.podFailure)
    }

    @Test
    fun `the reason is kept only while the session is given up, and a gave-up link with none says the plain line`() {
        running()
        on(PodChanged(PodLink.GAVE_UP))
        assertEquals(null, state.podFailure)
        on(PodChanged(PodLink.SCANNING, PodFailure.NOT_FOUND))
        assertEquals(null, state.podFailure)
        assertEquals(Headline.CONNECTING, state.headline)
    }

    @Test
    fun `a stop after the pod gave up is clean, and Ligar again starts the session over`() {
        running()
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        on(PodChanged(PodLink.GAVE_UP, PodFailure.PIN_REFUSED))
        assertEquals(listOf(StopAndroidAuto, StopPod, ProjectionEffect.Release, ProjectionEffect.FinishStop), on(Stop))
        on(ProjectionEvent.StopDone)
        assertEquals(Projection(), state)
        assertEquals(listOf(ProjectionEffect.Prepare), on(StartPodMode))
        assertEquals(listOf(StartAndroidAuto, StartPod), on(Prepared))
        assertEquals(PodLink.SCANNING, state.pod)
        assertEquals(null, state.podFailure)
        assertEquals(Headline.CONNECTING, state.headline)
    }

    @Test
    fun `the PIN is the rider's to type even before Android Auto is up`() {
        running()
        on(PodChanged(PodLink.PIN_NEEDED))
        assertEquals(Headline.POD_PIN_NEEDED, state.headline)
    }

    @Test
    fun `a ready pod with Android Auto not up says connecting, and Android Auto's own troubles lead`() {
        running()
        on(PodChanged(PodLink.READY))
        assertEquals(Headline.CONNECTING, state.headline)
        on(AndroidAutoChanged(AaLinkState.SERVER_OFF))
        assertEquals(Headline.ANDROID_AUTO_SERVER_OFF, state.headline)
        on(AndroidAutoChanged(AaLinkState.UNRESPONSIVE))
        assertEquals(Headline.ANDROID_AUTO_UNRESPONSIVE, state.headline)
    }

    @Test
    fun `a session with no picture is no alarm in the pod mode, and the Wi-Fi radio is no alarm either`() {
        running()
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        on(PodChanged(PodLink.READY))
        on(AndroidAutoVideo(silent = true))
        assertTrue(state.aaNoVideo)
        assertFalse(state.noVideoAlarm)
        assertEquals(Headline.POD_READY, state.headline)
        on(WifiRadio(on = false))
        assertTrue(state.wifiOff)
        assertFalse(state.wifiOffAlarm)
        assertEquals(Headline.POD_READY, state.headline)
    }

    @Test
    fun `the no-picture alarm holds for a dash that is black and is still the dash's alone`() {
        // The same facts in the dash mode raise the alarm (ProjectionMachineNoVideoTest); the pod mode's flag is what silences it.
        val dashBlack = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE, dash = DashLink.READY, aaNoVideo = true)
        assertTrue(dashBlack.noVideoAlarm)
        assertFalse(dashBlack.copy(podMode = true).noVideoAlarm)
        val radioOff = Projection(phase = Phase.RUNNING, wifiOff = true, wifiOffLasted = true)
        assertTrue(radioOff.wifiOffAlarm)
        assertFalse(radioOff.copy(podMode = true).wifiOffAlarm)
    }

    @Test
    fun `the stop lets the pod go and has no dash or video to stop`() {
        running()
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        on(PodChanged(PodLink.READY))
        assertEquals(listOf(StopAndroidAuto, StopPod, ProjectionEffect.Release, ProjectionEffect.FinishStop), on(Stop))
        assertTrue(state.stopping)
        assertFalse(state.podMode)
    }

    @Test
    fun `a stop while preparing only releases`() {
        on(StartPodMode)
        assertEquals(listOf(ProjectionEffect.Release, ProjectionEffect.FinishStop), on(Stop))
    }

    @Test
    fun `the stop of the dash mode is as it always was, with no pod effect`() {
        on(Start)
        on(Prepared)
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        on(DashChanged(DashLink.READY))
        assertEquals(listOf(StopVideo, StopAndroidAuto, StopDash, ProjectionEffect.Release, ProjectionEffect.FinishStop), on(Stop))
    }

    @Test
    fun `a start while running keeps the mode it began with`() {
        running()
        assertTrue(on(StartPodMode).isEmpty())
        assertTrue(on(Start).isEmpty())
        assertTrue(state.podMode)
    }
}
