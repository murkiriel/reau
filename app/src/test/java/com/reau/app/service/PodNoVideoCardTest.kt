package com.reau.app.service

import com.reau.app.aa.AaLinkState
import com.reau.app.service.ProjectionEvent.AndroidAutoVideo
import com.reau.app.service.ProjectionEvent.PodVideoSure
import com.reau.app.service.ProjectionEvent.PodWatched
import com.reau.app.ui.BatteryUi
import com.reau.app.ui.MainLook
import com.reau.app.ui.MainLook.Warning
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Tripper Pod's own "Android Auto has no picture" (the owner's decision 4 of 14/12/2026): a card, never a headline, that comes only when the silence is no passing thing ([PodVideoSure]) and someone
 * looked at the black picture ([PodWatched]); the dash mode's alarm is what it was.
 */
class PodNoVideoCardTest {
    private val pod = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE, podMode = true, pod = PodLink.READY, podWasReady = true)
    private val panel = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE, dash = DashLink.READY)

    private fun run(start: Projection, vararg events: ProjectionEvent): Projection = events.fold(start) { state, event -> ProjectionMachine.step(state, event).state }
    private fun cards(p: Projection) = MainLook.warnings(p, BatteryUi())

    @Test
    fun `a silence that REau may still solve is no alarm, and the Pod stays ready`() {
        val watching = run(pod, PodWatched(true), AndroidAutoVideo(true))
        assertTrue(watching.aaNoVideo)
        assertFalse(watching.podNoVideoAlarm)
        assertEquals(Headline.POD_READY, watching.headline)
        assertTrue(Warning.POD_NO_VIDEO !in cards(watching))
    }

    @Test
    fun `the silence that is sure and was looked at is a card, and the headline is still the Pod ready`() {
        val state = run(pod, PodWatched(true), AndroidAutoVideo(true), PodVideoSure(true))
        assertTrue(state.podNoVideoAlarm)
        assertEquals(Headline.POD_READY, state.headline)
        assertTrue(Warning.POD_NO_VIDEO in cards(state))
        assertTrue("the dash's card is not the pod's", Warning.NO_VIDEO !in cards(state))
        assertFalse(state.noVideoAlarm)
    }

    @Test
    fun `with no one looking there is no card, however sure the silence is`() {
        val state = run(pod, AndroidAutoVideo(true), PodVideoSure(true))
        assertFalse(state.podNoVideoAlarm)
        assertEquals(Headline.POD_READY, state.headline)
        assertTrue(Warning.POD_NO_VIDEO !in cards(state))
        // Looked at before the silence, then away before it: nobody saw it black.
        val away = run(pod, PodWatched(true), PodWatched(false), AndroidAutoVideo(true), PodVideoSure(true))
        assertFalse(away.podNoVideoAlarm)
    }

    @Test
    fun `looking after the silence began counts, and the card stays when the rider leaves the black screen`() {
        val late = run(pod, AndroidAutoVideo(true), PodVideoSure(true), PodWatched(true))
        assertTrue(late.podNoVideoAlarm)
        val left = run(late, PodWatched(false))
        assertTrue("the rider can read it back on the home screen", left.podNoVideoAlarm)
    }

    @Test
    fun `the picture coming or the end of the session takes the card and what it kept`() {
        val state = run(pod, PodWatched(true), AndroidAutoVideo(true), PodVideoSure(true), PodWatched(false))
        // AaReceiver says the silence is over in both cases.
        val over = run(state, AndroidAutoVideo(false))
        assertFalse(over.podNoVideoAlarm)
        assertFalse(over.aaNoVideo)
        assertFalse(over.podBlackSeen)
        assertFalse(over.podVideoSure)
        assertTrue(Warning.POD_NO_VIDEO !in cards(over))
        // The next session's silence, with no one looking and not yet sure, starts from nothing.
        assertFalse(run(over, AndroidAutoVideo(true), PodVideoSure(true)).podNoVideoAlarm)
    }

    @Test
    fun `a sure word without a silence, and a watcher word outside the pod mode, are nothing`() {
        assertFalse(run(pod, PodVideoSure(true)).podVideoSure)
        assertEquals(panel, run(panel, PodWatched(true)))
        assertEquals(panel, run(panel, PodVideoSure(true)))
        assertEquals(Projection(), run(Projection(), PodWatched(true)))
    }

    @Test
    fun `the card needs Android Auto's session up and the run going`() {
        val state = run(pod, PodWatched(true), AndroidAutoVideo(true), PodVideoSure(true))
        assertFalse(state.copy(androidAuto = AaLinkState.CONNECTING).podNoVideoAlarm)
        assertFalse(state.copy(phase = Phase.PREPARING).podNoVideoAlarm)
    }

    @Test
    fun `the dash's alarm is the same as ever and the pod mode never has it`() {
        val silent = run(panel, AndroidAutoVideo(true))
        assertTrue(silent.noVideoAlarm)
        assertEquals(Headline.ANDROID_AUTO_NO_VIDEO, silent.headline)
        assertFalse(silent.podNoVideoAlarm)
        assertTrue(Warning.POD_NO_VIDEO !in cards(silent))
        assertTrue(Warning.NO_VIDEO in cards(silent))
        val server = panel.copy(dash = DashLink.OFF, networkServer = true)
        assertTrue(run(server, AndroidAutoVideo(true)).noVideoAlarm)
        // The same flags in the pod mode: the headline alarm is the dash's alone.
        assertFalse(pod.copy(aaNoVideo = true, dash = DashLink.READY, networkServer = true).noVideoAlarm)
    }

    @Test
    fun `the card is wired to the sides and to the home screen`() {
        val main = "src/main/java/com/reau/app/"
        val sides = File(main + "service/PodSides.kt").readText()
        assertTrue("report(ProjectionEvent.AndroidAutoVideo(silent))" in sides)
        assertTrue("report(ProjectionEvent.PodWatched(now))" in sides)
        assertTrue("report(ProjectionEvent.PodVideoSure(it))" in sides)
        // The plan B's count comes after the grace's question: the failure that brings the plan B in is no reason to alarm, since the session is about to be asked again.
        assertTrue(sides.indexOf("silence.silent(silent)") in 0 until sides.indexOf("failed(fallback.silent()"))
        assertTrue("picture.previewShown || web != null && tuned.webView" in sides)
        assertTrue("picture.onPreviewShown = { handler.post { watchedChanged() } }" in sides)
        assertTrue("if (before.webView != settings.webView) handler.post { watchedChanged() }" in sides)
        assertTrue("handler.post { watchedChanged(force = true) }" in sides)
        assertTrue("handler.post { silence.cancel() }" in sides)
        assertTrue("Warning.POD_NO_VIDEO -> PodNoVideoWarning()" in File(main + "ui/MainParts.kt").readText())
        assertTrue("stringResource(R.string.aa_no_video_warning_pod)" in File(main + "ui/PodCardWarnings.kt").readText())
    }

    @Test
    fun `the pod's words are in the four languages and the system closed one keeps its number's place`() {
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$dir/strings.xml").readText()
            val no = Regex("""<string name="aa_no_video_warning_pod">([^<]+)</string>""").find(xml)?.groupValues?.get(1)
            assertTrue("$dir has aa_no_video_warning_pod", !no.isNullOrBlank())
            // It speaks of the Android Auto screen of the phone and of the Pod, never of the dash.
            for (dash in listOf("dash", "painel", "tablero", "डैश")) assertFalse("$dir names the dash: $dash", no!!.contains(dash, ignoreCase = true))
            val closed = Regex("""<string name="warn_system_closed_pod">([^<]+)</string>""").find(xml)?.groupValues?.get(1)
            assertTrue("$dir: warn_system_closed_pod holds %1\$s", closed != null && "%1\$s" in closed)
        }
    }
}
