package com.reau.app.ui

import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.service.DashLink
import com.reau.app.service.Headline
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionNotification
import com.reau.app.service.Projection
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The home screen's warnings and the notification on the pod side (the owner's decision 4 of 14/12/2026): the cards and lines that spoke of the dash have a version of the Pod, and in the
 * dash mode every one is the string it always was.
 */
class PodCardsLookTest {
    private val main = "src/main/java/com/reau/app/"
    private fun src(path: String) = File(main + path).readText()
    private fun running(aa: AaLinkState = AaLinkState.CONNECTING, dash: DashLink = DashLink.CONNECTING) = Projection(phase = Phase.RUNNING, androidAuto = aa, dash = dash)

    @Test
    fun `the location card of the dash mode is the same string on every Android`() {
        for (sdk in listOf(26, 29, 30, 31, 34, 36)) assertEquals("sdk $sdk", R.string.warn_location, PodCardsLook.location(false, sdk))
    }

    @Test
    fun `the location card of the pod names the Bluetooth scan only where Android 10 and 11 need the switch for it`() {
        for (sdk in listOf(26, 29, 30)) assertEquals("sdk $sdk", R.string.warn_location_pod_scan, PodCardsLook.location(true, sdk))
        for (sdk in listOf(31, 34, 36)) assertEquals("sdk $sdk", R.string.warn_location_pod, PodCardsLook.location(true, sdk))
    }

    @Test
    fun `the battery saver card is the dash's words in the dash mode and the pod's on the pod side`() {
        assertEquals(R.string.battery_saver_on, PodCardsLook.batterySaver(false))
        assertEquals(R.string.battery_saver_on_pod, PodCardsLook.batterySaver(true))
    }

    @Test
    fun `the alert cards keep their title and words in the dash mode and have the pod's pair on the pod side`() {
        assertEquals(R.string.warn_alerts_muted_title to R.string.warn_alerts_muted, PodCardsLook.alerts(false, muted = true))
        assertEquals(R.string.warn_alerts_blocked_title to R.string.warn_alerts_blocked, PodCardsLook.alerts(false, muted = false))
        assertEquals(R.string.warn_alerts_muted_title_pod to R.string.warn_alerts_muted_pod, PodCardsLook.alerts(true, muted = true))
        assertEquals(R.string.warn_alerts_blocked_title_pod to R.string.warn_alerts_blocked_pod, PodCardsLook.alerts(true, muted = false))
    }

    @Test
    fun `the system closed card says it was not the pod's doing only on the pod side`() {
        assertEquals(R.string.warn_system_closed, PodCardsLook.systemClosed(false))
        assertEquals(R.string.warn_system_closed_pod, PodCardsLook.systemClosed(true))
    }

    @Test
    fun `the line under the headline is the dash's for every state in the dash mode, and the pod's only for waiting and for letting go`() {
        val states = listOf(
            Projection(), Projection(stopping = true), Projection(problem = "x"), Projection(phase = Phase.PREPARING), running(),
            running().copy(card = true), running(AaLinkState.ACTIVE, DashLink.READY), running(aa = AaLinkState.SERVER_OFF),
            running(aa = AaLinkState.UNRESPONSIVE), running(aa = AaLinkState.CLOSING_PREVIOUS), running(aa = AaLinkState.NOT_CALLING),
            running(AaLinkState.ACTIVE, DashLink.DROPPED), running(AaLinkState.ACTIVE, DashLink.TAKEN), running().copy(podMode = true),
        )
        for (p in states) {
            assertEquals("the dash mode, ${p.headline}", MainLook.sub(p), MainLook.sub(p, pod = false))
            if (p.headline != Headline.CONNECTING && p.headline != Headline.STOPPING) assertEquals("the pod side, ${p.headline}", MainLook.sub(p), MainLook.sub(p, pod = true))
        }
        assertEquals(R.string.sub_connecting, MainLook.sub(running(), pod = false))
        assertEquals(R.string.sub_connecting_pod, MainLook.sub(running(), pod = true))
        assertEquals("the wallpaper mode waits for the dash alone, pod or not", R.string.sub_connecting_wallpaper, MainLook.sub(running().copy(card = true), pod = true))
        assertEquals(R.string.sub_stopping, MainLook.sub(Projection(stopping = true), pod = false))
        assertEquals(R.string.sub_stopping_pod, MainLook.sub(Projection(stopping = true), pod = true))
    }

    @Test
    fun `the notification is the dash's for every headline in the dash mode, and the pod's only for the wait`() {
        for (headline in Headline.entries) for (card in listOf(false, true)) {
            assertEquals("$headline card=$card", ProjectionNotification.contentFor(headline, card), ProjectionNotification.contentFor(headline, card, pod = false))
            if (headline != Headline.CONNECTING || card) {
                assertEquals("$headline card=$card on the pod side", ProjectionNotification.contentFor(headline, card), ProjectionNotification.contentFor(headline, card, pod = true))
            }
        }
        assertEquals(R.string.notif_title_connecting to R.string.notif_text_connecting, ProjectionNotification.contentFor(Headline.CONNECTING))
        assertEquals(R.string.notif_title_connecting to R.string.notif_text_connecting_pod, ProjectionNotification.contentFor(Headline.CONNECTING, pod = true))
    }

    @Test
    fun `the cards read the pod side from the state the screen has, and the notification from the run's mode`() {
        val parts = src("ui/MainParts.kt")
        assertTrue("val pod = PodLook.podSide(state.projection, state.podInUse)" in parts)
        val cards = src("ui/PodCardWarnings.kt")
        assertTrue("stringResource(PodCardsLook.batterySaver(pod))" in cards)
        assertTrue("Warning.BATTERY_SAVER -> BatterySaverWarning(pod, extras.onOpenBatterySaver)" in parts)
        assertTrue("Warning.LOCATION_OFF -> LocationWarning(pod)" in parts)
        assertTrue("stringResource(PodCardsLook.location(pod, android.os.Build.VERSION.SDK_INT))" in cards)
        assertTrue("AlertWarning(warning, state.alertRoute, pod, extras.onOpenAlertSettings)" in parts)
        assertTrue("val (title, text) = PodCardsLook.alerts(pod, muted)" in parts)
        assertTrue("SystemClosedWarning(state.systemClosedAtMs, pod, extras)" in parts)
        assertTrue("stringResource(PodCardsLook.systemClosed(pod), at)" in src("ui/KeepAliveCard.kt"))
        assertTrue("rememberSub(p, state)" in src("ui/MainScreen.kt"))
        assertTrue("val pod = PodLook.podSide(p, state.podInUse)" in src("ui/MainScreen.kt"))
        assertTrue("MainLook.sub(p, pod, podPermissionMissing)?.let { resources.getString(it) }" in src("ui/MainScreen.kt"))
        val service = src("service/ProjectionService.kt")
        assertEquals("both notifications of the headline say the run's mode", 2, Regex("""started\.value, controller\.state\.card, controller\.state\.podMode\)""").findAll(service).count())
        val notification = src("service/ProjectionNotification.kt")
        assertTrue("val (title, text) = contentFor(headline, card, pod)" in notification)
        assertTrue("build(context, headline, subText, startedElapsed, card, pod))" in notification)
        assertFalse("the dash's cards do not read the settings", "load()" in parts)
    }

    @Test
    fun `every pod string is in the four languages, and none speaks of the dash but the name of the alert channel`() {
        val keys = listOf(
            "warn_location_pod", "warn_location_pod_scan", "battery_saver_on_pod", "sub_connecting_pod", "notif_text_connecting_pod", "sub_stopping_pod",
            "warn_alerts_muted_title_pod", "warn_alerts_muted_pod", "warn_alerts_blocked_title_pod", "warn_alerts_blocked_pod", "warn_system_closed_pod",
        )
        val dashWords = mapOf("values" to "dash", "values-pt" to "painel", "values-es" to "tablero", "values-hi" to "डैश", "values-it" to "cruscotto", "values-th" to "หน้าปัด", "values-de" to "Dashboard", "values-fr" to "tableau de bord", "values-in" to "dasbor", "values-ko" to "계기판")
        // The alert channel is named "Dash alerts" in Android's settings: the words that tell the rider which one to open quote it.
        val quoting = setOf("warn_alerts_muted_pod", "warn_alerts_blocked_pod")
        for ((folder, word) in dashWords) {
            val file = File("src/main/res/$folder/strings.xml").readText()
            for (key in keys) {
                val text = Regex("""<string name="$key">(.*?)</string>""").find(file)?.groupValues?.get(1)
                assertTrue("$folder has $key", text != null)
                assertFalse("$folder $key is empty", text!!.isBlank())
                if (key !in quoting) assertFalse("$folder $key speaks of the dash: $text", text.contains(word, ignoreCase = true))
                // The pod has no info ring and no GPS card.
                for (ring in listOf("info ring", "anel de informações", "anillo de información", "रिंग")) assertFalse("$folder $key speaks of the info ring: $text", ring in text)
                val base = Regex("""<string name="${key.removeSuffix("_scan").removeSuffix("_pod")}(_scan)?">(.*?)</string>""").find(file)?.groupValues?.get(2)
                if (key != "warn_location_pod_scan") assertNotEquals("$folder $key is the dash's text", base, text)
            }
        }
    }
}
