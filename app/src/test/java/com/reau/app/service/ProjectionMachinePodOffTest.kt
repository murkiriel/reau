package com.reau.app.service

import com.reau.app.aa.AaLinkState
import com.reau.app.service.ProjectionEvent.AndroidAutoChanged
import com.reau.app.service.ProjectionEvent.AndroidAutoImageStale
import com.reau.app.service.ProjectionEvent.AndroidAutoRepair
import com.reau.app.service.ProjectionEvent.AndroidAutoVideo
import com.reau.app.service.ProjectionEvent.BikeNetworkAvailable
import com.reau.app.service.ProjectionEvent.DashChanged
import com.reau.app.service.ProjectionEvent.DashFirstJoin
import com.reau.app.service.ProjectionEvent.DashHeld
import com.reau.app.service.ProjectionEvent.DashRetryDue
import com.reau.app.service.ProjectionEvent.DashSighted
import com.reau.app.service.ProjectionEvent.NetworkServer
import com.reau.app.service.ProjectionEvent.PodChanged
import com.reau.app.service.ProjectionEvent.Prepared
import com.reau.app.service.ProjectionEvent.PrepareFailed
import com.reau.app.service.ProjectionEvent.Start
import com.reau.app.service.ProjectionEvent.StartCard
import com.reau.app.service.ProjectionEvent.Stop
import com.reau.app.service.ProjectionEvent.StopDone
import com.reau.app.service.ProjectionEvent.WifiRadio
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * With the pod mode off (every start there ever was), the machine is the one of always: the pod's own events are not heard, no effect or headline of the pod mode ever shows, and the
 * dash mode's start and stop give exactly the effects they gave. A walk through thousands of random events of the old kind, with the pod's events thrown in, holds it.
 */
class ProjectionMachinePodOffTest {
    private val pod = setOf(ProjectionEffect.StartPod, ProjectionEffect.StopPod)
    private val podHeadlines = setOf(Headline.POD_SEARCHING, Headline.POD_BLUETOOTH_OFF, Headline.POD_PIN_NEEDED, Headline.POD_READY, Headline.POD_LOST, Headline.POD_GAVE_UP)

    private fun events(random: Random): ProjectionEvent {
        val links = DashLink.entries
        val aa = AaLinkState.entries
        return when (random.nextInt(22)) {
            0 -> Start
            1 -> StartCard
            2 -> Prepared
            3 -> Stop
            4 -> StopDone
            5 -> PrepareFailed("x")
            6 -> AndroidAutoChanged(aa[random.nextInt(aa.size)])
            7 -> DashChanged(links[random.nextInt(links.size)])
            8 -> DashRetryDue
            9 -> DashHeld
            10 -> BikeNetworkAvailable
            11 -> DashSighted
            12 -> DashFirstJoin(random.nextBoolean())
            13 -> WifiRadio(random.nextBoolean())
            14 -> NetworkServer(random.nextBoolean())
            15 -> AndroidAutoVideo(random.nextBoolean())
            16 -> AndroidAutoImageStale(random.nextBoolean())
            17 -> AndroidAutoRepair(random.nextBoolean())
            else -> PodChanged(PodLink.entries[random.nextInt(PodLink.entries.size)], com.reau.app.pod.PodFailure.entries.getOrNull(random.nextInt(4)))
        }
    }

    @Test
    fun `without the pod mode, no pod effect, no pod headline and no pod state ever shows`() {
        for (seed in 1L..40L) {
            val random = Random(seed)
            var state = Projection()
            var now = 0L
            repeat(400) {
                val event = events(random)
                now += 1_000
                val step = ProjectionMachine.step(state, event, now)
                assertTrue("seed $seed, $event: ${step.effects}", step.effects.none { it in pod })
                state = step.state
                assertFalse(state.podMode)
                assertEquals(PodLink.OFF, state.pod)
                assertFalse(state.podWasReady)
                assertEquals(null, state.podFailure)
                assertTrue("seed $seed: ${state.headline}", state.headline !in podHeadlines)
            }
        }
    }

    @Test
    fun `the pod's own events do not change a state of the old modes at all`() {
        for (seed in 1L..20L) {
            val random = Random(seed)
            var state = Projection()
            repeat(300) {
                val event = events(random)
                state = ProjectionMachine.step(state, event, 0L).state
                for (link in PodLink.entries) {
                    val step = ProjectionMachine.step(state, PodChanged(link))
                    assertEquals(state, step.state)
                    assertTrue(step.effects.isEmpty())
                }
            }
        }
    }

    @Test
    fun `the start and the stop of the dash mode and of the card are the effects they always were`() {
        var step = ProjectionMachine.step(Projection(), Start)
        assertEquals(listOf(ProjectionEffect.Prepare), step.effects)
        step = ProjectionMachine.step(step.state, Prepared)
        assertEquals(listOf(ProjectionEffect.StartAndroidAuto, ProjectionEffect.StartDash), step.effects)
        step = ProjectionMachine.step(step.state, DashChanged(DashLink.READY))
        assertEquals(listOf(ProjectionEffect.StartVideo), step.effects)
        step = ProjectionMachine.step(step.state, Stop)
        assertEquals(
            listOf(ProjectionEffect.StopVideo, ProjectionEffect.StopAndroidAuto, ProjectionEffect.StopDash, ProjectionEffect.Release, ProjectionEffect.FinishStop),
            step.effects,
        )
        var card = ProjectionMachine.step(Projection(), StartCard)
        card = ProjectionMachine.step(card.state, Prepared)
        assertEquals(listOf(ProjectionEffect.StartDash, ProjectionEffect.StartAndroidAuto), card.effects)
        assertFalse(card.state.podMode)
    }
}
