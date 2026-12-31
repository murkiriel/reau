package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            "PodWindowWhile(orientation) { disobeyed = it }", "val notice = rememberPodNotice(disobeyed)", "PodScreenNotices(edge, barDp, pads, notice)",
            "PodKeyboardHint(edge, barDp, pads, waits = notice != null)",
        )
        has(
            "ui/PodScreenWindow.kt",
            "lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {\n            watcher.locked()", "PodRotationGuard.landscapeOf(size.x, size.y)",
            "val shared = activity?.isInMultiWindowMode == true", "val verdict = hold?.takeIf { it.held }?.let { watcher.look(orientation, readLandscape(view), shared) } ?: continue",
            "if (verdict == PodRotationGuard.Verdict.ASK_AGAIN) hold?.reask()", "tell(verdict != PodRotationGuard.Verdict.OBEYED)", "PodRotationWatch(orientation, hold, activity, view, onDisobeyed)",
        )
    }

    @Test
    fun `each notice closes by its button, and only the button takes a touch of the card`() {
        has(
            "ui/PodNotices.kt",
            "PodNoticeShown(stringResource(R.string.pod_rotation_ignored), \"pod_screen_rotation\") { rotationClosed = true }",
            "PodNoticeShown(fallbackText(it), \"pod_screen_fallback\") { fallbackClosed = true }",
            "PodNoticeShown(stringResource(R.string.headline_pod_waiting), \"pod_screen_waiting\", null)",
            "podNotice(disobeyed, rotationClosed, plan?.fallback == true, fallbackClosed, route, projection.pod, black != null)",
            "val black = rememberPodBlack(projection)",
            "PodNoticeShown(if (it.named) \"\${stringResource(R.string.side_label_android_auto)}: \$said\" else said, \"pod_screen_black\", null)",
            "LaunchedEffect(away) {\n        gone = false\n        if (away) {\n            delay(AA_GONE_AFTER_MS)\n            gone = true\n        }\n    }",
            "notice.close?.let { close ->\n            TextButton(close,",
            "return if (plan.orientation.landscape) said else said + \" \" + stringResource(R.string.pod_fallback_turn)",
            "val shown = plan?.takeIf { it.fallback } ?: return",
            "BasicText(\n            notice.text, Modifier.weight(1f, fill = false),", "autoSize = TextAutoSize.StepBased(",
        )
        val card = main("ui/PodNotices.kt").substringAfter("internal fun BoxScope.PodScreenNotices(")
        for (never in listOf("countsAsTouch()", "clickable", "pointerInput", "verticalScroll", "Surface(", "Card(")) {
            assertFalse("the card takes the touch: $never", never in card)
        }
        assertEquals("both new notices are said politely", 2, Regex("""liveRegion = LiveRegionMode\.Polite""").findAll(main("ui/PodNotices.kt")).count())
        has("ui/PodKeyboardHint.kt", "val up = podHintUp(show, waits)", "if (up && !counted)", "LaunchedEffect(up) {", "if (up) {\n        val room")
    }

    @Test
    fun `the reserve picture closed in one run is said again in the next`() {
        // podRunAtMs is stamped at each run of the pod mode (ProjectionMachinePodTest); keyed on it, the closing does not outlive the run.
        has("ui/PodNotices.kt", "var fallbackClosed by rememberSaveable(projection.podRunAtMs) { mutableStateOf(false) }")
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
