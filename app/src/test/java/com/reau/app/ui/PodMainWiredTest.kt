package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pod mode's few places in the screens and the activity, read from the source: where its switch, its PIN desk and its permission rows are wired, and that a release does not read the settings for them. */
class PodMainWiredTest {
    private val activity = File("src/main/java/com/reau/app/MainActivity.kt").readText()
    private val screen = File("src/main/java/com/reau/app/ui/MainScreen.kt").readText()
    private val parts = File("src/main/java/com/reau/app/ui/MainParts.kt").readText()

    @Test
    fun `the main screen knows the switch and the PIN desk, and hands the PIN to the desk`() {
        assertTrue(".withPod(settings.tripperPodInUse(), podPinTriesLeft, podFacts)" in activity)
        assertTrue("com.reau.app.pod.PodPinDesk.shared.asking.collectAsStateWithLifecycle().value" in activity)
        assertTrue("val onPodPin: (String) -> Boolean = com.reau.app.pod.PodPinDesk.shared::submit," in File("src/main/java/com/reau/app/ui/UiState.kt").readText())
    }

    @Test
    fun `the permissions page lists the Bluetooth rows only with the Pod chosen, in every build`() {
        assertFalse("not behind the debug build any more", "podOn = com.reau.app.BuildConfig.DEBUG" in activity)
        assertTrue("podOn = runCatching { SettingsStore.open(context).load().tripperPodInUse() }.getOrDefault(false)," in activity)
        assertTrue("the row of nearby devices knows the Android it is on", "sdk = Build.VERSION.SDK_INT," in activity)
    }

    @Test
    fun `the dash's Wi-Fi is not searched for while the pod mode is in force, on screen or from the name's learning, in every build`() {
        assertTrue(".also { it.searchOff = { SidesChoice.podModeOf(this) || com.reau.app.ui.PanelAsk.searchWaits(this) } }" in activity)
        assertTrue("            if (SidesChoice.podModeOf(this)) return@thread\n" in activity)
        assertTrue("runCatching { podMode(card = false) { com.reau.app.settings.SettingsStore.open(context).load() } }.getOrDefault(false)" in File("src/main/java/com/reau/app/service/SidesChoice.kt").readText())
        val at = activity.indexOf("if (SidesChoice.podModeOf(this)) return@thread")
        assertTrue("the check is before the search", at in 0 until activity.indexOf("DashName.Learner("))
        val sides = File("src/main/java/com/reau/app/service/SidesChoice.kt").readText()
        assertTrue("!card && com.reau.app.settings.PanelChoice.enabled(debugBuild) && settings().tripperPodInUse(debugBuild)" in sides)
    }

    @Test
    fun `the dash's Wi-Fi suggestion is not adjusted at the start of the app in the pod mode, and the rider's own changes still are`() {
        val app = File("src/main/java/com/reau/app/REauApp.kt").readText()
        val suggestions = File("src/main/java/com/reau/app/dash/DashWifiSuggestions.kt").readText()
        assertTrue("if (!com.reau.app.service.SidesChoice.podMode(card = false) { settings }) DashWifiSuggestions.syncSoon(this)" in app)
        assertEquals("once", 1, Regex("""DashWifiSuggestions\.syncSoon\(this\)""").findAll(app).count())
        assertTrue("the plain sync is the rider's, unchanged", "fun syncSoon(context: Context) {\n        kotlin.concurrent.thread(name = \"wifi-suggestion\") { sync(context) }" in suggestions)
        assertTrue("the switch, forgetting the dash and going back to the Tripper Dash still sync", "if (after.autoJoinWifi != before.autoJoinWifi || (before.tripperPodInUse() && !after.tripperPodInUse())) DashWifiSuggestions.syncSoon(this)" in activity)
    }

    @Test
    fun `the bridge's second side is the pod's by MainLook, and the warnings are told the switch`() {
        assertTrue("if (PodLook.podSide(p, state.podInUse)) {" in screen)
        assertTrue("state.wifiRadioOff, state.podInUse)" in screen)
        assertTrue("Warning.POD_PIN -> PodPinWarning(state.podPinTriesLeft, extras.onPodPin)" in parts)
    }

    @Test
    fun `the PIN card is the warning card with a field, a send button and the refusal, and the PIN is never written to the log`() {
        val card = File("src/main/java/com/reau/app/ui/PodPinCard.kt").readText()
        assertTrue("CardAction(stringResource(R.string.pod_pin_send), \"pod_pin_send\") { if (onSend(typed)) typed = \"\" }" in card)
        assertTrue("keyboardType = KeyboardType.NumberPassword" in card)
        assertFalse("RideDiagnostics" in card)
    }

    @Test
    fun `the permission text says what is kept, and where`() {
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val why = Regex("""<string name="perm_nearby_why">(.*?)</string>""").find(File("src/main/res/$dir/strings.xml").readText())!!.groupValues[1]
            assertFalse("$dir says nothing is stored: $why", Regex("""nothing it finds|nada do que|no se guarda|कुछ भी सहेजा""").containsMatchIn(why))
        }
        assertTrue("stays only on the phone" in File("src/main/res/values/strings.xml").readText())
    }

    @Test
    fun `the strings of the pod mode are in the four languages`() {
        val keys = Regex("""name="((?:headline|sub|notif_title|notif_text)_pod_\w+|pod_pin_\w+|warn_pod_pin_title|link_pod_pin_needed|side_label_pod|perm_nearby_\w+|perm_bluetooth_\w+)"""")
            .findAll(File("src/main/res/values/strings.xml").readText()).map { it.groupValues[1] }.toSet()
        assertTrue("${keys.size} keys", keys.size >= 24)
        for (dir in listOf("values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val text = File("src/main/res/$dir/strings.xml").readText()
            for (key in keys) assertTrue("$dir lacks $key", "name=\"$key\"" in text)
        }
        assertEquals(1, keys.count { it == "side_label_pod" })
    }
}
