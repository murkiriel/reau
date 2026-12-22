package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the Pod's new words and the lock of its position are drawn and wired, read from the code (the screens are not run on the JVM). */
class PodNoticesWiredTest {
    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()
    private fun has(path: String, vararg lines: String) {
        val code = main(path)
        for (line in lines) assertTrue("$path lost: $line", line in code)
    }

    @Test
    fun `the full screen watches the position, asks again and shows the notices`() {
        has(
            "ui/PodAndroidAutoScreen.kt",
            "PodWindowWhile(orientation) { disobeyed = it }", "PodScreenNotices(edge, barDp, pads, disobeyed)",
        )
        has(
            "ui/PodScreenWindow.kt",
            "if (hold?.held == true) {", "val shared = activity?.isInMultiWindowMode == true", "val verdict = guard.look(orientation, rotation, shared)",
            "if (verdict == PodRotationGuard.Verdict.ASK_AGAIN) hold.reask()", "tell(verdict != PodRotationGuard.Verdict.OBEYED)", "PodRotationWatch(orientation, hold, activity, view, onDisobeyed)",
        )
    }

    @Test
    fun `the notices are the ignored position, the reserve picture and the wait for the distance`() {
        has(
            "ui/PodNotices.kt",
            "if (disobeyed && !rotationClosed) Notice(stringResource(R.string.pod_rotation_ignored)",
            "plan?.takeIf { it.fallback && !fallbackClosed }?.let { Notice(fallbackText(it)",
            "if (route == PodRoute.WAITING_DISTANCE) Notice(stringResource(R.string.headline_pod_waiting)",
            "return if (plan.orientation.landscape) said else said + \" \" + stringResource(R.string.pod_fallback_turn)",
            "val shown = plan?.takeIf { it.fallback } ?: return",
            ".then(if (onClose != null) Modifier.countsAsTouch() else Modifier)",
        )
    }

    @Test
    fun `the main screen says the route in its headline and shows the reserve picture's card in the pod mode`() {
        has(
            "ui/MainScreen.kt",
            "val route by com.reau.app.pod.PodRouteNow.route.collectAsStateWithLifecycle()",
            "return stringResource(ScreenText.headline(p.headline, route))",
            "if (p.podMode && p.phase == Phase.RUNNING) PodFallbackWarning()",
        )
        has("service/PodSides.kt", "onRoute = PodRouteNow::set,", "PodRouteNow.set(PodRoute.NONE)")
    }

    @Test
    fun `the position is dimmed and said locked with the projection on, the row says it counts at the next Ligar, and the group says no map`() {
        has(
            "ui/PanelTypeUi.kt",
            "add { PodOrientationRow(s, change, locked = !enabled) }",
            "stringResource(if (locked) R.string.pod_orientation_locked else R.string.pod_orientation_next)",
            "tag = \"pod_orientation\", enabled = !locked,",
            "stringResource(R.string.pod_no_map)",
        )
        has("ui/components/SettingsRows.kt", "Segment(label, i == selected, optionTag, Modifier, enabled) { onSelect(i) }")
        has("ui/components/RowParts.kt", ".selectable(selected = chosen, enabled = enabled, role = Role.RadioButton, onClick = onClick)")
        has("MainActivity.kt", "save(com.reau.app.ui.keepPodOrientation(before, after, ProjectionService.projection.value.phase != Phase.STOPPED))")
    }

    @Test
    fun `the new words are in the ten languages, and the site says the videos are the Dash's and the small arrow may not come with Waze`() {
        val names = listOf(
            "pod_orientation_next", "pod_orientation_locked", "pod_no_map", "headline_pod_idle", "headline_pod_waiting", "pod_rotation_ignored",
            "pod_fallback_title", "pod_fallback_text", "pod_fallback_turn",
        )
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$dir/strings.xml").readText()
            for (name in names) assertTrue("$dir $name", Regex("<string name=\"$name\">[^<]+</string>").findAll(xml).count() == 1)
        }
        for (lang in listOf("de", "en", "es", "fr", "hi", "id", "it", "ko", "pt", "th")) {
            val pod = File("../docs/$lang/pod.html").readText()
            val faq = File("../docs/$lang/faq.html").readText().substringAfter("id=\"s17-q4\"").substringBefore("</article>")
            val install = File("../docs/$lang/install.html").readText().substringAfter("<p class=\"subs\"").substringBefore("</p>")
            assertTrue("$lang pod: Waze", "Waze" in pod.substringAfter("id=\"o-que-mostra\"").substringBefore("id=\"passo-a-passo\"").substringAfter("</ul>"))
            assertTrue("$lang faq: Waze", "Waze" in faq.substringAfter("</ul>"))
            assertTrue("$lang pod: the videos", "Tripper Dash" in pod.substringAfter("id=\"limites\""))
            assertTrue("$lang install: the videos", "Tripper Dash" in install)
        }
    }
}
