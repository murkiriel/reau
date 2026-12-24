package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The review of the app's help and tips (17/12/2026): what it found wrong, out of date or hard to read is fixed by this test, one fact at a time, in the ten languages where the fact is not
 * only a way of saying. The list of questions, the Portuguese words and the quoted names are [HelpTest]'s; the links to the FAQ are checked there too (every anchor exists in each page).
 */
class HelpRevisedTest {
    private val src = File("src/main")
    private val docs = File("../docs").takeIf { it.isDirectory } ?: File("docs")
    private val folders = mapOf(
        "pt" to "values-pt", "en" to "values", "es" to "values-es", "it" to "values-it", "de" to "values-de", "fr" to "values-fr", "hi" to "values-hi", "th" to "values-th", "id" to "values-in", "ko" to "values-ko",
    )

    private fun text(language: String, name: String): String =
        Regex("""<string name="$name">([^<]*)</string>""").find(File(src, "res/${folders.getValue(language)}/strings.xml").readText())?.groupValues?.get(1) ?: error("$language: no $name")

    private fun faq(language: String, id: String): String =
        Regex("""<article class="qa" id="$id">.*?</article>""", RegexOption.DOT_MATCHES_ALL).find(File(docs, "$language/faq.html").readText())?.value ?: error("$language: no $id")

    private fun question(tag: String) = Help.ALL.values.flatten().single { it.tag == tag }

    @Test
    fun `each link of the help leads to the answer that is about the same thing`() {
        assertEquals("the frozen picture goes to the map that froze (the video encoder), not to the bike that was switched off", "s18-q2", question("frozen").faq)
        assertEquals("s6-q7", question("black_screen").faq)
        assertEquals("the unlock is the lock screen's, like the pocket's black", "s6-q7", question("unlock").faq)
        assertEquals("the steps by brand have their answer, the list by symptom's first", "s18-q1", question("brand_steps").faq)
        assertEquals("the helmet has the answer written for it", "s18-q8", question("helmet").faq)
        assertEquals("s8-q10", question("joystick_profile").faq)
    }

    @Test
    fun `the joystick's help tells the three profiles in place of the offline route, and the offline route stays the pod's`() {
        val joystick = Help.of(HelpScreenId.JOYSTICK).map { it.tag }
        assertTrue(joystick.toString(), "joystick_profile" in joystick && "offline_route" !in joystick)
        assertEquals("the pod has no joystick page and keeps its own offline-route advice with the Android Auto screen", HelpScreenId.AA_SCREEN, Help.ALL.entries.single { e -> e.value.any { it.tag == "offline_route_pod" } }.key)
        for (language in folders.keys) {
            val folder = File(src, "res/${folders.getValue(language)}/strings.xml").readText()
            assertFalse("$language: the dash's offline-route texts are gone", folder.contains("name=\"help_offline_route_title\"") || folder.contains("name=\"help_offline_route_text\""))
            assertTrue("$language: the title is there", text(language, "help_joystick_profile_title").isNotBlank())
        }
        // The three names are the app's own, in each language, exactly as the page's profile titles say them (the commas inside two of them are why the text puts each between quotes).
        for (language in folders.keys) {
            val body = text(language, "help_joystick_profile_text")
            for (key in listOf("joystick_profile_full", "joystick_profile_map_music", "joystick_profile_map_only")) {
                val label = text(language, key)
                assertTrue("$language: $label in $body", body.contains(label))
            }
        }
        assertEquals("the profile titles of the page are the ones the text calls", "Só mapa com controle de mídia", text("pt", "joystick_profile_map_only"))
    }

    @Test
    fun `the permissions' help says to tap a line for its reason, not that each line already shows it`() {
        val old = mapOf(
            "pt" to "Cada linha diz o motivo", "en" to "Each line gives the reason", "es" to "Cada línea dice el motivo", "it" to "Ogni riga dà il motivo", "de" to "Jede Zeile nennt den Grund",
            "fr" to "Chaque ligne donne la raison", "hi" to "हर पंक्ति कारण बताती है", "th" to "แต่ละบรรทัดบอกเหตุผล", "id" to "Setiap baris memberi alasannya", "ko" to "각 줄에 이유가 나옵니다",
        )
        for ((language, said) in old) for (key in listOf("help_why_each_text", "help_why_each_pod_text")) assertFalse("$language/$key", text(language, key).contains(said))
        assertTrue(text("pt", "help_why_each_text").startsWith("Toque numa linha para ver o motivo."))
        assertTrue(text("en", "help_why_each_pod_text").startsWith("Tap a line to see its reason."))
    }

    @Test
    fun `the steps by brand name the six brands that have steps of their own and not the ones that only get the general steps`() {
        for (language in folders.keys) {
            val body = text(language, "help_brand_steps_text")
            for (brand in listOf("Xiaomi", "Redmi", "POCO", "realme", "OPPO", "OnePlus")) assertTrue("$language: $brand", body.contains(brand))
            for (other in listOf("Honor", "vivo", "Huawei", "iQOO")) assertFalse("$language: $other has the general steps, not its own", body.contains(other))
        }
        // What the page of steps does: Xiaomi and OPPO families have their own, vivo and Huawei the general ones.
        val guide = File(src, "java/com/reau/app/ui/KeepAliveGuide.kt").readText()
        assertTrue(guide.contains("fun hasSteps(brand: Brand): Boolean = brand == Brand.XIAOMI || brand == Brand.OPPO"))
    }

    @Test
    fun `the profile text says the video profile changes by the maneuver and by the speed, with an active route`() {
        val key = mapOf(
            "pt" to listOf("manobra", "velocidade"), "en" to listOf("maneuver", "speed"), "es" to listOf("maniobra", "velocidad"), "it" to listOf("manovra", "velocità"), "de" to listOf("Manöver", "Geschwindigkeit"),
            "fr" to listOf("manœuvre", "vitesse"), "hi" to listOf("मोड़", "रफ़्तार"), "th" to listOf("การเลี้ยว", "ความเร็ว"), "id" to listOf("manuver", "kecepatan"), "ko" to listOf("회전 지점", "속도"),
        )
        for ((language, words) in key) for (w in words) assertTrue("$language: $w", text(language, "help_profile_text").contains(w))
        // What decides it in the app: the distance to the next maneuver and the speed of the route (the two switches' own texts).
        assertTrue(text("pt", "maneuver_profile_info").contains("distância até a próxima manobra") && text("pt", "speed_profile_info").contains("velocidade da rota"))
    }

    @Test
    fun `the first step of the head unit server says it lasts until the phone restarts, in each language`() {
        val said = mapOf(
            "pt" to "vale até reiniciar o celular", "en" to "until the phone restarts", "es" to "hasta reiniciar el teléfono", "it" to "fino al riavvio del telefono", "de" to "bis zum Neustart des Handys",
            "fr" to "jusqu\\'au redémarrage du téléphone", "hi" to "रीस्टार्ट होने तक", "th" to "จนกว่าจะรีสตาร์ตโทรศัพท์", "id" to "sampai ponsel dimulai ulang", "ko" to "휴대전화를 다시 시작할 때까지",
        )
        for ((language, phrase) in said) assertTrue("$language: ${text(language, "first_steps_2")}", text(language, "first_steps_2").contains(phrase))
    }

    @Test
    fun `the music card is said to need a button of the map mode too, in the info and in the FAQ of each language`() {
        val infoPhrase = mapOf(
            "pt" to "Modo mapa", "en" to "Map mode", "es" to "Modo mapa", "it" to "Mappa", "de" to "Kartenmodus", "fr" to "Mode carte", "hi" to "मैप मोड", "th" to "โหมดแผนที่", "id" to "Mode peta", "ko" to "지도 모드",
        )
        for ((language, phrase) in infoPhrase) assertTrue("$language/dash_music", text(language, "dash_music").contains(phrase))
        // The FAQ says "modalità mappa" in Italian, where the app's joystick page calls the mode just "Mappa".
        for ((language, phrase) in infoPhrase + ("it" to "modalità mappa")) assertTrue("$language/s11-q3", faq(language, "s11-q3").lowercase().contains(phrase.lowercase()))
        // The code agrees: the map mode counts since the joystick's profiles.
        assertTrue(File(src, "java/com/reau/app/aa/JoystickBindings.kt").readText().contains("The map mode counts"))
    }

    @Test
    fun `the help says what the code does for the screen's lock, the pocket's dark and the mask`() {
        // The lock mode: the light stops after 5 minutes without the dash, 10 when the turn-off is 20 minutes or never.
        val keep = File(src, "java/com/reau/app/service/ScreenKeepPanel.kt").readText()
        assertTrue(keep.contains("const val SHORT_MS = 5 * 60_000L") && keep.contains("const val LONG_MS = 10 * 60_000L"))
        val lock = text("pt", "help_lock_mode_text")
        assertTrue(lock, lock.contains("5 min") && lock.contains("10") && lock.contains("20 min") && lock.contains("sem limite"))
        assertFalse("the old rule, left to the reader to work out", lock.contains("conforme"))
        // The pocket's dark: the plan B goes in after 5 s of dark and goes out by one long straight swipe.
        val dark = File(src, "java/com/reau/app/service/PocketDark.kt").readText()
        assertTrue(dark.contains("const val ENTER_AFTER_MS = 5_000L"))
        assertTrue(text("pt", "help_black_screen_text").contains("deslize o dedo em linha reta"))
        assertFalse(text("pt", "help_black_screen_text").contains("traço"))
        for (language in folders.keys) assertTrue("$language: s6-q7 has the pocket's dark", faq(language, "s6-q7").contains("60 %") || faq(language, "s6-q7").contains("60%"))
        // The mask: it is the one to turn off to use Android Auto on the phone (the app's own line says so).
        assertTrue(text("pt", "mask_help").contains("desligue-a"))
        assertTrue(text("pt", "help_mask_text").contains("Para usar o Android Auto no celular, desligue a “Máscara”"))
        assertEquals("Tela escura: a Máscara", text("pt", "help_mask_title"))
    }

    @Test
    fun `the map's crop is told in the left-hand note and in the FAQ as the code has it`() {
        val settings = File(src, "java/com/reau/app/settings/REauSettings.kt").readText()
        assertTrue(settings.contains("private const val DEFAULT_CROP = 75") && settings.contains("FitParams(Fit.CROP, DEFAULT_CROP, 96, 62, 0, 0)"))
        assertTrue(File(src, "java/com/reau/app/settings/LeftHandNavFit.kt").readText().contains("const val LEFT_HAND_CROP_X = 0"))
        for (language in folders.keys) {
            val answer = faq(language, "s7-q7")
            assertTrue("$language: 75 and x 96", answer.contains("75 %") && answer.contains("x 96") && answer.contains("x 0"))
            assertTrue("$language: the reset button is the app's own, by name", answer.contains(text(language, "fit_reset").replace("\\'", "’")))
        }
        val side = mapOf(
            "pt" to "borda esquerda", "en" to "left edge", "es" to "borde izquierdo", "it" to "bordo sinistro", "de" to "linken Rand", "fr" to "bord gauche", "hi" to "बाएँ किनारे", "th" to "ขอบซ้าย", "id" to "tepi kiri", "ko" to "왼쪽 가장자리",
        )
        for ((language, phrase) in side) assertTrue("$language: driving_side_info", text(language, "driving_side_info").contains(phrase))
    }

    @Test
    fun `the questions page names the home screen's side by the label the app shows, and puts the dash's question right after the terms`() {
        for (language in folders.keys) {
            val label = text(language, "side_label_dash").uppercase()
            assertTrue("$language: <strong>$label</strong>", faq(language, "s5-q1").contains("<strong>$label</strong>"))
            val step = faq(language, "s17-q2")
            assertFalse("$language: it no longer says the question comes at the first Turn on", Regex("""(first|primeiro|primer|primo|ersten|premier|पहली बार|ครั้งแรก|pertama|처음)[^<]{0,12}<strong>(Turn on|Ligar|Encender|Attiva|Einschalten|Activer|चालू करें|เปิด|Aktifkan|켜기)</strong>[^.]{0,40}(clean|limpa|limpia|pulita|sauberen|propre|नई|ใหม่|bersih|새로)""").containsMatchIn(step))
        }
        assertTrue(faq("pt", "s17-q2").contains("logo depois dos termos"))
        assertTrue(faq("en", "s17-q2").contains("right after the terms"))
    }

    @Test
    fun `the words of the warnings follow the app, with no port number, the maker masculine in Portuguese and the debug build a test version`() {
        for (language in folders.keys) assertFalse("$language: dash_taken_warning", Regex("""\b2002\b""").containsMatchIn(text(language, "dash_taken_warning")))
        for (language in folders.keys) assertFalse("$language: s5-q6 asks nothing of a port number", Regex("""\b2002\b""").containsMatchIn(faq(language, "s5-q6")))
        for (key in listOf("lock_notice_brand", "lock_notice_suggest")) assertFalse("pt/$key", Regex("""\b(da|desta|dessa) fabricante""").containsMatchIn(text("pt", key)))
        assertTrue(text("pt", "lock_notice_brand").contains("do fabricante") && text("pt", "lock_notice_suggest").contains("deste fabricante"))
        for (key in listOf("stats_title", "section_stats", "stats_overlay", "button_overlay", "fps_test_card_info", "record_video_info", "record_sessions_info")) {
            val body = text("pt", key)
            assertFalse("pt/$key", body.contains("build de debug") || body.contains("bitrate"))
        }
        assertTrue(text("pt", "stats_title").contains("taxa do vídeo") && text("pt", "record_video_info").contains("versão de teste"))
    }

    @Test
    fun `the intro does not say that every screen has the question mark, and the info of the maneuver ring and the encoder say what they do`() {
        val each = mapOf(
            "pt" to "cada tela", "en" to "each screen", "es" to "cada pantalla", "it" to "ogni schermata", "de" to "jedem Bildschirm", "fr" to "chaque écran", "hi" to "हर स्क्रीन", "th" to "แต่ละหน้าจอ", "id" to "setiap layar", "ko" to "각 화면",
        )
        for ((language, said) in each) assertFalse("$language: help_intro", text(language, "help_intro").contains(said))
        val place = text("pt", "info_ring_place_info")
        assertTrue(place, place.contains("se revezam") && place.contains("Com esta chave ligada") && place.contains("deixe-a desligada"))
        assertTrue(text("pt", "info_ring_info").contains("“Pra baixo”") && place.contains("“Pra baixo”"))
        val encoder = text("pt", "video_encoder_info")
        assertFalse(encoder, listOf("chip", "quadros-chave", "processador").any { encoder.contains(it) })
        assertTrue(encoder.contains("padrão nos celulares MediaTek"))
        val stop = text("pt", "no_dash_stop_info")
        assertFalse(stop, stop.contains("Com isto ligado"))
        assertTrue(stop.contains("Se você escolher um tempo"))
    }

    @Test
    fun `the lock mode's 5, 10 and 20 minutes and the video pace's 6 and 12 fps are told in each language (the code's numbers are checked in the pt test above)`() {
        val digits = { n: Int, body: String -> Regex("""(?<!\d)$n(?!\d)""").containsMatchIn(body) }
        for (language in folders.keys) {
            val lock = text(language, "help_lock_mode_text")
            for (n in listOf(5, 10, 20)) assertTrue("$language: help_lock_mode_text has $n: $lock", digits(n, lock))
            val fps = text(language, "help_fps_text")
            for (n in listOf(6, 12)) assertTrue("$language: help_fps_text has $n: $fps", digits(n, fps))
        }
    }

    @Test
    fun `the fixed buttons' text says the picture comes back on a new route or when the bike is turned on again, not only on a new route, in each language`() {
        val again = mapOf(
            "pt" to "ao religar a moto", "en" to "when the bike is turned on again", "es" to "al volver a encender la moto", "it" to "riaccendendo la moto", "de" to "beim erneuten Einschalten des Motorrads",
            "fr" to "en rallumant la moto", "hi" to "बाइक फिर चालू करने पर", "th" to "เปิดมอเตอร์ไซค์อีกครั้ง", "id" to "motor dinyalakan lagi", "ko" to "오토바이를 다시 켤 때",
        )
        for ((language, phrase) in again) assertTrue("$language: ${text(language, "help_fixed_buttons_text")}", text(language, "help_fixed_buttons_text").contains(phrase))
        assertFalse("pt: the old line, too strict", text("pt", "help_fixed_buttons_text").contains("só volta"))
    }

    @Test
    fun `no questions page calls the default wallpaper a test grid, the reset brings back the road at dusk, in each language`() {
        val grid = mapOf(
            "pt" to "grade de teste", "en" to "test grid", "es" to "cuadrícula de prueba", "it" to "griglia di prova", "de" to "Testgitter", "fr" to "grille de test", "hi" to "टेस्ट ग्रिड", "th" to "ตารางทดสอบ", "id" to "kisi uji", "ko" to "테스트 격자",
        )
        val road = mapOf(
            "pt" to "estrada ao entardecer", "en" to "road at dusk", "es" to "carretera al atardecer", "it" to "strada al tramonto", "de" to "Straße bei Sonnenuntergang", "fr" to "route au crépuscule",
            "hi" to "शाम की सड़क", "th" to "ถนนยามเย็น", "id" to "jalan saat senja", "ko" to "해 질 녘의 도로",
        )
        for (language in folders.keys) {
            val page = File(docs, "$language/faq.html").readText()
            assertFalse("$language: the FAQ says '${grid.getValue(language)}'", page.contains(grid.getValue(language)))
            assertTrue("$language: s7-q8 says the road at dusk", faq(language, "s7-q8").contains(road.getValue(language)))
        }
    }

    @Test
    fun `the helmet is still told to be connected before Turn on, and the FAQ explains it in each language`() {
        assertEquals("Capacete Bluetooth não conecta? Conecte-o ao celular antes de tocar em “Ligar”.", text("pt", "help_helmet_text"))
        for (language in folders.keys) {
            val answer = faq(language, "s18-q8")
            assertTrue("$language: it is a question with a bold word", answer.contains("<strong>") && answer.contains("Gemini"))
        }
    }
}
