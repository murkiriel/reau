package com.reau.app.ui

import com.reau.app.ui.components.BesideOrBelowRule
import com.reau.app.ui.components.TabFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Big system fonts (the banca of 02/12/2026: font scale 2.0 on a 1080 by 2400 phone, 432 dp): the joystick card's name and badge, and the tabs, in the four languages at
 * every scale from 1.0 to 2.0 with a model of the text (a letter is 0.55 em wide, 0.62 in Devanagari, 1.0 in Hangul (a syllable fills its square: the safe side), the font grows linearly with its scale: wider and bigger than the
 * real one, the safe side; the app does the real measure, and [BesideOrBelowRuleTest] and [TabFitTest] hold the rules themselves).
 */
class WordSafeLayoutTest {
    private val languages = mapOf("values" to 0.55f, "values-pt" to 0.55f, "values-es" to 0.55f, "values-hi" to 0.62f, "values-it" to 0.55f, "values-th" to 0.55f, "values-de" to 0.55f, "values-fr" to 0.55f, "values-in" to 0.55f, "values-ko" to 1.0f)
    private val scales = listOf(1.0f, 1.15f, 1.3f, 1.5f, 1.75f, 2.0f)
    private val screenDp = 432f
    private val density = 2.5f

    private fun strings(dir: String): Map<String, String> =
        Regex("""<string name="([a-z_0-9]+)">(.*?)</string>""").findAll(File("src/main/res/$dir/strings.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }

    private fun words(text: String) = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** The width in px of [text] at [sp] (before the system's scale [scale]) with a letter of [em]. */
    private fun px(text: String, em: Float, sp: Float, scale: Float) = (text.length * em * sp * scale * density).toInt()

    private val cardRoomPx = ((screenDp - 2 * 16f - 2 * 1f - 2 * 16f) * density).toInt()

    /** The name and the badge of the joystick card, as the screen builds them (the badge in capitals, in the mono face, a letter 0.6 em wide). */
    private fun cards(dir: String): List<Pair<String, String>> {
        val s = strings(dir)
        val titles = listOf("left", "right", "up", "down", "center").map { s.getValue("joystick_control_$it") }
        val badges = listOf(s.getValue("joystick_mode_map"), s.getValue("joystick_mode_media")).map { it.uppercase() } +
            listOf("joystick_call_ringing", "joystick_call_in_call").map { "${s.getValue("joystick_mode_call")} · ${s.getValue(it)}".uppercase() }
        return titles.flatMap { t -> badges.map { t to it } }
    }

    @Test
    fun `the joystick card never has a word cut, beside the badge, or the badge under the name, in four languages from 1,0 to 2,0`() {
        for ((dir, em) in languages) for (scale in scales) for ((title, badge) in cards(dir)) {
            val widest = words(title).maxOf { px(it, em, 22f, scale) }
            val line = px(badge, 0.6f, 12f, scale)
            val plan = BesideOrBelowRule.plan(BesideOrBelowRule.Split.END_NATURAL, widest, words(badge).maxOf { px(it, 0.6f, 12f, scale) }, line, (8 * density).toInt(), cardRoomPx)
            if (plan.beside) {
                assertTrue("$dir '$title' beside '$badge' at $scale", widest + (8 * density).toInt() + plan.endPx <= cardRoomPx)
            } else {
                // Stacked, the name has the whole room and so has the badge.
                assertTrue("$dir '$title' stacked at $scale: its word is wider than the room", widest <= cardRoomPx)
                assertTrue("$dir '$badge' stacked at $scale: its word is wider than the room", words(badge).maxOf { px(it, 0.6f, 12f, scale) } <= cardRoomPx)
            }
        }
    }

    @Test
    fun `at the owner font of 1,15 the card keeps the badge beside the name, in every language`() {
        for ((dir, em) in languages) for ((title, badge) in cards(dir)) {
            val plan = BesideOrBelowRule.plan(
                BesideOrBelowRule.Split.END_NATURAL, words(title).maxOf { px(it, em, 22f, 1.15f) }, words(badge).maxOf { px(it, 0.6f, 12f, 1.15f) },
                px(badge, 0.6f, 12f, 1.15f), (8 * density).toInt(), cardRoomPx,
            )
            assertTrue("$dir '$title' / '$badge' went under at 1,15", plan.beside)
        }
    }

    @Test
    fun `at font 2,0 the portuguese name of the left control goes over its badge, as the banca saw it cut`() {
        val s = strings("values-pt")
        val widest = words(s.getValue("joystick_control_left")).maxOf { px(it, 0.55f, 22f, 2.0f) }
        val badge = s.getValue("joystick_mode_media").uppercase()
        assertTrue(!BesideOrBelowRule.plan(BesideOrBelowRule.Split.END_NATURAL, widest, 0, px(badge, 0.6f, 12f, 2.0f), (8 * density).toInt(), cardRoomPx).beside)
    }

    /** The tab rails of the app: label and line under it of each tab, per language. */
    private fun rails(dir: String): List<List<Pair<String, String?>>> {
        val s = strings(dir)
        fun tab(label: String, sub: String? = null) = s.getValue(label) to sub?.let { s.getValue(it) }
        return listOf(
            listOf(tab("joystick_mode_map"), tab("joystick_tab_media"), tab("joystick_mode_call")),
            listOf(tab("joystick_call_ringing"), tab("joystick_call_in_call")),
            listOf(tab("tab_nav", "tab_nav_sub"), tab("tab_apps", "tab_apps_sub")),
        )
    }

    @Test
    fun `the tabs of every rail have one size, every label on one line unless no size can, in four languages from 1,0 to 2,0`() {
        for ((dir, em) in languages) for (rail in rails(dir)) for (scale in scales) {
            val room = (TabFit.textRoomDp(screenDp - 32f, rail.size) * density).toInt()
            fun label(text: String, f: Float) = px(text, em * 1.04f, 14f * f, scale)
            fun sub(text: String, f: Float) = px(text, em, 13f * f, scale)
            val oneLine = { f: Float -> rail.all { label(it.first, f) <= room } }
            val wordsFit = { f: Float ->
                rail.all { (l, s) -> words(l).all { label(it, f) <= room } && words(s.orEmpty()).all { sub(it, f) <= room } }
            }
            val factor = TabFit.choose(oneLine, wordsFit)
            assertTrue("$dir $rail font $scale: factor $factor", factor in TabFit.FLOOR..1f)
            if (oneLine(TabFit.FLOOR)) assertTrue("$dir $rail font $scale: a label is not on one line at $factor", oneLine(factor))
            if (wordsFit(TabFit.FLOOR)) assertTrue("$dir $rail font $scale: a word is cut at $factor", wordsFit(factor))
        }
    }

    @Test
    fun `at the owner's font of 1,15 the tabs keep the usual size, in every language`() {
        for ((dir, em) in languages) for (rail in rails(dir)) {
            val room = (TabFit.textRoomDp(screenDp - 32f, rail.size) * density).toInt()
            val factor = TabFit.choose(
                { f -> rail.all { px(it.first, em * 1.04f, 14f * f, 1.15f) <= room } },
                { f -> rail.all { (l, s) -> words(l).all { px(it, em * 1.04f, 14f * f, 1.15f) <= room } && words(s.orEmpty()).all { px(it, em, 13f * f, 1.15f) <= room } } },
            )
            assertEquals("$dir $rail", 1f, factor, 0f)
        }
    }

    @Test
    fun `the joystick tabs Modo mapa, Midia and Chamada shrink together at font 2,0, as the banca saw them uneven`() {
        val labels = strings("values-pt").let { listOf(it.getValue("joystick_mode_map"), it.getValue("joystick_tab_media"), it.getValue("joystick_mode_call")) }
        val room = (TabFit.textRoomDp(screenDp - 32f, 3) * density).toInt()
        val factor = TabFit.choose({ f -> labels.all { px(it, 0.57f, 14f * f, 2.0f) <= room } }, { true })
        assertTrue("one size for the three, under the usual: $factor", factor < 1f && factor >= TabFit.FLOOR)
        assertTrue(labels.all { px(it, 0.57f, 14f * factor, 2.0f) <= room })
    }

    @Test
    fun `the screens use the rules`() {
        val joystick = File("src/main/java/com/reau/app/ui/JoystickScreen.kt").readText()
        assertTrue("the card's name and badge", joystick.contains("BesideOrBelow(\n            BesideOrBelowRule.Split.END_NATURAL"))
        assertTrue("no Row with a weighted title and the badge is left in the card", !joystick.contains("Text(title, style = MaterialTheme.typography.titleLarge, color = colors.onSurface, modifier = Modifier.weight(1f))"))
        val tabs = File("src/main/java/com/reau/app/ui/components/Sheets.kt").readText()
        assertTrue(tabs.contains("TabFit.choose("))
        assertTrue("the labels", tabs.contains("style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium).scaledBy(factor))"))
        assertTrue("and the lines under them", tabs.contains("style = MaterialTheme.typography.bodySmall.scaledBy(factor))"))
        assertTrue("one line is measured on the label", tabs.contains("wide(it.label, labelStyle.scaledBy(f)) <= room"))
        assertTrue("a word is measured in the label and in the line under it", tabs.contains("words(o.label).all { wide(it, labelStyle.scaledBy(f)) <= room }") &&
            tabs.contains("words(o.sub.orEmpty()).all { wide(it, subStyle.scaledBy(f)) <= room }"))
        assertTrue("one size for all the tabs: the label and its line", tabs.contains("subStyle.scaledBy(f)") && tabs.contains("labelStyle.scaledBy(f)"))
        assertTrue(tabs.contains("TabFit.textRoomDp(maxWidth.value, options.size)"))
        assertTrue("the room in pixels is rounded DOWN, as the test's own are: a word that fits by half a pixel would break", tabs.contains("TabFit.textRoomDp(maxWidth.value, options.size).dp.toPx().toInt()") && !tabs.contains("options.size).dp.roundToPx()"))
    }

    @Test
    fun `the rows with a text and a value or a count use the rule too`() {
        val dir = "src/main/java/com/reau/app/ui/"
        val value = File(dir + "components/ValueRow.kt").readText()
        assertTrue(value.contains("BesideOrBelowRule.Split.HALVES"))
        assertTrue("the value has no weight of its own: the rule gives it its half", !value.contains("Text(value, color = colors.onSurface, textAlign = TextAlign.End, modifier = Modifier.weight(1f), style = style)"))
        assertTrue(File(dir + "components/Steppers.kt").readText().contains("BesideOrBelowRule.Split.END_NATURAL"))
        assertTrue(File(dir + "PermissionsScreen.kt").readText().contains("BesideOrBelowRule.Split.END_NATURAL"))
    }

    @Test
    fun `the layout asks the texts for their widest word and their line`() {
        val layout = File("src/main/java/com/reau/app/ui/components/BesideOrBelowRule.kt").readText()
        assertTrue(layout.contains("first.minIntrinsicWidth(Constraints.Infinity)"))
        assertTrue(layout.contains("second.minIntrinsicWidth(Constraints.Infinity)"))
        assertTrue(layout.contains("second.maxIntrinsicWidth(Constraints.Infinity)"))
        assertTrue("stacked, the end is placed under the start", layout.contains("endPlaced.placeRelative(0, startPlaced.height + stack)"))
    }
}
