package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The home screen's shortcuts and the server's touch row say the pod's own words in the pod mode, in the four languages; the panel's words are as they were. */
class PodHomeTextsTest {
    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")

    private fun string(folder: String, name: String) =
        Regex("""<string name="$name">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(File("src/main/res/$folder/strings.xml").readText())?.groupValues?.get(1)

    private fun src(name: String) = File("src/main/java/com/reau/app/ui/$name").readText()

    @Test
    fun `the pod's subtitles exist in the four languages, differ from the panel's and speak of no panel nor of fitting`() {
        for (f in folders) for ((pod, panel) in listOf("tile_aa_screen_sub_pod" to "tile_aa_screen_sub", "tile_settings_sub_pod" to "tile_settings_sub", "web_touch_sub_pod" to "web_touch_sub")) {
            val text = string(f, pod)
            assertTrue("$f $pod", !text.isNullOrBlank())
            assertNotEquals("$f $pod", string(f, panel), text)
        }
        for (f in listOf("values", "values-pt", "values-es")) for (n in listOf("tile_aa_screen_sub_pod", "tile_settings_sub_pod")) {
            val text = string(f, n)!!.lowercase()
            for (bad in listOf("painel", "tablero", "dash", "encaix", "fit", "ajustar")) assertFalse("$f $n says $bad", bad in text)
        }
    }

    @Test
    fun `the panel's subtitles are as they were`() {
        assertEquals("View and fit the picture", string("values", "tile_aa_screen_sub"))
        assertEquals("Dash, picture, map", string("values", "tile_settings_sub"))
        assertEquals("Ver e encaixar a imagem", string("values-pt", "tile_aa_screen_sub"))
        assertEquals("Painel, imagem, mapa", string("values-pt", "tile_settings_sub"))
        assertEquals("Without this, the browser can only watch", string("values", "web_touch_sub"))
    }

    @Test
    fun `the pod's touch row says the choice is kept, in the four languages`() {
        assertEquals("Without this, the browser can only watch. It stays saved for next time.", string("values", "web_touch_sub_pod"))
        assertEquals("Sem isso, o navegador só olha. Fica guardado para as próximas vezes.", string("values-pt", "web_touch_sub_pod"))
        assertEquals("Sin esto, el navegador solo puede mirar. Queda guardado para las próximas veces.", string("values-es", "web_touch_sub_pod"))
        assertEquals("इसके बिना ब्राउज़र सिर्फ़ देख सकता है। यह अगली बार के लिए सहेजा रहता है।", string("values-hi", "web_touch_sub_pod"))
        assertEquals("Senza questo, il browser può solo guardare. Resta salvato per la volta dopo.", string("values-it", "web_touch_sub_pod"))
        assertEquals("ถ้าไม่เปิด เบราว์เซอร์จะดูได้อย่างเดียว ค่านี้จะถูกบันทึกไว้สำหรับครั้งหน้า", string("values-th", "web_touch_sub_pod"))
        assertEquals("Ohne das kann der Browser nur zusehen. Bleibt für das nächste Mal gespeichert.", string("values-de", "web_touch_sub_pod"))
        assertEquals("Sans cela, le navigateur peut seulement regarder. Reste enregistré pour la prochaine fois.", string("values-fr", "web_touch_sub_pod"))
        assertEquals("Tanpa ini, browser hanya bisa menonton. Tersimpan untuk lain kali.", string("values-in", "web_touch_sub_pod"))
        assertEquals("이것이 없으면 브라우저는 보기만 할 수 있습니다. 다음을 위해 저장됩니다.", string("values-ko", "web_touch_sub_pod"))
    }

    @Test
    fun `the home screen picks them by the pod side, and the touch row by the pod flag`() {
        val rows = src("MainShortcutRows.kt")
        assertTrue("val pod = podData != null" in rows)
        assertTrue("stringResource(if (pod) R.string.tile_aa_screen_sub_pod else R.string.tile_aa_screen_sub)" in rows)
        assertTrue("stringResource(if (pod) R.string.tile_settings_sub_pod else R.string.tile_settings_sub)" in rows)
        val parts = src("MainParts.kt")
        assertTrue("val podData = if (PodLook.podSide(state.projection, state.podInUse)) podDataTile(state.podFacts) else null" in parts)
        assertTrue("stringResource(if (podData != null) R.string.tile_aa_screen_sub_pod else R.string.tile_aa_screen_sub)" in parts)
        assertTrue("stringResource(if (podData != null) R.string.tile_settings_sub_pod else R.string.tile_settings_sub)" in parts)
        assertTrue("if (pod) R.string.web_touch_sub_pod else R.string.web_touch_sub" in src("WebSection.kt"))
    }

    @Test
    fun `the touch switch is the rider's in both modes - only the server's switch goes off at each start`() {
        val web = File("src/main/java/com/reau/app/web/WebSwitch.kt").readText()
        assertTrue("fun projectionEnded(settings: REauSettings): REauSettings = if (settings.webView) settings.copy(webView = false) else settings" in web)
        assertFalse("webTouch" in web.substringAfter("fun projectionEnded").substringBefore("fun atStart"))
    }
}
