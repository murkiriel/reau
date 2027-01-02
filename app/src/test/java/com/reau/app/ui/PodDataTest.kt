package com.reau.app.ui

import com.reau.app.aa.AaLinkState
import com.reau.app.pod.PodFacts
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Dados da moto" in the pod mode, and the dash mode as it always was: which side the pod facts are for, when the shortcut is on, and (read from the source) that the dash's shortcut and screen are
 * the ones of before with the pod mode off.
 */
class PodDataTest {
    private val running = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE)

    @Test
    fun `the shortcut is off while the pod has said nothing and none is kept, on once it answered or when one is kept`() {
        assertEquals(PodLook.DataTile.SILENT, PodLook.dataTile(PodFacts()))
        assertEquals(PodLook.DataTile.KEPT, PodLook.dataTile(PodFacts(saved = true)))
        assertEquals("only its serial came: it answered, it is not kept", PodLook.DataTile.ANSWERED, PodLook.dataTile(PodFacts(serial = "X1")))
        assertEquals(PodLook.DataTile.KEPT, PodLook.dataTile(PodFacts(serial = "X1", saved = true)))
        assertEquals(PodLook.DataTile.VERSION, PodLook.dataTile(PodFacts(version = "07.05.01")))
        assertEquals(PodLook.DataTile.VERSION, PodLook.dataTile(PodFacts(version = "07.05.01", serial = "X1", saved = true)))
    }

    @Test
    fun `the pod's screen is for the pod side only, whatever the pod said`() {
        val said = PodFacts(version = "07.05.01", serial = "X1", saved = true)
        // The dash mode: running, or stopped with the choice not on the pod.
        assertFalse(PodLook.podSide(running, podInUse = false))
        assertFalse(PodLook.podSide(Projection(), podInUse = false))
        assertFalse("a dash run stays the dash's even if the choice says pod", PodLook.podSide(running, podInUse = true))
        assertTrue(PodLook.podSide(running.copy(podMode = true), podInUse = false))
        assertTrue(PodLook.podSide(Projection(), podInUse = true))
        // And a dash-mode state never carries the facts to the screen: the screen takes them only on the pod side (MainScreens).
        val state = MainUiState(running, podFacts = said)
        assertNull(if (PodLook.podSide(state.projection, state.podInUse)) state.podFacts else null)
    }

    @Test
    fun `the dash mode keeps its shortcut and its screen exactly as they were, read from the source`() {
        val parts = File("src/main/java/com/reau/app/ui/MainParts.kt").readText()
        val rows = File("src/main/java/com/reau/app/ui/MainShortcutRows.kt").readText()
        val wifi = File("src/main/java/com/reau/app/ui/WifiScreen.kt").readText()
        val screens = File("src/main/java/com/reau/app/MainScreens.kt").readText()
        // The dash's subtitle is the masked name or "none known", the pod's only replaces it with the pod side.
        assertTrue("val wifi = podData?.sub ?: bikeTileName(PanelType.DASH) ?: SsidMask.of(state.dashName).ifEmpty { stringResource(R.string.tile_wifi_none) }" in parts)
        assertTrue("val podData = if (PodLook.podSide(state.projection, state.podInUse)) podDataTile(state.podFacts) else null" in parts)
        // The dash's tile is the same call, in the branch with no pod data.
        assertTrue(
            """    if (podData == null) {
        ShortcutTile(
            R.drawable.ic_ms_two_wheeler, stringResource(R.string.tile_wifi), wifi,
            extras.onOpenWifi, modifier, tag = "tile_wifi", oneLine = wifi == bikeTileNickname(PanelType.DASH),
        )""" in rows,
        )
        // The dash's screen: the same two groups, for a motorcycle with a dash or with none on the card, in the dash's mode.
        assertTrue(
            """                when (bikeGroups(bike?.type, podMode = pod != null)) {
                    // The Tripper Pod mode ([PodLook.podSide]): what the pod said, in place of the dash's groups.
                    BikeGroups.POD -> if (pod != null) {
                        PodDataGroups(podOf(pod, motos?.bikes), actions.onForgetPod, podBack, actions.onAllowPodBack, forgetPodShown(motos?.bikes))
                    }
                    BikeGroups.POD_KEPT -> bike?.let { PodBikeGroup(it) }
                    BikeGroups.DASH -> {
                        val canForget = forgetDashShown(motos?.bikes)
                        WifiGroup(settings, pairing, actions, scanAllowed, projectionRunning, wifiRadioOff, onOpenWifiPanel, locationOff, canForget)
                        // Everything the dash says goes on this screen.
                        BikeDataGroups(other)
                    }
                    BikeGroups.DASH_KEPT -> BikeDataGroups(other)
                }""" in wifi,
        )
        assertTrue("pod = live.state().let { if (com.reau.app.ui.PodLook.podSide(it.projection, it.podInUse)) it.podFacts else null }," in screens)
        // The pod's screen has no dash group, and the dash's forget and its dialog are not shared with it.
        val pod = File("src/main/java/com/reau/app/ui/PodDataGroups.kt").readText()
        assertFalse("onForgetDash" in pod || "ForgetDashDialog" in pod || "BikeDataGroups" in pod)
    }

    @Test
    fun `the strings of the pod's data are in the four languages and the serial's note says it stays on the screen`() {
        val names = listOf(
            "pod_data_tile_silent", "pod_data_tile_kept", "pod_data_tile_answered", "pod_forget_not_stopped", "pod_data_tile_version", "pod_data_group", "pod_data_version", "pod_data_serial", "pod_data_serial_info",
            "pod_data_forget_title", "pod_data_forget_sub", "pod_data_forget_action", "forget_pod_title", "forget_pod_text",
        )
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$dir/strings.xml").readText()
            for (name in names) assertTrue("$dir: $name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
        }
    }

    @Test
    fun `forgetting the pod asks first, switches the projection off, waits for it and forgets off the main thread, read from the source`() {
        val group = File("src/main/java/com/reau/app/ui/PodDataGroups.kt").readText()
        assertTrue("the button only opens the question", """RowAction(stringResource(R.string.pod_data_forget_action), "forget_pod") { confirm = true }""" in group)
        assertTrue("the dialog's yes is the one that forgets", "if (confirm) ForgetPodDialog({ confirm = false }) { confirm = false; onForget() }" in group)
        val activity = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        val action = File("src/main/java/com/reau/app/service/PodForgetAction.kt").readText()
        assertTrue(action, "if (ProjectionService.projection.value.phase != Phase.STOPPED) ProjectionService.stop(context)" in action)
        assertTrue(action, "scope.launch {" in action)
        assertTrue(action, "if (stoppedIn(ProjectionService.projection.map { it.phase }, STOP_WAIT_MS)) {" in action)
        assertTrue("it is told to try again when the stop is late", "Toast.makeText(app, R.string.pod_forget_not_stopped, Toast.LENGTH_LONG).show()" in action)
        assertTrue("the forgetting is in the branch of the stop that came", action.indexOf("PodForget.forget(") in action.indexOf("if (stoppedIn(")..action.indexOf("} else {"))
        assertTrue(action, "val store = PodStore.open(app)" in action && "PodForget.forget(store, PodReadings.shared)" in action)
        assertFalse("the dash's pairing is not in it", "pairingStore" in action || "forgetDash" in action || "DashReadings" in action)
        assertTrue("onForgetPod = { com.reau.app.service.PodForgetAction.run(this) }," in activity)
        // The pod's store is opened only with the pod mode on, never in the dash mode.
        val follow = File("src/main/java/com/reau/app/ui/PodFactsFollow.kt").readText()
        assertTrue("if (podMode) withContext(Dispatchers.IO) { runCatching { PodStore.open(context.applicationContext) } }" in follow)
        assertTrue("the main screen follows what the pod said", "val podFacts = com.reau.app.ui.rememberPodFacts(this, settings.tripperPodInUse())" in activity)
    }

    @Test
    fun `the pod's shortcut is dimmed by the state of the pod and says why when tapped, read from the source`() {
        val rows = File("src/main/java/com/reau/app/ui/MainShortcutRows.kt").readText()
        assertTrue("enabled = podData.on, reason = podData.sub, onUnavailable = { why -> say(\"\$title: \${why.lowercase()}.\") }, tag = \"tile_wifi\"," in rows)
        val parts = File("src/main/java/com/reau/app/ui/PodDataTile.kt").readText()
        assertTrue("PodLook.DataTile.SILENT -> PodDataTile(podDataOpens(BikeWatch.shown.collectAsStateWithLifecycle().value), stringResource(R.string.pod_data_tile_silent))" in parts)
        assertTrue("PodLook.DataTile.KEPT -> PodDataTile(true, stringResource(R.string.pod_data_tile_kept))" in parts)
        assertTrue("PodLook.DataTile.ANSWERED -> PodDataTile(true, stringResource(R.string.pod_data_tile_answered))" in parts)
        assertTrue("PodLook.DataTile.VERSION -> PodDataTile(true, stringResource(R.string.pod_data_tile_version, facts.version.orEmpty()))" in parts)
    }
}
