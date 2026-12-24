package com.reau.app.service

import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.ui.MainLook
import com.reau.app.ui.ScreenText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The phone's Wi-Fi radio off: the rule that says so to the rider (pure), the events that raise and clear it, and the dash being tried at once when the
 * radio comes on. Before it the projection stayed on "looking for the dash" for ever, with no word of why.
 */
class ProjectionMachineWifiOffTest {
    private val wait = ProjectionEffect.StartWifiOffWait(ProjectionMachine.WIFI_OFF_WAIT_MS)

    private fun running(dash: DashLink, wifiOff: Boolean = true) = Projection(
        phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE, dash = dash, wifiOff = wifiOff, wifiOffLasted = wifiOff,
    )

    // ── the rule ───────────────────────────────────────────────────────────

    @Test
    fun `with the radio off and the dash not ready the headline asks for the Wi-Fi`() {
        for (dash in listOf(DashLink.CONNECTING, DashLink.DROPPED, DashLink.OFF)) {
            assertEquals(dash.name, Headline.WIFI_OFF, running(dash).headline)
            assertTrue(dash.name, running(dash).wifiOffAlarm)
        }
    }

    @Test
    fun `with the radio on nothing changes`() {
        assertEquals(Headline.DASH_SEARCHING, running(DashLink.DROPPED, wifiOff = false).headline)
        assertEquals(Headline.CONNECTING, running(DashLink.CONNECTING, wifiOff = false).headline)
        assertFalse(running(DashLink.DROPPED, wifiOff = false).wifiOffAlarm)
    }

    @Test
    fun `a ready dash is no reason to ask for the Wi-Fi, the drop that follows is`() {
        assertEquals(Headline.STREAMING, running(DashLink.READY).headline)
        assertFalse(running(DashLink.READY).wifiOffAlarm)
        assertEquals(Headline.WIFI_OFF, running(DashLink.DROPPED).copy(dashWasReady = true).headline)
    }

    @Test
    fun `the radio off is the answer to a lost dash, not the dash lost`() {
        val lost = running(DashLink.DROPPED).copy(dashWasReady = true)
        assertEquals(Headline.WIFI_OFF, lost.headline)
        assertEquals(Headline.DASH_LOST, lost.copy(wifiOff = false, wifiOffLasted = false).headline)
    }

    @Test
    fun `the network server does not look for the dash, so the radio is none of its business`() {
        assertEquals(Headline.NETWORK_SERVER, running(DashLink.OFF).copy(networkServer = true).headline)
        assertFalse(running(DashLink.OFF).copy(networkServer = true).wifiOffAlarm)
    }

    @Test
    fun `a stopped or preparing projection asks for nothing`() {
        assertEquals(Headline.STOPPED, Projection(wifiOff = true).headline)
        assertFalse(Projection(wifiOff = true).wifiOffAlarm)
        assertEquals(Headline.PREPARING, Projection(phase = Phase.PREPARING, wifiOff = true).headline)
        assertFalse(Projection(phase = Phase.PREPARING, wifiOff = true).wifiOffAlarm)
    }

    @Test
    fun `what Android Auto asks of the rider comes first, and the card mode needs the radio too`() {
        assertEquals(Headline.ANDROID_AUTO_SERVER_OFF, running(DashLink.DROPPED).copy(androidAuto = AaLinkState.SERVER_OFF).headline)
        assertEquals(Headline.WIFI_OFF, running(DashLink.CONNECTING).copy(card = true, androidAuto = AaLinkState.IDLE).headline)
    }

    @Test
    fun `the radio off outranks a dash taken or a network never approved`() {
        assertEquals(Headline.WIFI_OFF, running(DashLink.DROPPED).copy(dashFirstJoin = true).headline)
        assertEquals(Headline.WIFI_OFF, running(DashLink.TAKEN).headline)
    }

    // ── the events ─────────────────────────────────────────────────────────

    @Test
    fun `the radio going off raises the flag of a running projection`() {
        val step = ProjectionMachine.step(running(DashLink.DROPPED, wifiOff = false), ProjectionEvent.WifiRadio(false))
        assertTrue(step.state.wifiOff)
        assertEquals("only the wait before the rider is told", listOf(wait), step.effects)
        assertEquals("not said yet", Headline.DASH_SEARCHING, step.state.headline)
        assertEquals(Headline.WIFI_OFF, ProjectionMachine.step(step.state, ProjectionEvent.WifiOffWaitOver).state.headline)
    }

    @Test
    fun `a projection that is not running does not take the radio`() {
        for (state in listOf(Projection(), Projection(phase = Phase.PREPARING))) {
            assertFalse(ProjectionMachine.step(state, ProjectionEvent.WifiRadio(false)).state.wifiOff)
        }
    }

    @Test
    fun `the radio coming on while a dropped dash waits for its retry cuts the wait and tries the dash now`() {
        val waiting = running(DashLink.DROPPED).copy(dashRetries = 4, dashGoneAtMs = 1_000L)
        val step = ProjectionMachine.step(waiting, ProjectionEvent.WifiRadio(true), nowMs = 90_000L)
        assertEquals(listOf(ProjectionEffect.CancelWifiOffWait, ProjectionEffect.CancelDashRetry, ProjectionEffect.StartDash), step.effects)
        assertEquals(DashLink.CONNECTING, step.state.dash)
        assertFalse(step.state.wifiOff)
        assertEquals("the pace of the waits starts over", 0 to null, step.state.dashRetries to step.state.dashGoneAtMs)
    }

    @Test
    fun `the radio on again with the dash waiting for Android Auto only clears the flag`() {
        val step = ProjectionMachine.step(running(DashLink.OFF), ProjectionEvent.WifiRadio(true))
        assertFalse(step.state.wifiOff)
        assertFalse(step.state.wifiOffLasted)
        assertEquals(listOf(ProjectionEffect.CancelWifiOffWait), step.effects)
    }

    @Test
    fun `a radio that was not known to be off does not cut any wait`() {
        val waiting = running(DashLink.DROPPED, wifiOff = false).copy(dashRetries = 2, dashGoneAtMs = 1_000L)
        val step = ProjectionMachine.step(waiting, ProjectionEvent.WifiRadio(true), nowMs = 5_000L)
        assertEquals(waiting, step.state)
        assertTrue(step.effects.isEmpty())
    }

    @Test
    fun `a ready dash proves the radio is on, whatever the broadcast missed`() {
        val step = ProjectionMachine.step(running(DashLink.CONNECTING), ProjectionEvent.DashChanged(DashLink.READY))
        assertFalse(step.state.wifiOff)
        assertEquals(Headline.STREAMING, step.state.copy(androidAuto = AaLinkState.ACTIVE).headline)
    }

    @Test
    fun `stopping forgets the radio`() {
        val stopped = ProjectionMachine.step(running(DashLink.DROPPED), ProjectionEvent.Stop).state
        assertFalse(stopped.wifiOff)
    }

    // ── the wait before the rider is told ──────────────────────────────────

    private fun after(state: Projection, event: ProjectionEvent) = ProjectionMachine.step(state, event)

    @Test
    fun `a radio back before the wait is over is told to nobody, and the dash is tried at once all the same`() {
        val off = after(running(DashLink.DROPPED, wifiOff = false), ProjectionEvent.WifiRadio(false))
        assertTrue(off.state.wifiOff)
        assertTrue(StateAlerts.between(running(DashLink.DROPPED, wifiOff = false), off.state).isEmpty())
        assertTrue("the screen's card does not wait", MainLook.Warning.WIFI_OFF in MainLook.warnings(off.state, com.reau.app.ui.BatteryUi(), wifiRadioOff = true))
        val on = after(off.state, ProjectionEvent.WifiRadio(true))
        assertEquals(DashLink.CONNECTING, on.state.dash)
        assertTrue(ProjectionEffect.StartDash in on.effects)
        assertTrue(ProjectionEffect.CancelWifiOffWait in on.effects)
        assertTrue(StateAlerts.between(off.state, on.state).isEmpty())
    }

    @Test
    fun `a radio still off when the wait is over is told once, and its coming back takes the notice away`() {
        val off = after(running(DashLink.DROPPED, wifiOff = false), ProjectionEvent.WifiRadio(false)).state
        val told = after(off, ProjectionEvent.WifiOffWaitOver).state
        assertEquals(listOf(StateAlerts.Alert.WIFI_OFF_SHOW), StateAlerts.between(off, told))
        val again = after(told, ProjectionEvent.WifiRadio(false))
        assertTrue("off said again neither restarts the wait nor takes the notice back", again.effects.isEmpty() && again.state.wifiOffAlarm)
        val on = after(told, ProjectionEvent.WifiRadio(true)).state
        assertEquals(listOf(StateAlerts.Alert.WIFI_OFF_CLEAR), StateAlerts.between(told, on))
        assertFalse(on.wifiOffLasted)
    }

    @Test
    fun `off and on again and again counts from zero each time`() {
        var state = running(DashLink.DROPPED, wifiOff = false)
        repeat(3) {
            val off = after(state, ProjectionEvent.WifiRadio(false))
            assertEquals(listOf(wait), off.effects)
            assertFalse(off.state.wifiOffAlarm)
            val on = after(off.state, ProjectionEvent.WifiRadio(true))
            assertTrue(ProjectionEffect.CancelWifiOffWait in on.effects)
            state = on.state.copy(dash = DashLink.DROPPED)
        }
    }

    @Test
    fun `switching REau off during the wait drops it, and FinishStop stays last`() {
        val off = after(running(DashLink.DROPPED, wifiOff = false), ProjectionEvent.WifiRadio(false)).state
        val stopped = after(off, ProjectionEvent.Stop)
        assertEquals(ProjectionEffect.CancelWifiOffWait, stopped.effects.first())
        assertEquals(ProjectionEffect.FinishStop, stopped.effects.last())
        assertFalse(after(stopped.state, ProjectionEvent.WifiOffWaitOver).state.wifiOffLasted)
    }

    @Test
    fun `a dash ready during the wait drops it`() {
        val off = after(running(DashLink.CONNECTING, wifiOff = false), ProjectionEvent.WifiRadio(false)).state
        val ready = after(off, ProjectionEvent.DashChanged(DashLink.READY))
        assertTrue(ProjectionEffect.CancelWifiOffWait in ready.effects)
        assertFalse(after(ready.state, ProjectionEvent.WifiOffWaitOver).state.wifiOffLasted)
    }

    @Test
    fun `the network server and the pod mode are still told nothing when the wait is over`() {
        val server = after(running(DashLink.OFF, wifiOff = false).copy(networkServer = true), ProjectionEvent.WifiRadio(false)).state
        assertFalse(after(server, ProjectionEvent.WifiOffWaitOver).state.wifiOffAlarm)
        val pod = after(running(DashLink.OFF, wifiOff = false).copy(podMode = true), ProjectionEvent.WifiRadio(false))
        assertTrue("the pod mode never waits", pod.effects.isEmpty())
        assertFalse(after(pod.state, ProjectionEvent.WifiOffWaitOver).state.wifiOffAlarm)
    }

    // ── the wait carried out ───────────────────────────────────────────────

    private class Timers : ProjectionController.Ports {
        /** Each thing asked for: how long, what, and whether it was called off. */
        val asked = ArrayList<Pair<Long, () -> Unit>>()
        val calledOff = ArrayList<Int>()
        override fun prepare(): String? = null
        override fun release() = Unit
        override fun startAndroidAuto() = Unit
        override fun stopAndroidAuto() = Unit
        override fun startDash() = Unit
        override fun stopDash() = Unit
        override fun startVideo() = Unit
        override fun stopVideo() = Unit
        override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
            val number = asked.size
            asked += delayMs to action
            return { calledOff += number }
        }
    }

    @Test
    fun `the wait is asked of the timer, and one that was called off and runs late says nothing`() {
        val timers = Timers()
        val controller = ProjectionController(timers)
        controller.submit(ProjectionEvent.Start)
        controller.submit(ProjectionEvent.WifiRadio(false))
        assertEquals(listOf(ProjectionMachine.WIFI_OFF_WAIT_MS), timers.asked.map { it.first })
        controller.submit(ProjectionEvent.WifiRadio(true))
        assertEquals(listOf(0), timers.calledOff)
        controller.submit(ProjectionEvent.WifiRadio(false))
        timers.asked[0].second()
        assertFalse("the first wait is not the second one's", controller.state.wifiOffAlarm)
        timers.asked[1].second()
        assertTrue(controller.state.wifiOffAlarm)
    }

    @Test
    fun `switching off calls the wait off at the timer`() {
        val timers = Timers()
        val controller = ProjectionController(timers)
        controller.submit(ProjectionEvent.Start)
        controller.submit(ProjectionEvent.WifiRadio(false))
        controller.submit(ProjectionEvent.Stop)
        assertEquals(listOf(0), timers.calledOff)
        controller.submit(ProjectionEvent.Start)
        controller.submit(ProjectionEvent.WifiRadio(false))
        timers.asked[0].second()
        assertFalse(controller.state.wifiOffLasted)
    }

    /** A running projection with both waits under way: the retry of a dash that is [link] (the first timer) and the radio's (the second). */
    private fun bothWaiting(timers: Timers, link: DashLink): ProjectionController {
        val controller = ProjectionController(timers)
        controller.submit(ProjectionEvent.Start)
        controller.submit(ProjectionEvent.DashChanged(link))
        controller.submit(ProjectionEvent.WifiRadio(false))
        assertEquals(listOf(ProjectionMachine.dashRetryDelayMs(1), ProjectionMachine.WIFI_OFF_WAIT_MS), timers.asked.map { it.first })
        assertTrue(timers.calledOff.isEmpty())
        return controller
    }

    @Test
    fun `the retry and the radio's wait come due each on its own, in either order`() {
        for (order in listOf(listOf(0, 1), listOf(1, 0))) {
            val timers = Timers()
            val controller = bothWaiting(timers, DashLink.DROPPED)
            order.forEach { timers.asked[it].second() }
            assertEquals("$order", DashLink.CONNECTING, controller.state.dash)
            assertTrue("$order", controller.state.wifiOffAlarm)
            assertTrue("$order", timers.calledOff.isEmpty())
        }
    }

    @Test
    fun `calling the retry off leaves the radio's wait standing`() {
        val timers = Timers()
        val controller = bothWaiting(timers, DashLink.DROPPED)
        controller.submit(ProjectionEvent.DashSighted)
        assertEquals(listOf(0), timers.calledOff)
        timers.asked[1].second()
        assertTrue(controller.state.wifiOffAlarm)
    }

    @Test
    fun `calling the radio's wait off leaves the retry standing`() {
        // A dash taken by another app keeps its retry when the radio comes back: only the radio's wait is dropped.
        val timers = Timers()
        val controller = bothWaiting(timers, DashLink.TAKEN)
        controller.submit(ProjectionEvent.WifiRadio(true))
        assertEquals(listOf(1), timers.calledOff)
        timers.asked[0].second()
        assertEquals(DashLink.CONNECTING, controller.state.dash)
    }

    @Test
    fun `the wait is about five seconds`() {
        assertEquals(5_000L, ProjectionMachine.WIFI_OFF_WAIT_MS)
    }

    // ── what the rider reads and gets ──────────────────────────────────────

    @Test
    fun `the screen, the line under it, the warning card and the notification all say the radio is off`() {
        val state = running(DashLink.DROPPED)
        assertEquals(R.string.headline_wifi_off, ScreenText.headline(Headline.WIFI_OFF))
        assertEquals(R.string.sub_wifi_off, MainLook.sub(state))
        assertEquals(R.string.notif_title_wifi_off to R.string.notif_text_wifi_off, ProjectionNotification.contentFor(Headline.WIFI_OFF))
        assertTrue(MainLook.Warning.WIFI_OFF in MainLook.warnings(state, com.reau.app.ui.BatteryUi()))
        assertFalse(MainLook.Warning.WIFI_OFF in MainLook.warnings(state.copy(wifiOff = false, wifiOffLasted = false), com.reau.app.ui.BatteryUi()))
        assertFalse(MainLook.Warning.WIFI_OFF in MainLook.warnings(running(DashLink.READY), com.reau.app.ui.BatteryUi()))
    }

    @Test
    fun `the warning is the rider's to act on, so it takes the error colour like the others`() {
        assertEquals(ProjectionNotification.colorFor(Headline.DASH_TAKEN), ProjectionNotification.colorFor(Headline.WIFI_OFF))
    }

    @Test
    fun `the button opens Android's Wi-Fi panel`() {
        assertEquals(android.provider.Settings.Panel.ACTION_WIFI, WifiPanel.ACTION)
    }

    // ── the notices a change of state asks for ─────────────────────────────

    @Test
    fun `the notice comes when the alarm rises, goes when it falls and is not repeated while it stays`() {
        val ok = running(DashLink.DROPPED, wifiOff = false)
        val off = running(DashLink.DROPPED)
        assertEquals(listOf(StateAlerts.Alert.WIFI_OFF_SHOW), StateAlerts.between(ok, off))
        assertEquals(listOf(StateAlerts.Alert.WIFI_OFF_CLEAR), StateAlerts.between(off, ok))
        assertTrue(StateAlerts.between(off, off.copy(dashRetries = 3)).isEmpty())
        assertTrue(StateAlerts.between(ok, ok.copy(dashRetries = 3)).isEmpty())
    }

    @Test
    fun `the notice goes with the projection and when the dash is ready`() {
        val off = running(DashLink.DROPPED)
        assertEquals(listOf(StateAlerts.Alert.WIFI_OFF_CLEAR), StateAlerts.between(off, Projection(stopping = true)))
        assertEquals(StateAlerts.Alert.WIFI_OFF_CLEAR, StateAlerts.between(off, off.copy(dash = DashLink.READY)).first())
    }

    @Test
    fun `the dash being back is told when it turns ready in a running projection, once`() {
        val gone = running(DashLink.DROPPED, wifiOff = false)
        val back = gone.copy(dash = DashLink.READY)
        assertEquals(listOf(StateAlerts.Alert.DASH_BACK), StateAlerts.between(gone, back))
        assertTrue("still ready: nothing to tell", StateAlerts.between(back, back.copy(dashRetries = 0)).isEmpty())
        assertEquals(listOf(StateAlerts.Alert.DASH_BACK), StateAlerts.between(running(DashLink.CONNECTING, wifiOff = false), back))
        assertTrue("not in a stopped projection", StateAlerts.between(gone, Projection(dash = DashLink.READY)).isEmpty())
    }
}
