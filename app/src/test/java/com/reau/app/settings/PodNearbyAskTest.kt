package com.reau.app.settings

import com.reau.app.pod.PodPermissions
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Tripper Pod mode and the nearby devices permission (the owner's decisions of 17/12/2026, after a clean install of the Dev build searched for the Pod in silence with BLUETOOTH_SCAN never asked): Ligar
 * asks for it in the pod mode, a refusal is told, and the main screen says what is missing. The dash mode and the card mode ask nothing of it, in a release as in the debug build.
 */
class PodNearbyAskTest {
    private val android12 = 31
    private val android11 = 30
    private val none: (String) -> Boolean = { false }
    private val all: (String) -> Boolean = { true }

    @Test
    fun `Ligar asks for it only with the Pod as the panel in use, in any build, outside the card mode`() {
        val pod = REauSettings(tripperPod = true)
        val dash = REauSettings(tripperPod = false)
        assertTrue(PodNearbyAsk.wanted(pod, debugBuild = true))
        assertFalse(PodNearbyAsk.wanted(dash, debugBuild = true))
        assertTrue("a release has the Pod too, when the rider chose it", PodNearbyAsk.wanted(pod, debugBuild = false))
        assertFalse("and a rider with the Dash is never asked for Bluetooth", PodNearbyAsk.wanted(dash, debugBuild = false))
        assertTrue(PodNearbyAsk.wantedBy(card = false, debugBuild = true) { pod })
        assertFalse("the card mode shows no Pod", PodNearbyAsk.wantedBy(card = true, debugBuild = true) { pod })
        assertFalse(PodNearbyAsk.wantedBy(card = false, debugBuild = true) { dash })
    }

    @Test
    fun `the card mode does not even read the settings, and a release reads them like the debug build`() {
        var reads = 0
        assertFalse(PodNearbyAsk.wantedBy(card = true, debugBuild = true) { reads++; REauSettings(tripperPod = true) })
        assertFalse(PodNearbyAsk.wantedBy(card = true, debugBuild = false) { reads++; REauSettings(tripperPod = true) })
        assertEquals(0, reads)
        assertTrue(PodNearbyAsk.wantedBy(card = false, debugBuild = false) { reads++; REauSettings(tripperPod = true) })
        assertEquals(1, reads)
    }

    @Test
    fun `what is asked is what the Pod's driver needs and Android has not given`() {
        assertEquals(listOf(PodPermissions.SCAN, PodPermissions.CONNECT), PodNearbyAsk.toAsk(true, android12, none))
        assertEquals(listOf(PodPermissions.CONNECT), PodNearbyAsk.toAsk(true, android12) { it == PodPermissions.SCAN })
        assertEquals(emptyList<String>(), PodNearbyAsk.toAsk(true, android12, all))
        assertEquals("before Android 12 the scan lives on the fine location", listOf(PodPermissions.FINE_LOCATION), PodNearbyAsk.toAsk(true, android11, none))
        assertEquals("not the pod mode: nothing", emptyList<String>(), PodNearbyAsk.toAsk(false, android12, none))
        assertEquals(listOf("android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT"), PodPermissions.required(android12))
    }

    @Test
    fun `Ligar's list carries them after its other questions, once each, and never in the card mode`() {
        val nearby = listOf(PodPermissions.SCAN, PodPermissions.CONNECT)
        assertEquals(
            listOf(StartAsks.NOTIFICATIONS) + nearby,
            StartAsks.permissions(33, card = false, notificationsGranted = false, locationGranted = true, dashNameKnown = true, podNearby = nearby),
        )
        assertEquals(nearby, StartAsks.permissions(31, card = false, notificationsGranted = true, locationGranted = true, dashNameKnown = true, podNearby = nearby))
        assertEquals(emptyList<String>(), StartAsks.permissions(31, card = true, notificationsGranted = true, locationGranted = true, dashNameKnown = true, podNearby = nearby))
        // Before Android 12 the fine location is both the wifi list's and the scan's: asked once.
        val onceOnly = StartAsks.permissions(30, card = false, notificationsGranted = true, locationGranted = false, dashNameKnown = false, podNearby = listOf(PodPermissions.FINE_LOCATION))
        assertEquals(onceOnly.distinct(), onceOnly)
        assertEquals(1, onceOnly.count { it == StartAsks.FINE_LOCATION })
    }

    @Test
    fun `the dash mode's Ligar asks exactly what it always asked`() {
        assertEquals(emptyList<String>(), StartAsks.permissions(34, card = false, notificationsGranted = true, locationGranted = true, dashNameKnown = true))
        assertEquals(
            listOf(StartAsks.NOTIFICATIONS) + StartAsks.LOCATION + StartAsks.PHONE,
            StartAsks.permissions(34, card = false, notificationsGranted = false, locationGranted = false, dashNameKnown = false, phoneCalls = true, phoneGranted = false),
        )
        assertEquals(listOf(StartAsks.MICROPHONE), StartAsks.permissions(34, card = false, notificationsGranted = true, locationGranted = true, dashNameKnown = true, podVoice = true, microphoneGranted = false))
    }

    @Test
    fun `the main screen's card is for Android 12 and later, when one of the two is not given`() {
        assertTrue(PodNearbyAsk.cardWanted(android12, none))
        assertTrue(PodNearbyAsk.cardWanted(android12) { it == PodPermissions.CONNECT })
        assertTrue(PodNearbyAsk.cardWanted(android12) { it == PodPermissions.SCAN })
        assertFalse(PodNearbyAsk.cardWanted(android12, all))
        assertFalse("before Android 12 it is the location, which has its own card", PodNearbyAsk.cardWanted(android11, none))
        assertEquals(listOf(PodPermissions.SCAN, PodPermissions.CONNECT), PodNearbyAsk.cardAsks(android12))
    }

    @Test
    fun `after the card's question - given, asked again at the next tap, or the app's page when Android asks no more`() {
        val window = com.reau.app.ui.AlertRoute.WINDOW_MIN_MS
        for (before in listOf(false, true)) {
            assertEquals(PodNearbyAsk.AfterAnswer.DONE, PodNearbyAsk.afterAnswer(stillMissing = false, elapsedMs = 5, refusedBefore = before))
            assertEquals(PodNearbyAsk.AfterAnswer.DONE, PodNearbyAsk.afterAnswer(stillMissing = false, elapsedMs = 60_000, refusedBefore = before))
            assertEquals("Android refused by itself, with no window", PodNearbyAsk.AfterAnswer.OPEN_APP_PAGE, PodNearbyAsk.afterAnswer(stillMissing = true, elapsedMs = window - 1, refusedBefore = before))
            assertEquals(PodNearbyAsk.AfterAnswer.OPEN_APP_PAGE, PodNearbyAsk.afterAnswer(stillMissing = true, elapsedMs = 0, refusedBefore = before))
        }
        assertEquals("the first refusal of a window the rider read: Android asks again, so does the log", PodNearbyAsk.AfterAnswer.ASK_AGAIN, PodNearbyAsk.afterAnswer(stillMissing = true, elapsedMs = window, refusedBefore = false))
        assertEquals("a window closed with Back asks again too: Android kept nothing", PodNearbyAsk.AfterAnswer.ASK_AGAIN, PodNearbyAsk.afterAnswer(stillMissing = true, elapsedMs = 60_000, refusedBefore = false))
        assertEquals("the second refusal: Android asks no more", PodNearbyAsk.AfterAnswer.OPEN_APP_PAGE, PodNearbyAsk.afterAnswer(stillMissing = true, elapsedMs = 60_000, refusedBefore = true))
    }

    @Test
    fun `the log says the location's answer for the Wi-Fi list, and in the pod mode for the Pod's Bluetooth search too`() {
        assertEquals("the location for the Wi-Fi list allowed", PodNearbyAsk.locationLine(granted = true, pod = false))
        assertEquals("the location for the Wi-Fi list refused", PodNearbyAsk.locationLine(granted = false, pod = false))
        assertEquals("the location (Wi-Fi list and the Pod's Bluetooth search) allowed", PodNearbyAsk.locationLine(granted = true, pod = true))
        assertEquals("the location (Wi-Fi list and the Pod's Bluetooth search) refused", PodNearbyAsk.locationLine(granted = false, pod = true))
        val activity = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue(activity.contains("PodNearbyAsk.locationLine(granted, PodNearbyAsk.wantedBy(false) { SettingsStore.open(this).load() })"))
    }

    @Test
    fun `Ligar's answer is told in the log, a refusal with what it costs, and nothing when it was not asked`() {
        assertNull(PodNearbyAsk.startLine(emptyMap()))
        assertNull("other questions are not this one's", PodNearbyAsk.startLine(mapOf(StartAsks.NOTIFICATIONS to false)))
        assertNull("the location is the Wi-Fi list's in the dash mode, and the dash mode says nothing of the pod", PodNearbyAsk.startLine(mapOf(StartAsks.FINE_LOCATION to false)))
        assertEquals("the nearby devices permission was given at Ligar", PodNearbyAsk.startLine(mapOf(PodPermissions.SCAN to true, PodPermissions.CONNECT to true)))
        val refused = PodNearbyAsk.startLine(mapOf(PodPermissions.SCAN to false, PodPermissions.CONNECT to true))!!
        assertTrue(refused, "refused at Ligar" in refused && "will not be found" in refused)
    }

    @Test
    fun `a refusal at Ligar still opens the app's page once, like the location's, and the phone's do not count`() {
        val refusedFast = mapOf(PodPermissions.SCAN to false, PodPermissions.CONNECT to false)
        assertTrue(StartAsks.openAppPageAfter(refusedFast, elapsedMs = 10, openedBefore = false))
        assertFalse(StartAsks.openAppPageAfter(refusedFast, elapsedMs = 10, openedBefore = true))
        assertFalse("a rider that read the window and refused is not sent away", StartAsks.openAppPageAfter(refusedFast, elapsedMs = 60_000, openedBefore = false))
    }

    @Test
    fun `the activity asks for it at Ligar and tells the answer, and the card's button is wired`() {
        val activity = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue(activity.contains("podNearby = PodNearbyAsk.toAsk(PodNearbyAsk.wantedBy(card) { SettingsStore.open(this).load() }, Build.VERSION.SDK_INT, ::granted),"))
        assertTrue(activity.contains("podBackHost.bluetooth.startAnswered(answers)"))
        assertTrue(activity.contains("podPermissionMissing = podBackHost.bluetooth.permissionMissing,\n"))
        assertTrue(activity.contains("onAllowPodPermission = podBackHost.bluetooth::allowNearby,\n"))
        val host = File("src/main/java/com/reau/app/ui/PodBluetoothHost.kt").readText()
        assertTrue(host.contains("permissionMissing = PodNearbyAsk.cardWanted(Build.VERSION.SDK_INT, ::granted)"))
        assertTrue(host.contains("nearbyAnswer.launch(PodNearbyAsk.cardAsks(Build.VERSION.SDK_INT).toTypedArray())"))
        assertTrue("Ligar's answer is told and the permission read again", host.contains("if (!PanelChoice.enabled()) return\n        PodNearbyAsk.answeredAtStart(answers)\n        read()"))
        assertTrue("a window closed with no answer refused nothing", host.contains("if (answers.isEmpty()) return"))
        assertTrue("the time of the question is kept, to tell a window read from one Android never showed", host.contains("askedAtMs = com.reau.app.util.MonotonicClock.nowMs()"))
        assertTrue(host.contains("PodNearbyAsk.afterAnswer(permissionMissing, com.reau.app.util.MonotonicClock.nowMs() - askedAtMs, refusedBefore)"))
        assertTrue("Android's own word on a refusal before is read when the question is asked, as permissionRefused does", host.contains("refusedBefore = PodNearbyAsk.cardAsks(Build.VERSION.SDK_INT).any { !granted(it) && activity.shouldShowRequestPermissionRationale(it) }"))
    }

    @Test
    fun `the texts of the card and the headline's line are in the nine languages, and the Android name is the one the rider sees`() {
        val keys = listOf("sub_pod_permission", "warn_pod_permission_title", "pod_permission_warning", "action_pod_permission")
        val english = keys.associateWith { text("values", it) }
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            for (key in keys) {
                val body = text(folder, key)
                assertTrue("$folder/$key", !body.isNullOrBlank())
                if (folder != "values") assertNotEquals("$folder/$key is the English text", english[key], body)
            }
        }
        assertEquals("Libere “Dispositivos por perto” para achar o Pod", text("values-pt", "sub_pod_permission"))
        assertEquals("Libere “Dispositivos por perto”", text("values-pt", "warn_pod_permission_title"))
        assertEquals("Allow “Nearby devices” to find the Pod", text("values", "sub_pod_permission"))
        assertTrue("the permissions page calls it what Android calls it", "Dispositivos por perto" in text("values-pt", "perm_nearby_title")!!)
    }

    private fun text(folder: String, key: String): String? =
        Regex("<string name=\"$key\">(.*?)</string>").find(File("src/main/res/$folder/strings.xml").readText())?.groupValues?.get(1)
}
