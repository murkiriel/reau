package com.reau.app.ui

import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.pod.PodFailure
import com.reau.app.service.DashLink
import com.reau.app.service.Headline
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import com.reau.app.service.ProjectionNotification
import com.reau.app.service.ScreenKeepPanel
import com.reau.app.service.ScreenLock
import com.reau.app.ui.MainLook.Warning
import com.reau.app.ui.components.StatusKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Tripper Pod mode on the main screen, the notification and the lock screen; and, with the pod mode off, no new word, card or colour anywhere. */
class PodMainLookTest {
    private val fine = BatteryUi()
    private fun pod(link: PodLink, aa: AaLinkState = AaLinkState.ACTIVE, wasReady: Boolean = false) =
        Projection(phase = Phase.RUNNING, androidAuto = aa, podMode = true, pod = link, podWasReady = wasReady)

    @Test
    fun `each pod headline has its words on the screen, its line and its notification`() {
        val expected = mapOf(
            Headline.POD_SEARCHING to Triple(R.string.headline_pod_searching, R.string.sub_pod_searching, R.string.notif_title_pod_searching to R.string.notif_text_pod_searching),
            Headline.POD_BLUETOOTH_OFF to Triple(R.string.headline_pod_bluetooth_off, R.string.sub_pod_bluetooth_off, R.string.notif_title_pod_bluetooth_off to R.string.notif_text_pod_bluetooth_off),
            Headline.POD_PIN_NEEDED to Triple(R.string.headline_pod_pin_needed, R.string.sub_pod_pin_needed, R.string.notif_title_pod_pin_needed to R.string.notif_text_pod_pin_needed),
            Headline.POD_READY to Triple(R.string.headline_pod_ready, R.string.sub_pod_ready, R.string.notif_title_pod_ready to R.string.notif_text_pod_ready),
            Headline.POD_GAVE_UP to Triple(R.string.headline_pod_gave_up, R.string.sub_pod_gave_up, R.string.notif_title_pod_gave_up to R.string.notif_text_pod_gave_up),
            Headline.POD_LOST to Triple(R.string.headline_pod_lost, R.string.sub_pod_lost, R.string.notif_title_pod_lost to R.string.notif_text_pod_lost),
        )
        for ((headline, texts) in expected) {
            assertEquals(headline.name, texts.first, ScreenText.headline(headline))
            assertEquals(headline.name, texts.second, MainLook.sub(podProjectionFor(headline)))
            assertEquals(headline.name, texts.third, ProjectionNotification.contentFor(headline))
        }
    }

    private fun podProjectionFor(headline: Headline): Projection = when (headline) {
        Headline.POD_SEARCHING -> pod(PodLink.SCANNING)
        Headline.POD_BLUETOOTH_OFF -> pod(PodLink.BLUETOOTH_OFF)
        Headline.POD_PIN_NEEDED -> pod(PodLink.PIN_NEEDED)
        Headline.POD_READY -> pod(PodLink.READY)
        Headline.POD_GAVE_UP -> pod(PodLink.GAVE_UP)
        else -> pod(PodLink.DROPPED, wasReady = true)
    }

    @Test
    fun `the network server's badge is drawn in every mode but the card's, the pod's included`() {
        for (phase in Phase.entries) {
            for (card in listOf(false, true)) {
                for (podMode in listOf(false, true)) {
                    val p = Projection(phase = phase, card = card, podMode = podMode)
                    assertEquals("$phase card=$card pod=$podMode", !card, PodLook.serverBadgeShown(p))
                }
            }
        }
        // Running in the pod mode: the badge is there, and it opens the server's screen.
        assertTrue(PodLook.serverBadgeShown(Projection(phase = Phase.RUNNING, podMode = true)))
        assertTrue(PodLook.serverBadgeShown(Projection(phase = Phase.STOPPED)))
        // The card mode has none.
        assertFalse(PodLook.serverBadgeShown(Projection(phase = Phase.RUNNING, card = true)))
    }

    @Test
    fun `the main screen draws the badge only by that rule`() {
        val screen = java.io.File("src/main/java/com/reau/app/ui/MainScreen.kt").readText()
        assertTrue("if (PodLook.serverBadgeShown(p)) {\n                                ServerBadge(" in screen)
        assertFalse("the old test is gone", "if (!p.card) {\n                                ServerBadge" in screen)
        assertFalse("the pod no longer hides it", "serverBadgeShown(p, state.podInUse)" in screen)
    }

    @Test
    fun `the pod side says dropped while a link that had been ready is searched for or connected again, and looking or connecting before it ever was`() {
        for (link in listOf(PodLink.SCANNING, PodLink.DROPPED, PodLink.CONNECTING)) {
            assertEquals("$link after a loss", R.string.link_dropped_dash, ScreenText.pod(pod(link, wasReady = true)))
        }
        assertEquals(R.string.link_searching_dash, ScreenText.pod(pod(PodLink.SCANNING)))
        assertEquals(R.string.link_connecting, ScreenText.pod(pod(PodLink.CONNECTING)))
        assertEquals("ready again", R.string.link_ready, ScreenText.pod(pod(PodLink.READY, wasReady = true)))
        assertEquals(R.string.link_pod_pin_needed, ScreenText.pod(pod(PodLink.PIN_NEEDED, wasReady = true)))
        assertEquals(R.string.link_pod_gave_up, ScreenText.pod(pod(PodLink.GAVE_UP, wasReady = true)))
    }

    @Test
    fun `the notification's colour - the PIN is an error to act on, a lost pod a warning, the rest the happy path`() {
        val gold = ProjectionNotification.colorFor(Headline.POD_READY)
        assertEquals(gold, ProjectionNotification.colorFor(Headline.POD_SEARCHING))
        assertEquals(ProjectionNotification.colorFor(Headline.DASH_LOST), ProjectionNotification.colorFor(Headline.POD_LOST))
        assertEquals(ProjectionNotification.colorFor(Headline.WIFI_OFF), ProjectionNotification.colorFor(Headline.POD_PIN_NEEDED))
        assertFalse(gold == ProjectionNotification.colorFor(Headline.POD_PIN_NEEDED))
    }

    @Test
    fun `the second side is the pod's while the pod mode runs, and with the switch on while stopped, never otherwise`() {
        assertTrue(PodLook.podSide(pod(PodLink.READY), podInUse = false))
        assertTrue(PodLook.podSide(Projection(), podInUse = true))
        assertFalse(PodLook.podSide(Projection(), podInUse = false))
        assertFalse("running as the dash mode with the switch turned on meanwhile", PodLook.podSide(Projection(phase = Phase.RUNNING), podInUse = true))
        assertFalse(PodLook.podSide(Projection(phase = Phase.PREPARING), podInUse = true))
        assertTrue(PodLook.podSide(Projection(phase = Phase.PREPARING, podMode = true), podInUse = false))
    }

    @Test
    fun `the pod side's colour and words follow the link`() {
        assertEquals(StatusKind.IDLE, PodLook.podKind(Projection(phase = Phase.RUNNING, podMode = true, pod = PodLink.OFF)))
        for (link in listOf(PodLink.SCANNING, PodLink.CONNECTING, PodLink.DROPPED)) assertEquals("$link", StatusKind.CONNECTING, PodLook.podKind(pod(link)))
        assertEquals(StatusKind.ERROR, PodLook.podKind(pod(PodLink.PIN_NEEDED)))
        assertEquals(StatusKind.ERROR, PodLook.podKind(pod(PodLink.GAVE_UP)))
        assertEquals(R.string.link_pod_gave_up, ScreenText.pod(pod(PodLink.GAVE_UP)))
        assertEquals(StatusKind.OK, PodLook.podKind(pod(PodLink.READY)))
        assertEquals(StatusKind.CONNECTING, PodLook.podKind(Projection(phase = Phase.PREPARING, podMode = true)))
        assertEquals(R.string.link_pod_pin_needed, ScreenText.pod(pod(PodLink.PIN_NEEDED)))
        assertEquals(R.string.link_ready, ScreenText.pod(pod(PodLink.READY)))
        assertEquals(R.string.link_searching_dash, ScreenText.pod(pod(PodLink.DROPPED)))
        assertEquals(R.string.link_dropped_dash, ScreenText.pod(pod(PodLink.DROPPED, wasReady = true)))
        assertEquals("the lock screen's panel line says the pod's", R.string.link_ready, ScreenText.dash(pod(PodLink.READY)))
    }

    @Test
    fun `a pod that gave up says why on the line under the headline, and a notification of its own with the error's colour`() {
        val gaveUp = pod(PodLink.GAVE_UP)
        assertEquals(R.string.sub_pod_gave_up, MainLook.sub(gaveUp))
        assertEquals(R.string.sub_pod_not_found, MainLook.sub(gaveUp.copy(podFailure = PodFailure.NOT_FOUND)))
        assertEquals(R.string.sub_pod_pin_refused, MainLook.sub(gaveUp.copy(podFailure = PodFailure.PIN_REFUSED)))
        assertEquals(R.string.sub_pod_pin_timeout, MainLook.sub(gaveUp.copy(podFailure = PodFailure.PIN_TIMEOUT)))
        assertEquals(ProjectionNotification.colorFor(Headline.WIFI_OFF), ProjectionNotification.colorFor(Headline.POD_GAVE_UP))
        assertEquals(emptyList<Warning>(), MainLook.warnings(gaveUp, fine))
    }

    @Test
    fun `the PIN card shows while the pod asks for the PIN, and never otherwise`() {
        assertEquals(listOf(Warning.POD_PIN), MainLook.warnings(pod(PodLink.PIN_NEEDED), fine))
        assertEquals(emptyList<Warning>(), MainLook.warnings(pod(PodLink.READY), fine))
        assertEquals(emptyList<Warning>(), MainLook.warnings(Projection(phase = Phase.RUNNING, pod = PodLink.PIN_NEEDED), fine))
    }

    @Test
    fun `the Wi-Fi card is not shown for the pod mode, with the radio off, running or stopped with the switch on`() {
        assertEquals(emptyList<Warning>(), MainLook.warnings(pod(PodLink.READY), fine, wifiRadioOff = true, podInUse = true))
        assertEquals(emptyList<Warning>(), MainLook.warnings(Projection(), fine, wifiRadioOff = true, podInUse = true))
        assertEquals(emptyList<Warning>(), MainLook.warnings(Projection(phase = Phase.PREPARING, podMode = true), fine, wifiRadioOff = true))
        assertEquals("the dash mode keeps its card", listOf(Warning.WIFI_OFF), MainLook.warnings(Projection(), fine, wifiRadioOff = true))
        assertEquals(
            "a running dash with the switch turned on meanwhile keeps it too", listOf(Warning.WIFI_OFF),
            MainLook.warnings(Projection(phase = Phase.RUNNING, dash = DashLink.CONNECTING), fine, wifiRadioOff = true, podInUse = true),
        )
    }

    @Test
    fun `the VPN card is not shown for the pod mode, running or stopped with the switch on, and the dash keeps it`() {
        assertEquals(emptyList<Warning>(), MainLook.warnings(pod(PodLink.READY), fine, vpn = true))
        assertEquals(emptyList<Warning>(), MainLook.warnings(pod(PodLink.READY), fine, vpn = true, podInUse = true))
        assertEquals(emptyList<Warning>(), MainLook.warnings(Projection(), fine, vpn = true, podInUse = true))
        assertEquals(emptyList<Warning>(), MainLook.warnings(Projection(phase = Phase.PREPARING, podMode = true), fine, vpn = true))
        assertEquals("the dash mode keeps its card", listOf(Warning.VPN), MainLook.warnings(Projection(), fine, vpn = true))
        assertEquals(listOf(Warning.VPN), MainLook.warnings(Projection(), fine, vpn = true, podInUse = false))
        assertEquals("the dash, running, with the switch turned on meanwhile, keeps it too", listOf(Warning.VPN),
            MainLook.warnings(Projection(phase = Phase.RUNNING, dash = DashLink.CONNECTING), fine, vpn = true, podInUse = true))
        assertEquals("no VPN, no card, pod or not", emptyList<Warning>(), MainLook.warnings(Projection(), fine, vpn = false))
    }

    @Test
    fun `the lock screen takes the pod mode as no dash to reconnect to, and the screen kept lit counts the pod's absence`() {
        assertEquals(ScreenLock.Seal.NONE, ScreenLock.seal(pod(PodLink.READY)))
        assertEquals(ScreenLock.Seal.RECONNECTING, ScreenLock.seal(Projection(phase = Phase.RUNNING, dash = DashLink.CONNECTING)))
        assertNotNull(ScreenKeepPanel.absentMs(pod(PodLink.SCANNING), nowMs = 100_000L, sinceStartMs = 3_600_000L))
        assertNull(ScreenKeepPanel.absentMs(pod(PodLink.READY), nowMs = 100_000L, sinceStartMs = 3_600_000L))
        assertNotNull(ScreenKeepPanel.absentMs(Projection(phase = Phase.RUNNING, dash = DashLink.CONNECTING), nowMs = 100_000L, sinceStartMs = 3_600_000L))
    }

    @Test
    fun `the PIN field keeps digits only, at most six, and the refusal shows with fewer tries than the first`() {
        assertEquals("123456", podPinOf("12a3-4 5678"))
        assertEquals("", podPinOf("abc"))
        assertFalse(podPinWasRefused(null))
        assertFalse(podPinWasRefused(3))
        assertTrue(podPinWasRefused(2))
        assertTrue(podPinWasRefused(1))
    }

    @Test
    fun `with the pod mode off, the main screen has no pod word anywhere`() {
        val dash = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE, dash = DashLink.READY)
        assertEquals(Headline.STREAMING, dash.headline)
        assertEquals(R.string.link_ready, ScreenText.dash(dash))
        assertEquals(StatusKind.OK, MainLook.dashKind(dash))
        assertEquals(emptyList<Warning>(), MainLook.warnings(dash, fine))
    }

    @Test
    fun `Bluetooth off is the rider's to act on, the headline comes before Android Auto's wait, with the error's colour and its own words`() {
        assertEquals(Headline.POD_BLUETOOTH_OFF, pod(PodLink.BLUETOOTH_OFF).headline)
        assertEquals("before Android Auto's session is up", Headline.POD_BLUETOOTH_OFF, pod(PodLink.BLUETOOTH_OFF, aa = AaLinkState.CONNECTING).headline)
        assertEquals("after a pod that was ready, it is not 'Pod lost, trying again'", Headline.POD_BLUETOOTH_OFF, pod(PodLink.BLUETOOTH_OFF, wasReady = true).headline)
        assertEquals(StatusKind.ERROR, PodLook.podKind(pod(PodLink.BLUETOOTH_OFF)))
        assertEquals(R.string.link_pod_bluetooth_off, ScreenText.pod(pod(PodLink.BLUETOOTH_OFF)))
        assertEquals(ProjectionNotification.colorFor(Headline.WIFI_OFF), ProjectionNotification.colorFor(Headline.POD_BLUETOOTH_OFF))
        assertEquals("the dash mode never has the pod's link", Headline.CONNECTING, Projection(phase = Phase.RUNNING, pod = PodLink.BLUETOOTH_OFF).headline)
    }

    @Test
    fun `the Bluetooth card shows on the pod side only, running or stopped with the switch on, and goes when the Bluetooth is on`() {
        assertEquals(listOf(Warning.POD_BLUETOOTH_OFF), PodLook.bluetoothWarnings(pod(PodLink.BLUETOOTH_OFF), podInUse = true, bluetoothOff = true))
        assertEquals("stopped, with the switch on", listOf(Warning.POD_BLUETOOTH_OFF), PodLook.bluetoothWarnings(Projection(), podInUse = true, bluetoothOff = true))
        assertEquals("running as the pod mode, whatever the switch says now", listOf(Warning.POD_BLUETOOTH_OFF), PodLook.bluetoothWarnings(pod(PodLink.SCANNING), podInUse = false, bluetoothOff = true))
        assertEquals("Bluetooth on: no card", emptyList<Warning>(), PodLook.bluetoothWarnings(pod(PodLink.READY), podInUse = true, bluetoothOff = false))
        assertEquals("the dash mode, stopped", emptyList<Warning>(), PodLook.bluetoothWarnings(Projection(), podInUse = false, bluetoothOff = true))
        assertEquals("the dash mode, running", emptyList<Warning>(), PodLook.bluetoothWarnings(Projection(phase = Phase.RUNNING), podInUse = true, bluetoothOff = true))
        assertEquals("the general list never carries it", emptyList<Warning>(), MainLook.warnings(Projection(), fine, podInUse = true))
    }
}
