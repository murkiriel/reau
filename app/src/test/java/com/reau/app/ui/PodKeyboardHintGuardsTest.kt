package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Tripper Pod full screen's keyboard tip stays out of the picture's way (read from the code, the owner's rule of 12/2026): it is outside [BarLayout], so the picture's size is the window less the bar's
 * thickness as before; it is a small card of its own size, with no full-size layer, no pointer input over the picture and no touch consumed; the words are in the four languages; and the tip's turns are counted once.
 */
class PodKeyboardHintGuardsTest {
    private val main = File("src/main")
    private fun kotlin(path: String) = File(main, "java/com/reau/app/$path").readText()
    private fun strings(folder: String) = File(main, "res/$folder/strings.xml").readText()

    @Test
    fun `the tip is not part of the bar's layout or the picture's, so the picture's size is the window less the bar`() {
        val screen = kotlin("ui/PodAndroidAutoScreen.kt")
        // The layout of the picture and the bar is as it was.
        assertTrue("BarLayout(\n                    edge, barDp, pads," in screen)
        assertTrue("picture = { modifier -> PodSurface(modifier, holdsScreen) { w, h -> surface = w to h } }," in screen)
        assertTrue("picture(Modifier.fillMaxSize().padding(pictureGap(edge, thickness)))" in screen)
        val layout = screen.substringAfter("internal fun BarLayout(").substringBefore("\n}\n")
        assertFalse("the tip is not in the layout", "Hint" in layout)
        val inLayoutCall = screen.substringAfter("BarLayout(\n                    edge, barDp, pads,").substringBefore("\n                )")
        assertFalse("nor in its slots", "Hint" in inLayoutCall)
        // It is drawn after the layout, once, in the screen's own box.
        assertEquals(1, Regex("""PodKeyboardHint\(edge, barDp, pads, """).findAll(screen).count())
        assertTrue(screen.indexOf("PodKeyboardHint(edge, barDp, pads, ") > screen.indexOf("\n                )\n"))
        assertTrue("PodKeyboardHint(edge, barDp, pads, waits = notice != null)\n                if (back.asking) BackQuestion(back)" in screen)
        // The geometry files are untouched by the tip.
        assertFalse("Hint" in kotlin("ui/PodBarGeometry.kt"))
        assertFalse("Hint" in kotlin("ui/PodScreenWindow.kt"))
        assertFalse("the area the surface was made for is not the tip's business", "Hint" in kotlin("ui/PodScreenParts.kt"))
    }

    @Test
    fun `the tip is a small card of its own size that takes no touch outside itself and never touches the picture`() {
        val hint = kotlin("ui/PodKeyboardHint.kt")
        val body = hint.substringAfter("internal fun BoxScope.PodKeyboardHint(")
        assertTrue("it is placed in the screen's box by the edge, not made a full-size layer", "Modifier.align(Alignment.TopCenter)" in body)
        assertFalse("never in a corner: Android Auto's gear and clock are there", "Alignment.TopStart" in body || "Alignment.TopEnd" in body)
        for (never in listOf("fillMaxSize", "fillMaxWidth", "fillMaxHeight", "pointerInput", "blocksTouchBelow", "consume()", "PhonePreview", "PodTouch", "AndroidView", "SurfaceView", "WindowInsets", "requestedOrientation")) {
            assertFalse("the tip names $never", never in hint)
        }
        assertTrue("a width cap, so it is a card and not a bar", "widthIn(max = 320.dp)" in body)
        // Only the card itself is clickable, and it shows only while it is meant to.
        assertEquals(1, Regex("""\.clickable\(""").findAll(hint).count())
        assertTrue("if (up) {" in body)
        assertTrue("it lies beyond the bar's whole box, system bar's room included, never over the bar", "val room = barRoom(edge, thickness, pads) + GAP" in body)
        assertTrue("under the bar at its top edge, and at the picture's top (where Android Auto's keyboard never is) at the bottom edge", "PodOrientation.BarEdge.TOP -> Modifier.align(Alignment.TopCenter).padding(top = room)" in body && "PodOrientation.BarEdge.BOTTOM -> Modifier.align(Alignment.TopCenter).padding(top = pads.top + GAP)" in body)
        assertFalse("never at the bottom, where the keyboard's last row is", "Alignment.Bottom" in body)
        assertTrue("on its side, at the picture's top centre, beside the bar and not over it", "PodOrientation.BarEdge.LEFT -> Modifier.align(Alignment.TopCenter).padding(start = room, top = pads.top + GAP)" in body && "PodOrientation.BarEdge.RIGHT -> Modifier.align(Alignment.TopCenter).padding(end = room, top = pads.top + GAP)" in body)
    }

    @Test
    fun `the tip's turn is counted once, from an effect, only when the tip was seen, goes by itself, and got it turns it off for good`() {
        val hint = kotlin("ui/PodKeyboardHint.kt")
        assertTrue("shown while it has turns left, a read only", "var show by rememberSaveable { mutableStateOf(!store.over) }" in hint)
        assertEquals("the count is written in one place", 1, Regex("""store\.count\(\)""").findAll(hint).count())
        assertFalse("nothing is written while composing: the count is inside the lambda that the effect and the tap call", "mutableStateOf(store.count" in hint)
        assertTrue("an opening counts once", "if (!counted) {\n            counted = true\n            store.count()" in hint)
        assertTrue("it counts after the tip was on screen a while, with REau in front, from an effect", "lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {\n            delay(PodHintStore.SEEN_MS)\n            seen()" in hint)
        assertTrue("or at the tap on it", ".clickable(role = Role.Button) { seen(); show = false; help = true }" in hint)
        assertTrue("delay(PodHintStore.SHOWN_MS)" in hint)
        assertTrue("{ store.turnOff(); show = false }" in hint)
        assertTrue("HelpSheet(HelpScreenId.AA_SCREEN, pod = true, only = \"destination_pod\")" in hint)
        assertTrue("the question exists in the pod's help of that screen", Help.of(HelpScreenId.AA_SCREEN, true).any { it.tag == "destination_pod" })
        assertTrue(kotlin("service/PodHintStore.kt").contains("const val OPENINGS = 3"))
        assertTrue("the sheet shows only the question asked for", "Help.of(screen, pod).filter { only == null || it.tag == only }" in kotlin("ui/HelpSheet.kt"))
    }

    @Test
    fun `the tip's words are in the four languages and say the key of the keyboard that opens the phone's`() {
        val words = mapOf(
            "values" to listOf("Small keys?", "box and an arrow", "phone’s keyboard"),
            "values-pt" to listOf("Teclas pequenas?", "caixa com seta", "teclado do celular"),
            "values-es" to listOf("¿Teclas pequeñas?", "caja y una flecha", "teclado del teléfono"),
            "values-hi" to listOf("छोटी हैं?", "बॉक्स और तीर", "फ़ोन का कीबोर्ड"),
            "values-it" to listOf("Tasti piccoli?", "riquadro e una freccia", "tastiera del telefono"),
            "values-th" to listOf("ปุ่มเล็กไป?", "กล่องกับลูกศร", "แป้นพิมพ์ของโทรศัพท์"),
            "values-de" to listOf("Tasten zu klein?", "Kasten und Pfeil", "Tastatur des Handys"),
            "values-fr" to listOf("Touches trop petites", "une boîte et une flèche", "clavier du téléphone"),
            "values-in" to listOf("Tombolnya terlalu kecil?", "kotak dan panah", "keyboard ponsel"),
            "values-ko" to listOf("키가 작은가요?", "상자와 화살표", "휴대전화의 키보드"),
        )
        val texts = mutableSetOf<String>()
        for ((folder, needed) in words) {
            val text = Regex("""<string name="pod_hint_text">([^<]*)</string>""").findAll(strings(folder)).single().groupValues[1]
            for (word in needed) assertTrue("$folder: $text has $word", word in text)
            texts += text
            assertEquals("$folder has the button's words", 1, Regex("""<string name="action_understood">""").findAll(strings(folder)).count())
        }
        assertEquals("no language has another's text", 10, texts.size)
    }
}
