package com.reau.app.pod

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Bluetooth of the pod mode is wired where the rider meets it: Ligar, the run, the card and the log; and the release gets no Bluetooth permission from it. */
class PodBluetoothIsWiredTest {
    private fun text(path: String) = File("src/main/java/com/reau/app/$path").readText()
    private val sides = text("service/PodSides.kt")
    private val activity = text("MainActivity.kt")
    private val host = text("ui/PodBluetoothHost.kt")
    private val parts = text("ui/MainParts.kt")

    @Test
    fun `the run hears the Bluetooth from its start to the end of the link, and tells the session only while the link is open`() {
        assertTrue("bluetoothWatch.start()\n            drive.reset()" in sides)
        assertTrue("session.stop()\n        bluetoothWatch.stop()" in sides)
        assertTrue("{ on -> if (linkOpen) session.bluetoothChanged(on) }" in sides)
    }

    @Test
    fun `Ligar asks the window when a run of the pod mode begins with the screen started, never for a run already going, and MainActivity has no part in it`() {
        assertTrue("val begins = before == Phase.STOPPED && p.phase != Phase.STOPPED" in host)
        assertTrue("if (!begins) return@collect\n            val enabled = PodBluetooth.enabledNow(activity)\n            if (PodBluetooth.askWanted(p.podMode, enabled != null, enabled == true)) openWindow()" in host)
        assertTrue("activity.repeatOnLifecycle(Lifecycle.State.STARTED)" in host)
        assertTrue("the watch and the follower run only with the Pod chosen, and follow a change of the type", "snapshotFlow { podChosen }.collectLatest { chosen ->\n                    if (!chosen) {" in host)
        assertTrue("the activity tells the host which panel is chosen", "podBackHost.bluetooth.podChosen = settings.tripperPodInUse()" in activity)
        assertFalse("askAtStart" in activity)
    }

    @Test
    fun `the card has the button that opens the same window, and the screen is told whether the Bluetooth is off`() {
        assertTrue("\"turn_on_bluetooth\", extras.onTurnOnBluetooth" in parts)
        assertTrue("PodLook.bluetoothWarnings(p, state.podInUse, state.podBluetoothOff) +" in text("ui/MainScreen.kt"))
        assertTrue("onTurnOnBluetooth = podBackHost.bluetooth::turnOn" in activity)
        assertTrue("podBluetoothOff = podBackHost.bluetooth.off" in activity)
        assertTrue("PodBluetooth.requestIntent()" in host)
        assertEquals("the window opens from one place, and the app's page when the permission is refused", 2, Regex("""startActivity\(""").findAll(host).count())
        assertTrue("if (granted) openWindow() else permissionRefused()" in host)
        assertTrue("the app's page opens only once Android will not ask again", "if (activity.shouldShowRequestPermissionRationale(PodPermissions.CONNECT)) {" in host)
        assertTrue("Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts(\"package\", activity.packageName, null))" in host)
        assertTrue("the binder is asked only when a run begins", "if (!begins) return@collect\n            val enabled = PodBluetooth.enabledNow(activity)" in host)
    }

    @Test
    fun `the log says what happened, with no address or name`() {
        assertTrue("\"Bluetooth is off, asked to turn it on\"" in host)
        val session = text("pod/PodSession.kt")
        assertTrue("pod: Bluetooth turned off" in session)
        assertTrue("pod: Bluetooth turned on, scanning again" in session)
        for (source in listOf(host, session, text("pod/PodBluetooth.kt"))) assertFalse(Regex("""\.(name|address)\b""").containsMatchIn(source.lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }.joinToString("\n")))
    }

    @Test
    fun `the release asks for the Bluetooth permissions for it, and only the main manifest does`() {
        val release = File("src/main/AndroidManifest.xml").readText()
        assertTrue("android.permission.BLUETOOTH_CONNECT" in release)
        assertFalse("the debug manifest does not repeat them", "BLUETOOTH" in File("src/debug/AndroidManifest.xml").readText())
    }

    @Test
    fun `the words of the card, the line and the notification are in the four languages`() {
        val keys = listOf(
            "link_pod_bluetooth_off", "headline_pod_bluetooth_off", "sub_pod_bluetooth_off", "notif_title_pod_bluetooth_off",
            "notif_text_pod_bluetooth_off", "warn_pod_bluetooth_title", "pod_bluetooth_warning", "action_bluetooth_on",
        )
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val strings = File("src/main/res/$dir/strings.xml").readText()
            for (key in keys) assertEquals("$dir $key", 1, Regex("""<string name="$key">""").findAll(strings).count())
        }
        assertTrue("Ligue o Bluetooth do celular" in File("src/main/res/values-pt/strings.xml").readText())
    }
}
