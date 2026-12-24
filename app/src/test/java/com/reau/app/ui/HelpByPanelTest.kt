package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The help by panel (the owner's decisions of 11/12/2026 and 13/12/2026): in the dash mode every screen lists exactly the questions it always had, in the same order; in the pod mode it lists the common
 * ones and the pod's own, up to five a screen; the question about the search is the dash's in the dash mode and the keyboard's key in the pod mode. The lists are written out in full, so a question that
 * moves from one mode to the other fails here.
 */
class HelpByPanelTest {
    private val src = File("src/main")
    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
    private fun strings(folder: String) = File(src, "res/$folder/strings.xml").readText()
    private fun text(folder: String, name: String) = Regex("""<string name="$name">([^<]*)</string>""").find(strings(folder))?.groupValues?.get(1)

    private fun tags(screen: HelpScreenId, pod: Boolean) = Help.of(screen, pod).map { it.tag }

    @Test
    fun `the dash mode lists, screen by screen, its 25 questions in their order`() {
        assertEquals(listOf("pocket", "one_app", "frozen", "helmet"), tags(HelpScreenId.HOME, false))
        assertEquals(listOf("maps_not_waze", "destination", "aa_look", "mask", "notifications"), tags(HelpScreenId.AA_SCREEN, false))
        assertEquals(listOf("waze_zoom", "joystick_profile", "fixed_buttons", "music"), tags(HelpScreenId.JOYSTICK, false))
        assertEquals(listOf("screen_off", "black_screen", "unlock", "power_button"), tags(HelpScreenId.LOCK, false))
        assertEquals(listOf("profile", "fps", "no_dash_stop", "lock_mode"), tags(HelpScreenId.SETTINGS, false))
        assertEquals(listOf("why_each", "battery", "brand_steps", "closed"), tags(HelpScreenId.PERMISSIONS, false))
        assertEquals("the call with no mode is the dash's", HelpScreenId.entries.map { tags(it, false) }, HelpScreenId.entries.map { Help.of(it).map { q -> q.tag } })
    }

    @Test
    fun `the pod mode lists the common questions and the pod's own, and none of the dash's`() {
        assertEquals(listOf("pod_pairing", "pod_pin", "pod_not_found", "pod_gave_up", "helmet"), tags(HelpScreenId.HOME, true))
        assertEquals(listOf("maps_not_waze", "destination_pod", "offline_route_pod", "pod_sound", "notifications"), tags(HelpScreenId.AA_SCREEN, true))
        assertEquals("the joystick is the dash's: its group is gone, and its offline-route advice is on the Android Auto screen", emptyList<String>(), tags(HelpScreenId.JOYSTICK, true))
        assertEquals("the lock screen is the dash's: nothing is left", emptyList<String>(), tags(HelpScreenId.LOCK, true))
        assertEquals("the lock mode and the dash's lines are the dash's: nothing is left", emptyList<String>(), tags(HelpScreenId.SETTINGS, true))
        assertEquals(listOf("why_each", "battery", "brand_steps", "closed", "pod_bluetooth"), tags(HelpScreenId.PERMISSIONS, true))
    }

    @Test
    fun `the ceiling is four a screen in the dash mode, five on the Android Auto screen, and five in the pod mode, and the pod mode needs the five on three screens`() {
        assertEquals("the dash mode keeps its four", 4, Help.maxPerScreen(HelpScreenId.HOME, pod = false))
        assertEquals("the Android Auto screen has one more", 5, Help.maxPerScreen(HelpScreenId.AA_SCREEN, pod = false))
        assertEquals("the pod mode has five", 5, Help.maxPerScreen(HelpScreenId.HOME, pod = true))
        for (screen in HelpScreenId.entries) {
            assertTrue("$screen dash", Help.of(screen, false).size <= Help.maxPerScreen(screen, false))
            assertTrue("$screen pod", Help.of(screen, true).size <= Help.maxPerScreen(screen, true))
        }
        assertEquals(setOf(HelpScreenId.HOME, HelpScreenId.AA_SCREEN, HelpScreenId.PERMISSIONS), HelpScreenId.entries.filter { Help.of(it, true).size == 5 }.toSet())
        assertEquals("in the dash mode only the Android Auto screen has the fifth", listOf(HelpScreenId.AA_SCREEN), HelpScreenId.entries.filter { Help.of(it, false).size > 4 })
    }

    @Test
    fun `every question is for one panel or for both, and the pod's are written for the pod`() {
        val all = Help.ALL.values.flatten()
        assertEquals(setOf("pod_pairing", "pod_pin", "pod_not_found", "pod_gave_up", "pod_bluetooth", "destination_pod", "offline_route_pod", "pod_sound"), all.filter { it.serves == Serves.POD }.map { it.tag }.toSet())
        assertEquals(setOf("helmet", "maps_not_waze", "notifications", "why_each", "battery", "brand_steps", "closed"), all.filter { it.serves == Serves.BOTH }.map { it.tag }.toSet())
        assertEquals("33 questions, 8 of the pod and 7 common", 33 - 8 - 7, all.count { it.serves == Serves.DASH })
        assertFalse("a dash question is not in the pod mode", HelpScreenId.entries.any { s -> Help.of(s, true).any { it.serves == Serves.DASH } })
        assertFalse("a pod question is not in the dash mode", HelpScreenId.entries.any { s -> Help.of(s, false).any { it.serves == Serves.POD } })
    }

    @Test
    fun `the pod's full screen asks the question about the keyboard, not the dash's about the search that does nothing`() {
        assertTrue("destination" in tags(HelpScreenId.AA_SCREEN, false) && "destination_pod" !in tags(HelpScreenId.AA_SCREEN, false))
        assertTrue("destination_pod" in tags(HelpScreenId.AA_SCREEN, true) && "destination" !in tags(HelpScreenId.AA_SCREEN, true))
        // The fact measured on the owner's phone (13/12/2026): the key at the top right of Android Auto's keyboard, beside the 0, opens the phone's keyboard; the search comes back to the map and the screen reopens by itself.
        val words = mapOf(
            "values" to listOf("top right", "phone’s keyboard", "comes back by itself"),
            "values-pt" to listOf("canto superior direito", "teclado do celular", "volta sozinha"),
            "values-es" to listOf("arriba a la derecha", "teclado del teléfono", "vuelve sola"),
            "values-hi" to listOf("ऊपर दाएँ कोने", "फ़ोन का कीबोर्ड", "अपने आप लौट"),
            "values-it" to listOf("in alto a destra", "tastiera del telefono", "torna da solo"),
            "values-th" to listOf("มุมขวาบน", "แป้นพิมพ์ของโทรศัพท์", "กลับสู่หน้าจอเต็มเอง"),
            "values-de" to listOf("oben rechts", "Tastatur des Handys", "von selbst zurück"),
            "values-fr" to listOf("en haut à droite", "clavier du téléphone", "revient tout seul"),
            "values-in" to listOf("kanan atas", "keyboard ponsel", "kembali sendiri"),
            "values-ko" to listOf("오른쪽 위", "휴대전화의 키보드", "저절로 돌아옵니다"),
        )
        for ((folder, needed) in words) {
            val body = text(folder, "help_destination_pod_text")!!
            for (word in needed) assertTrue("$folder: $body has $word", body.contains(word))
        }
        // The pod's screen opens its sheet in the pod mode.
        val screen = File(src, "java/com/reau/app/ui/PodAndroidAutoScreen.kt").readText()
        assertTrue(screen.contains("HelpSheet(HelpScreenId.AA_SCREEN, pod = true)"))
    }

    @Test
    fun `the pod's questions have a title and a text in the four languages, none the English one, and say the numbers of the pod's session`() {
        val tags = Help.ALL.values.flatten().filter { it.serves == Serves.POD }.map { it.tag }
        assertEquals(8, tags.size)
        for (tag in tags) {
            val english = text("values", "help_${tag}_text")!!
            for (folder in folders) {
                assertTrue("$folder/$tag title", !text(folder, "help_${tag}_title").isNullOrBlank())
                val body = text(folder, "help_${tag}_text")!!
                assertTrue("$folder/$tag text", body.isNotBlank())
                if (folder != "values") assertNotEquals("$folder/$tag is the English text", english, body)
            }
        }
        // 3 PIN tries, 2 minutes for the PIN, 30 minutes of search (pod/PodSession: MAX_PIN_TRIES, PIN_WAIT_MS, SEARCH_LIMIT_MS).
        for (folder in folders) {
            val pin = text(folder, "help_pod_pin_text")!!
            assertTrue("$folder: $pin", pin.contains("3") && pin.contains("2"))
            assertTrue("$folder: not found says 30", text(folder, "help_pod_not_found_text")!!.contains("30"))
            // The way to try again is to switch REau off and on, in the same words as the card of the main screen (sub_pod_gave_up), never a loose "it".
            val phrase = mapOf(
                "values" to "Switch REau off and on to try again", "values-pt" to "Desligue e ligue o REau para tentar de novo",
                "values-es" to "Apaga y vuelve a encender REau para intentar de nuevo", "values-hi" to "फिर कोशिश के लिए REau बंद करके चालू करें", "values-it" to "Disattiva e riattiva REau per riprovare", "values-th" to "ปิดแล้วเปิด REau ใหม่เพื่อลองอีกครั้ง",
                "values-de" to "Schalte REau aus und wieder ein, um es erneut zu versuchen", "values-fr" to "Désactivez puis réactivez REau pour réessayer", "values-in" to "Nonaktifkan lalu aktifkan REau untuk mencoba lagi",
                "values-ko" to "다시 시도하려면 REau를 껐다가 켜세요",
            ).getValue(folder)
            // The sentence may end with its full stop: "." or, in Hindi, the danda.
            assertTrue("$folder: help says it", text(folder, "help_pod_gave_up_text")!!.let { it.endsWith(phrase) || it.endsWith("$phrase.") || it.endsWith("$phrase।") })
            assertTrue("$folder: the card says it too", text(folder, "sub_pod_gave_up")!!.contains(phrase))
        }
        assertEquals(3, com.reau.app.pod.PodSession.MAX_PIN_TRIES)
        assertEquals(120_000L, com.reau.app.pod.PodSession.PIN_WAIT_MS)
        assertEquals(30 * 60_000L, com.reau.app.pod.PodSession.SEARCH_LIMIT_MS)
    }

    @Test
    fun `the portuguese texts of the pod say min the same way everywhere`() {
        for (tag in listOf("pod_pin", "pod_not_found", "pod_gave_up")) {
            val body = text("values-pt", "help_${tag}_text")!!
            assertFalse("$tag: $body", body.contains("minutos") || body.contains("minuto"))
        }
        assertTrue(text("values-pt", "help_pod_gave_up_text")!!.contains("Desligue e ligue o REau"))
    }

    @Test
    fun `a common question with the dash in its words has the pod's own words for the pod mode, and the dash mode keeps its own`() {
        val notifications = Help.ALL.getValue(HelpScreenId.AA_SCREEN).single { it.tag == "notifications" }
        assertEquals(notifications.title, notifications.titleFor(false))
        assertNotEquals(notifications.title, notifications.titleFor(true))
        assertEquals(notifications.text, notifications.textFor(true))
        val why = Help.ALL.getValue(HelpScreenId.PERMISSIONS).single { it.tag == "why_each" }
        assertEquals(why.text, why.textFor(false))
        assertNotEquals(why.text, why.textFor(true))
        assertEquals(why.title, why.titleFor(true))
        // The dash's words of these are what they were; the pod's say no "painel"/dash/joystick.
        assertEquals("Notificações no painel", text("values-pt", "help_notifications_title"))
        assertEquals("Toque numa linha para ver o motivo. A internet só serve para clima e atualização; o resto fica entre celular e painel.", text("values-pt", "help_why_each_text"))
        for (folder in folders) {
            for (name in listOf("help_notifications_pod_title", "help_why_each_pod_text", "applies_next_time_pod")) {
                val body = text(folder, name)!!.lowercase()
                assertTrue("$folder/$name", body.isNotBlank())
                for (word in listOf("painel", "dash", "tablero", "joystick", "dpi", "डैश", "जॉयस्टिक")) assertFalse("$folder/$name says $word: $body", body.contains(word))
            }
            if (folder != "values") assertNotEquals(text("values", "help_why_each_pod_text"), text(folder, "help_why_each_pod_text"))
        }
        // Each pod question of a screen draws the pod words: the sheet and the page hand the mode down.
        val sheet = File(src, "java/com/reau/app/ui/HelpSheet.kt").readText()
        assertTrue(sheet.contains("stringResource(question.titleFor(pod))") && sheet.contains("stringResource(question.textFor(pod))"))
        assertTrue(File(src, "java/com/reau/app/ui/HelpScreen.kt").readText().contains("stringResource(question.titleFor(pod))"))
        assertTrue(File(src, "java/com/reau/app/ui/SettingsScreen.kt").readText().contains("val text = if (pod) R.string.applies_next_time_pod else R.string.applies_next_time"))
    }

    @Test
    fun `the pod's texts name no other app, in any language`() {
        val banned = listOf("oficial", "official", "oficial", "fabricante", "manufacturer", "maker", "fabricant", "निर्माता", "आधिकारिक")
        for (folder in folders) {
            for (tag in Help.ALL.values.flatten().filter { it.serves == Serves.POD }.map { it.tag }) {
                for (part in listOf("title", "text")) {
                    val body = text(folder, "help_${tag}_$part")!!.lowercase()
                    for (word in banned) assertFalse("$folder/help_${tag}_$part says $word", body.contains(word))
                }
            }
        }
    }

    @Test
    fun `a screen with no question in the mode has no question mark and no group in the page, and the screens ask for the mode they are in`() {
        val action = File(src, "java/com/reau/app/ui/HelpSheet.kt").readText()
        assertTrue(action.contains("if (Help.of(screen, pod).isEmpty()) return"))
        assertTrue(action.contains("if (open) HelpSheet(screen, pod) { open = false }"))
        val page = File(src, "java/com/reau/app/ui/HelpScreen.kt").readText()
        assertTrue(page.contains("if (questions.isNotEmpty())"))
        // The main screen and the permissions page take the mode from PodLook.podSide, as the rest of the pod mode does.
        assertTrue(File(src, "java/com/reau/app/MainActivity.kt").readText().contains("SettingsPage.HELP -> com.reau.app.ui.HelpScreen(onBack, pod)"))
        assertTrue(File(src, "java/com/reau/app/MainScreens.kt").readText().contains("pod = com.reau.app.ui.PodLook.podSide(live.projection, live.settings.tripperPodInUse())"))
    }
}
