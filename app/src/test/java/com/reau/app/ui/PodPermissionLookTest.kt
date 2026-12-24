package com.reau.app.ui

import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.pod.PodFailure
import com.reau.app.service.Headline
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import com.reau.app.ui.MainLook.Warning
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the main screen says in the Pod mode when the nearby devices permission is missing (17/12/2026): not "switch the Pod on and keep Bluetooth on", which cannot help, but what to allow, with a button
 * on a card. The Bluetooth being off keeps its own words, and the dash mode never hears of any of it. And the call alert's words on the settings.
 */
class PodPermissionLookTest {
    private fun pod(link: PodLink, failure: PodFailure? = null, phase: Phase = Phase.RUNNING) =
        Projection(phase = phase, androidAuto = AaLinkState.ACTIVE, podMode = true, pod = link, podFailure = failure)

    @Test
    fun `a search that waits asks for the permission, and one that gave up for want of the pod too`() {
        val searching = pod(PodLink.SCANNING)
        assertEquals(Headline.POD_SEARCHING, searching.headline)
        assertEquals(R.string.sub_pod_permission, MainLook.sub(searching, pod = true, podPermissionMissing = true))
        assertEquals(R.string.sub_pod_searching, MainLook.sub(searching, pod = true, podPermissionMissing = false))
        val notFound = pod(PodLink.GAVE_UP, PodFailure.NOT_FOUND)
        assertEquals(R.string.sub_pod_permission, MainLook.sub(notFound, pod = true, podPermissionMissing = true))
        assertEquals(R.string.sub_pod_not_found, MainLook.sub(notFound, pod = true, podPermissionMissing = false))
    }

    @Test
    fun `the Bluetooth off, the PIN and a ready Pod keep their own words, whatever the permission`() {
        for ((link, want) in listOf(
            PodLink.BLUETOOTH_OFF to R.string.sub_pod_bluetooth_off,
            PodLink.PIN_NEEDED to R.string.sub_pod_pin_needed,
            PodLink.READY to R.string.sub_pod_ready,
        )) {
            assertEquals("$link", want, MainLook.sub(pod(link), pod = true, podPermissionMissing = true))
        }
        assertEquals(R.string.sub_pod_pin_refused, MainLook.sub(pod(PodLink.GAVE_UP, PodFailure.PIN_REFUSED), pod = true, podPermissionMissing = true))
    }

    @Test
    fun `the dash mode never says it, whatever the flag`() {
        for (p in listOf(Projection(phase = Phase.STOPPED), Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE), Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.CONNECTING))) {
            assertEquals("${p.headline}", MainLook.sub(p), MainLook.sub(p, pod = false, podPermissionMissing = true))
            assertNotEquals("${p.headline}", R.string.sub_pod_permission, MainLook.sub(p, pod = false, podPermissionMissing = true))
        }
        assertEquals(R.string.sub_pod_searching, PodLook.searchSub(pod = false, permissionMissing = true, normal = R.string.sub_pod_searching))
    }

    @Test
    fun `the card is on the pod side only, running or stopped, and only with the permission missing`() {
        val running = pod(PodLink.SCANNING)
        val stopped = Projection(phase = Phase.STOPPED)
        assertEquals(listOf(Warning.POD_PERMISSION), PodLook.permissionWarnings(running, podInUse = false, permissionMissing = true))
        assertEquals("stopped, the chosen panel says what the next start will use", listOf(Warning.POD_PERMISSION), PodLook.permissionWarnings(stopped, podInUse = true, permissionMissing = true))
        assertEquals("the dash side, stopped", emptyList<Warning>(), PodLook.permissionWarnings(stopped, podInUse = false, permissionMissing = true))
        assertEquals("a run in the dash mode", emptyList<Warning>(), PodLook.permissionWarnings(Projection(phase = Phase.RUNNING), podInUse = true, permissionMissing = true))
        assertEquals(emptyList<Warning>(), PodLook.permissionWarnings(running, podInUse = true, permissionMissing = false))
    }

    @Test
    fun `the card is drawn with the button that asks, ahead of the Bluetooth's, and the main screen reads the flag`() {
        val parts = File("src/main/java/com/reau/app/ui/MainParts.kt").readText()
        assertTrue(parts.contains("Warning.POD_PERMISSION -> PodPermissionWarning(extras.onAllowPodPermission)"))
        val card = File("src/main/java/com/reau/app/ui/PodCardWarnings.kt").readText()
        assertTrue(card.contains("\"allow_pod_permission\", onAllow"))
        val screen = File("src/main/java/com/reau/app/ui/MainScreen.kt").readText()
        assertTrue(screen.indexOf("PodLook.permissionWarnings(") < screen.indexOf("PodLook.bluetoothWarnings("))
        assertTrue(screen.contains("rememberSub(p, state)") && screen.contains("val podPermissionMissing = state.podPermissionMissing"))
    }

    @Test
    fun `the switch Quem esta ligando has the call alert's words on the pod side, and the dash's own words are untouched`() {
        assertEquals(R.string.caller_title_pod, PodCardsLook.callerTitle(pod = true))
        assertEquals(R.string.caller_sub_pod, PodCardsLook.callerSub(pod = true))
        assertEquals(R.string.caller_title, PodCardsLook.callerTitle(pod = false))
        assertEquals(R.string.caller_sub, PodCardsLook.callerSub(pod = false))
        assertEquals("Aviso de chamada", text("values-pt", "caller_title_pod"))
        assertEquals("O Pod mostra quando alguém liga (ele não mostra o nome)", text("values-pt", "caller_sub_pod"))
        assertEquals("Call alert", text("values", "caller_title_pod"))
        assertEquals("The Pod shows when someone calls (it does not show the name)", text("values", "caller_sub_pod"))
        // The dash mode, exactly as it was.
        assertEquals("Quem está ligando", text("values-pt", "caller_title"))
        assertEquals("Nome (ou número) de quem liga, no painel", text("values-pt", "caller_sub"))
        assertEquals("Who’s calling", text("values", "caller_title"))
        assertEquals("Caller’s name (or number) on the dash", text("values", "caller_sub"))
    }

    @Test
    fun `no language promises the caller's name on the pod, and each has its own title`() {
        val pledged = listOf("Caller", "Nome (ou número) de quem liga, no Pod", "Nombre (o número)", "Nom (ou numéro)", "Name (oder Nummer)", "Nome (o numero)", "Nama (atau nomor)", "नाम (या नंबर)", "ชื่อ (หรือหมายเลข)")
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val title = text(folder, "caller_title_pod")
            val sub = text(folder, "caller_sub_pod")
            assertTrue("$folder title", !title.isNullOrBlank())
            assertTrue("$folder sub", !sub.isNullOrBlank())
            assertNotEquals("$folder: the pod's title is not the dash's", text(folder, "caller_title"), title)
            assertNotEquals("$folder: the pod's line is not the dash's", text(folder, "caller_sub"), sub)
            assertFalse("$folder still promises the name: $sub", pledged.any { it in sub!! })
            if (folder != "values") assertNotEquals("$folder is the English text", text("values", "caller_title_pod"), title)
        }
    }

    @Test
    fun `the settings group of the dash is named as the home screen's side is named, where that is Dash`() {
        val titles = mapOf("values" to "On the Dash", "values-pt" to "No Dash", "values-es" to "En el Dash", "values-hi" to "Dash पर", "values-th" to "บน Dash")
        for ((folder, title) in titles) {
            assertEquals(folder, title, text(folder, "group_on_dash"))
            assertEquals("$folder: the side's label is the same word", "Dash", text(folder, "side_label_dash"))
            assertTrue("$folder: the title says the side's label", text(folder, "side_label_dash")!! in text(folder, "group_on_dash")!!)
        }
        // Where the side's label is translated, the title already carries it and stays as it was.
        assertEquals("Auf dem Dashboard", text("values-de", "group_on_dash"))
        assertEquals("Sur le tableau de bord", text("values-fr", "group_on_dash"))
        assertEquals("Di dasbor", text("values-in", "group_on_dash"))
        assertEquals("계기판 표시", text("values-ko", "group_on_dash"))
        assertTrue("the Korean title carries the side's label too", text("values-ko", "side_label_dash")!! in text("values-ko", "group_on_dash")!!)
        assertEquals("Sul cruscotto", text("values-it", "group_on_dash"))
        assertTrue("the about page names the group as it is now called", "Ajustes → No Dash" in text("values-pt", "about_data_control")!!)
    }

    private fun text(folder: String, key: String): String? =
        Regex("<string name=\"$key\">(.*?)</string>").find(File("src/main/res/$folder/strings.xml").readText())?.groupValues?.get(1)
}
