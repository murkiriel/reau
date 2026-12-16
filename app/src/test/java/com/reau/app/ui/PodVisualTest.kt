package com.reau.app.ui

import com.reau.app.R
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.settings.PanelType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bridge card's panel side draws the approved drawing of the panel in use (the owner's decision of 11/12/2026: no disc behind it, the variant of the theme), and the pod's store is opened at the
 * start of the app, in the pod mode only, so the shortcut "Dados da moto" does not show dimmed for a moment.
 */
class PodVisualTest {
    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()

    private fun drawingShown(p: Projection, podInUse: Boolean, dark: Boolean): Int = PanelArt.drawable(PodLook.panelType(p, podInUse), dark)

    @Test
    fun `the bridge's panel side draws the Pod's drawing on the pod side and the Dash's on the other, in the variant of the theme`() {
        val stopped = Projection()
        assertEquals(R.drawable.panel_dash_dark, drawingShown(stopped, podInUse = false, dark = true))
        assertEquals(R.drawable.panel_dash_light, drawingShown(stopped, podInUse = false, dark = false))
        assertEquals(R.drawable.panel_pod_dark, drawingShown(stopped, podInUse = true, dark = true))
        assertEquals(R.drawable.panel_pod_light, drawingShown(stopped, podInUse = true, dark = false))
    }

    @Test
    fun `a run keeps its own panel's drawing whatever the switch says, as the side's name does`() {
        val dashRun = Projection(phase = Phase.RUNNING)
        val podRun = Projection(phase = Phase.RUNNING, podMode = true)
        assertEquals(PanelType.DASH, PodLook.panelType(dashRun, podInUse = true))
        assertEquals(PanelType.POD, PodLook.panelType(podRun, podInUse = false))
        assertEquals("the card mode's run is the dash's, with the panel side of the dash", PanelType.DASH, PodLook.panelType(Projection(phase = Phase.RUNNING, card = true), podInUse = true))
        for (p in listOf(Projection(), dashRun, podRun, Projection(phase = Phase.PREPARING, podMode = true))) {
            for (podInUse in listOf(false, true)) {
                assertEquals(PodLook.podSide(p, podInUse), PodLook.panelType(p, podInUse) == PanelType.POD)
            }
        }
    }

    @Test
    fun `the main screen gives the drawing to the panel side only, and the side draws it with no disc behind it`() {
        val screen = main("ui/MainScreen.kt")
        assertTrue("the drawing is the panel of the mode in force", "val art = PodLook.panelType(p, state.podInUse)" in screen)
        assertTrue("the pod's side carries it", "PodLook.podKind(p), \"side_pod\", art)" in screen)
        assertTrue("and the dash's side too", "MainLook.dashKind(p), \"side_dash\", art)" in screen)
        assertTrue("Android Auto's side keeps the phone", "\"side_android_auto\")" in screen && "\"side_picture\")" in screen)
        val bridge = main("ui/components/Bridge.kt")
        assertTrue("StatusSide(panel.label, panel.value, panel.kind, R.drawable.ic_ms_two_wheeler, Modifier.weight(1f).fillMaxHeight(), panel.tag, panel.art)" in bridge)
        // Android Auto's side has its own drawing since 15/12/2026 (AndroidAutoSideArtTest), never the panel's.
        assertTrue("StatusSide(aa.label, aa.value, aa.kind, R.drawable.ic_ms_smartphone, Modifier.fillMaxSize(), aa.tag, phoneArt = true)" in bridge)
        val art = bridge.substringAfter("if (art != null) {").substringBefore("} else if (phoneArt) {")
        assertTrue(art, "painterResource(PanelArt.drawable(art, dark))" in art && "artTag(art)" in art)
        assertFalse("no disc behind the drawing", "CircleShape" in art || "background(" in art)
        assertTrue("the theme in force picks the variant", "val dark = LocalREauDark.current" in bridge)
        assertEquals("side_art_pod", com.reau.app.ui.components.artTag(PanelType.POD))
        assertEquals("side_art_dash", com.reau.app.ui.components.artTag(PanelType.DASH))
    }

    @Test
    fun `the pod's store is opened at the start of the app only in the pod mode, off the main thread`() {
        val app = main("REauApp.kt")
        val guard = "if (com.reau.app.service.SidesChoice.podMode(card = false) { settings }) {\n"
        assertTrue("the open is behind the pod mode's own check", guard in app)
        val block = app.substringAfter(guard).substringBefore("\n        }\n")
        assertTrue(block, "kotlin.concurrent.thread(name = \"pod-store\") { runCatching { com.reau.app.pod.PodStore.open(this) } }" in block)
        assertEquals("the store is opened nowhere else at the start", 1, Regex("""PodStore\.open""").findAll(app).count())
        // The screen's own opening stays (the activity made again in a process that began in the other mode), and it is the same store.
        assertTrue("if (podMode) withContext(Dispatchers.IO) { runCatching { PodStore.open(context.applicationContext) } }" in main("ui/PodFactsFollow.kt"))
    }
}
