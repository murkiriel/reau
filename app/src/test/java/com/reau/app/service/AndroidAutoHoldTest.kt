package com.reau.app.service

import com.reau.app.aa.AaLinkState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android Auto waits for Android's window about the dash's Wi-Fi ([AndroidAutoHold]): started at the same moment, its screens covered the window and the
 * projection sat on "connecting" for two minutes. Every way the window can be over must start it; a dash already approved sees nothing of this.
 */
class AndroidAutoHoldTest {
    private val start = ProjectionEffect.StartAndroidAuto
    private val cancel = ProjectionEffect.CancelAndroidAutoHold

    private fun after(vararg events: ProjectionEvent, from: Projection = Projection()): Step =
        events.fold(Step(from, emptyList())) { step, event -> ProjectionMachine.step(step.state, event) }

    private fun held(): Projection = after(ProjectionEvent.Start, ProjectionEvent.FirstApprovalAhead, ProjectionEvent.Prepared).state

    @Test
    fun `with a window of Android's ahead only the dash is started, and the wait is limited`() {
        val step = after(ProjectionEvent.Start, ProjectionEvent.FirstApprovalAhead, ProjectionEvent.Prepared)

        assertEquals(listOf(ProjectionEffect.StartDash, ProjectionEffect.StartAndroidAutoHold(AndroidAutoHold.LIMIT_MS)), step.effects)
        assertTrue(step.state.aaHeld)
        // The window is up for as long as the request is: a shorter wait would have Android Auto cover it again.
        assertTrue(AndroidAutoHold.LIMIT_MS > com.reau.app.dash.DashJoin.FIRST_APPROVAL_TIMEOUT_MS)
        assertEquals(125_000L, AndroidAutoHold.LIMIT_MS)
    }

    @Test
    fun `a dash already approved starts both as before, in the same order`() {
        val step = after(ProjectionEvent.Start, ProjectionEvent.Prepared)

        assertEquals(listOf(start, ProjectionEffect.StartDash), step.effects)
        assertFalse(step.state.aaHeld)
    }

    @Test
    fun `the window being up keeps Android Auto held, whatever is said meanwhile`() {
        val meanwhile = listOf(
            ProjectionEvent.DashFirstJoin(true), ProjectionEvent.DashChanged(DashLink.CONNECTING), ProjectionEvent.WifiRadio(true),
            ProjectionEvent.DashSighted, ProjectionEvent.NetworkServer(false), ProjectionEvent.DashAskSpent(false),
        )
        for (event in meanwhile) {
            val step = ProjectionMachine.step(held(), event)
            assertTrue("$event", step.state.aaHeld)
            assertFalse("$event", start in step.effects)
        }
    }

    @Test
    fun `a window that only comes later has the whole wait, counted from there, and only once`() {
        val anew = ProjectionEffect.StartAndroidAutoHold(AndroidAutoHold.LIMIT_MS)
        val looking = after(ProjectionEvent.DashFirstJoin(false, later = true), ProjectionEvent.DashChanged(DashLink.DROPPED), from = held())
        assertFalse("with no window yet the wait goes on from the switch-on", anew in looking.effects)

        val stillLooking = ProjectionMachine.step(looking.state, ProjectionEvent.DashFirstJoin(false, later = true))
        assertFalse("nor at each try that finds none: it would never end", anew in stillLooking.effects)

        val up = ProjectionMachine.step(looking.state, ProjectionEvent.DashFirstJoin(true))
        assertEquals(listOf(anew), up.effects)
        assertTrue(up.state.aaHeld)
        assertEquals("said again, it is the same window", emptyList<ProjectionEffect>(), ProjectionMachine.step(up.state, ProjectionEvent.DashFirstJoin(true)).effects)

        val running = after(ProjectionEvent.Start, ProjectionEvent.Prepared).state
        assertEquals("Android Auto not held: nothing to wait for", emptyList<ProjectionEffect>(), ProjectionMachine.step(running, ProjectionEvent.DashFirstJoin(true)).effects)
        assertEquals("nothing running", emptyList<ProjectionEffect>(), ProjectionMachine.step(Projection(), ProjectionEvent.DashFirstJoin(true)).effects)
    }

    private fun released(event: ProjectionEvent) {
        val step = ProjectionMachine.step(held(), event)

        assertFalse("$event", step.state.aaHeld)
        assertEquals("$event: the wait is called off and Android Auto starts first", listOf(cancel, start), step.effects.take(2))
        assertEquals("$event: once", 1, step.effects.count { it == start })
        val again = ProjectionMachine.step(step.state, ProjectionEvent.AndroidAutoHoldOver)
        assertFalse("$event: not started again by the wait", start in again.effects)
    }

    @Test
    fun `the Wi-Fi joined, or nothing to ask, starts Android Auto`() = released(ProjectionEvent.DashFirstJoin(false))

    @Test
    fun `the request refused or the window closed starts Android Auto`() = released(ProjectionEvent.DashChanged(DashLink.DROPPED))

    @Test
    fun `a name to be typed starts Android Auto`() = released(ProjectionEvent.DashChanged(DashLink.NAME_NEEDED))

    @Test
    fun `the dash's port taken starts Android Auto`() = released(ProjectionEvent.DashChanged(DashLink.TAKEN))

    @Test
    fun `the dash ready starts Android Auto before the video`() {
        released(ProjectionEvent.DashChanged(DashLink.READY))
        assertEquals(listOf(cancel, start, ProjectionEffect.StartVideo), ProjectionMachine.step(held(), ProjectionEvent.DashChanged(DashLink.READY)).effects)
    }

    @Test
    fun `the phone's Wi-Fi off, with the window still to come, holds`() {
        var state = held()
        for (event in listOf(ProjectionEvent.WifiRadio(false), ProjectionEvent.DashFirstJoin(false, later = true), ProjectionEvent.DashChanged(DashLink.DROPPED))) {
            val step = ProjectionMachine.step(state, event)
            assertTrue("$event", step.state.aaHeld)
            assertFalse("$event", start in step.effects)
            state = step.state
        }
    }

    @Test
    fun `tries that ask nothing keep Android Auto held until the window is asked, and its refusal starts it`() {
        var state = held()
        repeat(3) {
            state = after(
                ProjectionEvent.DashFirstJoin(false, later = true), ProjectionEvent.DashChanged(DashLink.DROPPED), ProjectionEvent.DashRetryDue,
                from = state,
            ).state
            assertTrue(state.aaHeld)
        }
        val asking = after(ProjectionEvent.DashFirstJoin(true), from = state).state
        assertTrue(asking.aaHeld)

        val refused = ProjectionMachine.step(asking, ProjectionEvent.DashChanged(DashLink.DROPPED))

        assertFalse(refused.state.aaHeld)
        assertEquals(listOf(cancel, start), refused.effects.take(2))
    }

    @Test
    fun `while the window is still to come, the other ends of the wait still count`() {
        val waiting = after(ProjectionEvent.DashFirstJoin(false, later = true), ProjectionEvent.DashChanged(DashLink.DROPPED), from = held()).state
        val ends = listOf(
            ProjectionEvent.AndroidAutoHoldOver, ProjectionEvent.NetworkServer(true), ProjectionEvent.BikeNetworkAvailable,
            ProjectionEvent.DashChanged(DashLink.READY), ProjectionEvent.DashChanged(DashLink.TAKEN), ProjectionEvent.DashChanged(DashLink.NAME_NEEDED),
            // Nothing left that REau asks for, or the dash approved meanwhile.
            ProjectionEvent.DashFirstJoin(false),
        )
        for (event in ends) {
            val step = ProjectionMachine.step(waiting, event)
            assertFalse("$event", step.state.aaHeld)
            assertFalse("$event", step.state.aaWindowLater)
            assertEquals("$event", 1, step.effects.count { it == start })
        }
    }

    @Test
    fun `not held, a window still to come changes nothing at all`() {
        val running = after(ProjectionEvent.Start, ProjectionEvent.Prepared).state
        for (from in listOf(running, after(ProjectionEvent.DashChanged(DashLink.DROPPED), from = running).state, after(ProjectionEvent.AndroidAutoHoldOver, from = held()).state)) {
            assertEquals(
                ProjectionMachine.step(from, ProjectionEvent.DashFirstJoin(false)),
                ProjectionMachine.step(from, ProjectionEvent.DashFirstJoin(false, later = true)),
            )
        }
    }

    @Test
    fun `a try held back for a quiet dash starts Android Auto`() = released(ProjectionEvent.DashHeld)

    @Test
    fun `the dash's network up starts Android Auto`() = released(ProjectionEvent.BikeNetworkAvailable)

    @Test
    fun `the network server switched on starts Android Auto`() = released(ProjectionEvent.NetworkServer(true))

    @Test
    fun `the limit starts Android Auto with the window still unanswered`() = released(ProjectionEvent.AndroidAutoHoldOver)

    @Test
    fun `switched off while held, Android Auto never started is not stopped and the wait is called off`() {
        val step = ProjectionMachine.step(held(), ProjectionEvent.Stop)

        assertFalse(ProjectionEffect.StopAndroidAuto in step.effects)
        assertTrue(cancel in step.effects)
        assertFalse(start in step.effects)
        assertFalse(step.state.aaHeld)
        assertEquals(ProjectionEffect.FinishStop, step.effects.last())
    }

    @Test
    fun `switched off and on again holds and releases as the first time`() {
        val off = after(ProjectionEvent.Stop, ProjectionEvent.StopDone, from = held()).state
        val on = after(ProjectionEvent.Start, ProjectionEvent.FirstApprovalAhead, ProjectionEvent.Prepared, from = off)

        assertTrue(on.state.aaHeld)
        assertTrue(start in ProjectionMachine.step(on.state, ProjectionEvent.DashFirstJoin(false)).effects)
    }

    @Test
    fun `the card mode, the pod mode and the network server hold nothing`() {
        val card = after(ProjectionEvent.StartCard, ProjectionEvent.FirstApprovalAhead, ProjectionEvent.Prepared)
        assertEquals(listOf(ProjectionEffect.StartDash, start), card.effects)
        assertFalse(card.state.aaHeld)

        val pod = after(ProjectionEvent.StartPodMode, ProjectionEvent.FirstApprovalAhead, ProjectionEvent.Prepared)
        assertEquals(listOf(start, ProjectionEffect.StartPod), pod.effects)
        assertFalse(pod.state.aaHeld)

        val server = after(ProjectionEvent.Start, ProjectionEvent.NetworkServer(true), ProjectionEvent.FirstApprovalAhead, ProjectionEvent.Prepared)
        assertEquals(listOf(start), server.effects)
        assertFalse(server.state.aaHeld)
    }

    @Test
    fun `said of a projection that is not being prepared it does nothing`() {
        assertEquals(Projection(), ProjectionMachine.step(Projection(), ProjectionEvent.FirstApprovalAhead).state)
        val running = after(ProjectionEvent.Start, ProjectionEvent.Prepared).state
        assertFalse(ProjectionMachine.step(running, ProjectionEvent.FirstApprovalAhead).state.aaHeld)
    }

    @Test
    fun `while held the screen says that Android may ask`() {
        val asking = ProjectionMachine.step(held(), ProjectionEvent.DashFirstJoin(true)).state

        assertEquals(AaLinkState.CONNECTING, asking.androidAuto)
        assertEquals(Headline.DASH_JOIN_ASK, asking.headline)
    }

    // ── the controller: the look at the sides, the wait and its calling off ──────────────────────────────────────

    private class Ports(private val mayAsk: Boolean) : ProjectionController.Ports {
        val calls = mutableListOf<String>()
        val waits = mutableListOf<Pair<Long, () -> Unit>>()
        var calledOff = 0
        override fun prepare(): String? = null
        override fun release() = Unit
        override fun startAndroidAuto() { calls += "startAndroidAuto" }
        override fun stopAndroidAuto() { calls += "stopAndroidAuto" }
        override fun startDash() { calls += "startDash" }
        override fun stopDash() = Unit
        override fun startVideo() = Unit
        override fun stopVideo() = Unit
        override fun dashMayAsk() = mayAsk
        override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
            waits += delayMs to action
            return { calledOff++ }
        }
    }

    @Test
    fun `the controller holds Android Auto when the sides say a window may come, and the limit starts it`() {
        val ports = Ports(mayAsk = true)
        val controller = ProjectionController(ports)
        controller.submit(ProjectionEvent.Start)
        assertEquals(listOf("startDash"), ports.calls)
        assertEquals(listOf(AndroidAutoHold.LIMIT_MS), ports.waits.map { it.first })

        ports.waits.single().second()

        assertEquals(listOf("startDash", "startAndroidAuto"), ports.calls)
    }

    @Test
    fun `a wait called off that runs all the same starts nothing in the next switch-on`() {
        val ports = Ports(mayAsk = true)
        val controller = ProjectionController(ports)
        controller.submit(ProjectionEvent.Start)
        controller.submit(ProjectionEvent.Stop)
        assertEquals(1, ports.calledOff)
        controller.submit(ProjectionEvent.Start)
        ports.calls.clear()

        ports.waits.first().second()

        assertEquals("the old wait is not the new one's", emptyList<String>(), ports.calls)
        assertTrue(controller.state.aaHeld)
    }

    @Test
    fun `the Wi-Fi joined calls the wait off, and the wait running late starts nothing twice`() {
        val ports = Ports(mayAsk = true)
        val controller = ProjectionController(ports)
        controller.submit(ProjectionEvent.Start)
        controller.submit(ProjectionEvent.DashFirstJoin(false))
        assertEquals(1, ports.calledOff)

        ports.waits.first().second()

        assertEquals(listOf("startDash", "startAndroidAuto"), ports.calls)
    }

    @Test
    fun `with no window to come the controller does what it always did, with no wait`() {
        val ports = Ports(mayAsk = false)
        ProjectionController(ports).submit(ProjectionEvent.Start)

        assertEquals(listOf("startAndroidAuto", "startDash"), ports.calls)
        assertTrue(ports.waits.isEmpty())
    }

    @Test
    fun `a look at the sides that fails holds nothing`() {
        val ports = object : ProjectionController.Ports by Ports(mayAsk = false) {
            var started = false
            override fun startAndroidAuto() { started = true }
            override fun dashMayAsk(): Boolean = error("no key store")
        }
        ProjectionController(ports).submit(ProjectionEvent.Start)

        assertTrue(ports.started)
    }

    @Test
    fun `the service and the live sides hand the question to the Wi-Fi link`() {
        val src = "src/main/java/com/reau/app/service/"
        assertTrue(java.io.File(src + "ProjectionService.kt").readText().contains("override fun dashMayAsk(): Boolean = sides?.dashMayAsk() ?: false"))
        val live = java.io.File(src + "LiveSides.kt").readText()
        assertTrue(live.contains("override fun dashMayAsk(): Boolean = setup.card == null && linkUp.mayAsk"))
        assertTrue(live.contains("up.onFirstJoin { report(ProjectionEvent.DashFirstJoin(it, later = up.windowLater)) }"))
        assertTrue(live.contains("up.onAskSpent { report(ProjectionEvent.DashAskSpent(it)) }"))
        // The rider's "Try again" goes the other way: from the screen to the link, and the dash is tried at once.
        assertTrue(live.contains("private val askAgainListener: () -> Unit = { if (linkUp.askAgain()) report(ProjectionEvent.DashSighted) }"))
        assertTrue(live.contains("com.reau.app.dash.DashAskAgain.listener = askAgainListener"))
        assertTrue(live.contains("com.reau.app.dash.DashAskAgain.release(askAgainListener)"))
        assertTrue(live.contains("up.onNameUnseen { report(ProjectionEvent.DashNameUnseen(it)) }"))
    }
}
