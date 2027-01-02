package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The help of each screen and the Help page (06/12/2026, the owner's approved texts): the questions are declared once ([Help.ALL]), the "?" of six screens and the Help page read them,
 * at most four to a screen, each with a title and one sentence in the four languages; the site links follow the app's language. The screens are read from their source, as the
 * other tests of this folder do (there is no Compose test on the JVM); the taps are HelpScreenTest's, on a device.
 */
class HelpTest {
    private val src = File("src/main")
    private fun source(path: String) = File(src, "java/com/reau/app/$path").readText()
    private fun strings(folder: String) = File(src, "res/$folder/strings.xml").readText()
    private fun text(folder: String, name: String) = Regex("""<string name="$name">([^<]*)</string>""").find(strings(folder))?.groupValues?.get(1)
    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")

    @Test
    fun `six screens have a help, in the order the page lists them, with at most four questions each in the dash mode, five on the Android Auto screen, and five in the pod mode, and the list is the only place that declares them`() {
        assertEquals(
            listOf("home", "aa", "joystick", "lock", "settings", "permissions"),
            HelpScreenId.entries.map { it.tag },
        )
        assertEquals(HelpScreenId.entries, Help.ALL.keys.toList())
        assertEquals(4, Help.MAX_PER_SCREEN)
        assertEquals("only the pod mode has the higher ceiling (the owner's D1)", 5, Help.MAX_PER_SCREEN_POD)
        for (screen in HelpScreenId.entries) {
            assertEquals("$screen", if (screen == HelpScreenId.AA_SCREEN) 5 else 4, Help.maxPerScreen(screen, pod = false))
            assertEquals("$screen in the pod mode", 5, Help.maxPerScreen(screen, pod = true))
        }
        for (screen in HelpScreenId.entries) {
            val questions = Help.of(screen)
            assertTrue("$screen has questions", questions.isNotEmpty())
            assertTrue("$screen has too many: ${questions.size}", questions.size <= Help.maxPerScreen(screen, pod = false))
            assertTrue("$screen has at most ${Help.MAX_PER_SCREEN_POD} in the pod mode", Help.of(screen, pod = true).size <= Help.MAX_PER_SCREEN_POD)
        }
        val tags = Help.ALL.values.flatten().map { it.tag }
        assertEquals("a tag is not repeated", tags.distinct(), tags)
        assertEquals("the 25 approved questions and the 8 of the pod", 33, tags.size)
        val declared = Regex("""HelpQuestion\("(\w+)", R\.string\.help_(\w+)_title, R\.string\.help_(\w+)_text""").findAll(source("ui/Help.kt")).toList()
        assertEquals("one line of the list for each question", tags.size, declared.size)
        for (d in declared) assertEquals("the title and the text of ${d.groupValues[1]} are named after it", listOf(d.groupValues[1], d.groupValues[1]), listOf(d.groupValues[2], d.groupValues[3]))
    }

    @Test
    fun `every question has a title and a text in the four languages, and no text is left of a question the list does not have`() {
        val tags = Help.ALL.values.flatten().map { it.tag }.toSet()
        for (folder in folders) {
            for (tag in tags) {
                assertTrue("$folder: title of $tag", !text(folder, "help_${tag}_title").isNullOrBlank())
                assertTrue("$folder: text of $tag", !text(folder, "help_${tag}_text").isNullOrBlank())
            }
            val named = Regex("""name="help_(\w+)_(?:title|text)"""").findAll(strings(folder)).map { it.groupValues[1] }.toSet()
            // The names of the other help texts that are not a question's: the page's, the screens' and the sheet's.
            val others = setOf("screen", "learn_more")
            // A common question may have words of its own for the pod mode: `help_<tag>_pod_title` / `help_<tag>_pod_text`, of a tag that is in the list.
            val podWords = (named - tags).filter { it.endsWith("_pod") && it.removeSuffix("_pod") in tags }.toSet()
            assertEquals("$folder: strings of no question: ${named - tags - podWords}", emptySet<String>(), (named - tags - podWords).filterNot { it in others }.toSet())
        }
    }

    @Test
    fun `the Portuguese texts are the approved ones, word for word`() {
        val approved = mapOf(
            "pocket" to ("Celular no bolso" to "Ligue o “Modo de bloqueio do REau” em Ajustes e toque em “Bloquear a tela” antes de guardar o celular."),
            "one_app" to ("Só um app de painel" to "Feche o outro app de painel antes de tocar em “Ligar”: só um usa o Wi-Fi da moto."),
            "frozen" to ("Imagem parou no painel" to "Em geral volta sozinha. Se não voltar, com a moto parada, desligue e ligue a chave."),
            "helmet" to ("Capacete antes do REau" to "Capacete Bluetooth não conecta? Conecte-o ao celular antes de tocar em “Ligar”."),
            "maps_not_waze" to ("Maps no lugar do Waze" to "O Android Auto não troca de app sozinho: toque no Waze na imagem desta tela."),
            "destination" to ("Pesquisar não funciona" to "Com a projeção ligada o Android Auto não deixa digitar. Escolha o destino no Waze ou no Google Maps do celular, ou fale pelo microfone."),
            // 22/12/2026, asked by the owner: no wallpaper on Android Auto, and always the dark theme.
            "aa_look" to ("Fundo e tema do Android Auto" to "Nas configurações do Android Auto, deixe sem papel de parede; no REau, use sempre Ajustes → Tema → “Escuro”. Assim o REau reconhece melhor cada tela."),
            "mask" to ("Tela escura: a Máscara" to "Ela escurece o que não chega ao vidro redondo do painel. Para usar o Android Auto no celular, desligue a “Máscara” no alto."),
            "notifications" to ("Notificações no painel" to "Desligue as notificações nas configurações do Android Auto (atalho “Android Auto” na tela inicial)."),
            "waze_zoom" to ("Zoom estranho no Waze" to "Desligue o zoom automático do Waze. No padrão, “Pra esquerda” afasta o mapa e “Pra direita” aproxima."),
            "joystick_profile" to ("Três perfis do joystick" to "No alto da página do Joystick, escolha “Completo”, “Mapa e música, sem navegação” ou “Só mapa com controle de mídia”. Cada um regrava os botões."),
            "fixed_buttons" to ("Botões que não mudam" to "No Modo mapa, “Pra cima” (Sair da navegação?) e “Botão central” são do painel. Confirmando, a imagem volta numa rota nova ou ao religar a moto."),
            // R32 (08/12/2026): the question about the music is now the one the owner said was a user's mistake ("play/pause does nothing"); the music card is told by the Media tab.
            "music" to ("Tocar/pausar não responde" to "No Modo mapa o centro só abre a mídia. Ponha “Tocar/pausar” no “Botão central” da aba Mídia. Volume no joystick, com aviso ligado: espere 5 s."),
            "screen_off" to ("Tela apagou no bolso" to "No bolso, o sensor de proximidade apaga a tela sem trancar o celular. Fora do bolso, ela acende."),
            "black_screen" to ("Tela toda preta" to "Sem sentir o bolso, o celular deixa a tela preta após 5 s no escuro. Para voltar, deslize o dedo em linha reta, bem longe."),
            "unlock" to ("Como sair do bloqueio" to "Pare a moto e arraste o círculo até o fim, em “Arraste para desbloquear”."),
            "power_button" to ("Botão de bloqueio do celular" to "Ele tranca o celular e o Android pode fechar o REau. O bloqueio do REau evita isso."),
            "profile" to ("Perfil A ou B" to "O perfil A é a imagem mais fluida; o B é mais leve para o Wi-Fi. Troca sozinho, pela manobra e pela velocidade, com rota ativa."),
            "fps" to ("Por que só 6 fps?" to "Acima de 6 o painel pisca a reserva e, a 12, ignora botões. Em “Ritmo do vídeo”, “Original+” (padrão) é mais leve; “REau”, mais fluido."),
            "no_dash_stop" to ("Desligar sozinho sem o painel" to "Com a moto desligada, o REau desliga a projeção sozinho após 5, 10 ou 20 min. “Sem limite” a mantém."),
            // The one the owner asked to adjust: on 0.5.0 the screen stops being lit again after 5 or 10 minutes without the dash, by "Desligar sozinho sem o painel".
            "lock_mode" to ("Modo de bloqueio do REau" to "Evita que o celular feche o REau. Sem o painel, a tela apaga após 5 min (10, se o desligamento for 20 min ou sem limite)."),
            "why_each" to ("Por que cada permissão?" to "Toque numa linha para ver o motivo. A internet só serve para clima e atualização; o resto fica entre celular e painel."),
            "battery" to ("Fora da otimização de bateria" to "Sem isso o Android pode pausar o REau com a tela apagada. Toque em “Deixar o REau fora da otimização”."),
            "brand_steps" to ("Passos da sua marca" to "Toque em “Não deixar o REau ser fechado: passos para o seu celular”. Xiaomi, Redmi, POCO, realme, OPPO e OnePlus têm passos próprios; as outras, gerais."),
            "closed" to ("Celular fechou o REau" to "Os passos diminuem a chance, não garantem. Trave o REau nos apps recentes (cadeado) e não limpe os apps."),
            // The pod mode's own (13/12/2026), written from the numbers of the pod's session (3 PIN tries, 2 minutes for the PIN, 30 minutes of search).
            "pod_pairing" to ("Parear com o Pod" to "Ligue o Pod e o Bluetooth, e toque em “Ligar”. O REau acha o Pod, pede o PIN na primeira vez e depois o lembra."),
            "pod_pin" to ("PIN do Pod" to "O Pod mostra um PIN na tela dele. Digite-o no cartão “PIN do Pod” da tela inicial, com até 3 tentativas e 2 min."),
            "pod_not_found" to ("Pod não encontrado" to "Ligue o Pod e o Bluetooth, chegue perto e desconecte o Pod de outro celular ou app. O REau procura por 30 min e depois desiste."),
            "pod_gave_up" to ("Pod não conectou" to "O REau desiste após 3 PINs recusados, 2 min sem PIN ou 30 min sem o Pod. Desligue e ligue o REau para tentar de novo."),
            "pod_bluetooth" to ("Permissão de Bluetooth" to "Libere Dispositivos por perto (Android 12 ou mais novo); no Android 10 e 11, a localização precisa. Sem isso o REau não acha o Pod."),
            "offline_route_pod" to ("Rota antes, mapa offline" to "Sem sinal no caminho? Ponha a rota antes de sair e baixe o mapa offline no Google Maps."),
            // 14/12/2026 (the pod's voice, E2): the sound is the phone's own, the assistant listens through the helmet's headset or the phone's microphone.
            "pod_sound" to ("Som e microfone" to "Música e voz da navegação tocam no celular e chegam ao capacete por Bluetooth. Fale pelo botão do microfone; sem capacete, o vento pode atrapalhar."),
            "destination_pod" to ("Digitar a busca na tela cheia" to "Toque na tecla de caixa com seta, no canto superior direito do teclado: abre o teclado do celular. Digite e busque; a tela cheia volta sozinha."),
        )
        assertEquals(approved.keys, Help.ALL.values.flatten().map { it.tag }.toSet())
        for ((tag, pair) in approved) {
            assertEquals("title of $tag", pair.first, text("values-pt", "help_${tag}_title"))
            assertEquals("text of $tag", pair.second, text("values-pt", "help_${tag}_text"))
        }
    }

    @Test
    fun `the names a text puts in quotes are the names the app itself shows, in each language`() {
        // The words of the other apps (Android Auto, Waze) and the one about the site are not the app's own strings.
        val ofOtherApps = setOf(
            "Android Auto", "Version", "Versão", "Versión", "Versi", "वर्शन", "เวอร์ชัน", "Start head unit server",
            "Démarrer serveur unité princ.", "Server für Infotainmentsystem starten", "Mulai server head unit", "मुख्य इकाई सर्वर प्रारंभ करें", "เริ่มเซิร์ฟเวอร์เครื่องเสียง",
        )
        for (folder in folders) {
            val all = Regex("""<string name="([^"]+)">([^<]*)</string>""").findAll(strings(folder)).associate { it.groupValues[1] to it.groupValues[2] }
            val shown = all.values.map { it.replace("\\'", "’") }.toSet()
            for (tag in Help.ALL.values.flatten().map { it.tag }) {
                val body = text(folder, "help_${tag}_text")!!
                for (quoted in Regex("“([^”]+)”").findAll(body).map { it.groupValues[1].replace("\\'", "’") }) {
                    val name = quoted.removeSuffix("?")
                    if (name in ofOtherApps) continue
                    assertTrue("$folder/help_${tag}_text: “$quoted” is no text of the app", shown.any { it == quoted || it == name || it.removeSuffix("?") == name })
                }
            }
        }
    }

    @Test
    fun `every link to the FAQ points at a section that is in the page of each language of the site`() {
        val docs = File("../docs").takeIf { it.isDirectory } ?: File("docs")
        val anchors = Help.ALL.values.flatten().mapNotNull { it.faq }
        assertTrue("some questions have a longer answer on the site", anchors.size >= 10)
        for (language in listOf("pt", "en", "es", "it", "de", "fr", "hi", "th", "id", "ko")) {
            val page = File(docs, "$language/faq.html").readText()
            for (anchor in anchors) assertTrue("$language/faq.html has id=\"$anchor\"", page.contains("id=\"$anchor\""))
        }
    }

    @Test
    fun `the links of the site follow the app's language, each of the ten having its own pages`() {
        assertEquals("https://murkiriel.github.io/reau/pt/faq.html", HelpLinks.faqUrl("pt"))
        assertEquals("https://murkiriel.github.io/reau/en/faq.html", HelpLinks.faqUrl("en"))
        assertEquals("https://murkiriel.github.io/reau/es/faq.html", HelpLinks.faqUrl("es"))
        assertEquals("https://murkiriel.github.io/reau/hi/faq.html", HelpLinks.faqUrl("hi"))
        assertEquals("https://murkiriel.github.io/reau/pt/install.html", HelpLinks.installUrl("pt"))
        assertEquals("https://murkiriel.github.io/reau/hi/install.html", HelpLinks.installUrl("hi"))
        assertEquals("https://murkiriel.github.io/reau/it/faq.html", HelpLinks.faqUrl("it"))
        assertEquals("a region does not matter", "https://murkiriel.github.io/reau/it/install.html", HelpLinks.installUrl("it-IT"))
        assertEquals("https://murkiriel.github.io/reau/es/install.html", HelpLinks.installUrl("es"))
        for (language in listOf("it", "de", "fr", "hi", "th")) assertEquals(language, language, HelpLinks.siteLanguage(language))
        assertEquals("a region and a case do not matter", "de", HelpLinks.siteLanguage("DE-at"))
        assertEquals("th", HelpLinks.siteLanguage("th-TH"))
        assertEquals("fr", HelpLinks.siteLanguage("fr-CA"))
        assertEquals("Android says \"in\" for Indonesian, the site's folder is \"id\"", "id", HelpLinks.siteLanguage("in"))
        assertEquals("id", HelpLinks.siteLanguage("in-ID"))
        assertEquals("id", HelpLinks.siteLanguage("id"))
        assertEquals("https://murkiriel.github.io/reau/id/faq.html#s6-q4", HelpLinks.faqUrl("in", "s6-q4"))
        assertEquals("a region and a case do not matter", "pt", HelpLinks.siteLanguage("PT-br"))
        assertEquals("an underscore does as well", "pt", HelpLinks.siteLanguage("pt_BR"))
        for (other in listOf("ina", "inh", "ita", "dee", "fra", "ptx", "kok")) assertEquals("the whole code is compared, not its first two letters: $other", "en", HelpLinks.siteLanguage(other))
        assertEquals("a language the app does not have goes to English", "en", HelpLinks.siteLanguage("ja"))
        assertEquals("https://murkiriel.github.io/reau/en/faq.html", HelpLinks.faqUrl("ja"))
        assertEquals("ko", HelpLinks.siteLanguage("ko"))
        assertEquals("https://murkiriel.github.io/reau/ko/install.html", HelpLinks.installUrl("ko-KR"))
        assertEquals("https://murkiriel.github.io/reau/ko/faq.html#s6-q4", HelpLinks.faqUrl("ko", "s6-q4"))
        assertEquals("en", HelpLinks.siteLanguage(""))
        assertEquals("a section is an anchor of the page", "https://murkiriel.github.io/reau/es/faq.html#s6-q4", HelpLinks.faqUrl("es", "s6-q4"))
    }

    @Test
    fun `the old tips are gone, and with them their texts in the four languages`() {
        assertFalse("TipsScreen.kt is gone", File(src, "java/com/reau/app/ui/TipsScreen.kt").exists())
        for (folder in folders) {
            val xml = strings(folder)
            assertFalse("$folder: a tip text is left", Regex("""name="tip_""").containsMatchIn(xml))
            assertFalse("$folder: the old title is left", xml.contains("name=\"tips_title\""))
        }
        for (file in File(src, "java").walkTopDown().filter { it.isFile && it.extension == "kt" }) {
            val body = file.readText()
            assertFalse("${file.name} still has a Tip", body.contains("Tips.ALL") || body.contains("R.string.tip_") || body.contains("onOpenTips"))
        }
    }

    @Test
    fun `the page is called Help in each language`() {
        assertEquals("Help", text("values", "help_title"))
        assertEquals("Ajuda", text("values-pt", "help_title"))
        assertEquals("Ayuda", text("values-es", "help_title"))
        assertEquals("मदद", text("values-hi", "help_title"))
        assertEquals("Aiuto", text("values-it", "help_title"))
        assertEquals("ความช่วยเหลือ", text("values-th", "help_title"))
        assertEquals("Hilfe", text("values-de", "help_title"))
        assertEquals("Aide", text("values-fr", "help_title"))
        assertEquals("Bantuan", text("values-in", "help_title"))
        assertEquals("도움말", text("values-ko", "help_title"))
    }

    @Test
    fun `the main screen's bar has the question mark and the lightbulb, and the lightbulb opens the Help page`() {
        val main = source("ui/MainScreen.kt")
        val bar = main.substringAfter("REauTopBar(brandLink = !extras.screenCovered, actions = {").substringBefore("})\n")
        assertTrue(bar, bar.contains("HelpAction(HelpScreenId.HOME, PodLook.podSide(p, state.podInUse))"))
        assertTrue(bar, bar.contains("extras.onOpenHelp"))
        assertTrue(bar, bar.contains("testTag(\"open_help\")"))
        assertTrue(bar, bar.contains("R.drawable.ic_ms_lightbulb"))
        assertTrue(bar, bar.contains("description = stringResource(R.string.help_title)"))
        val activity = source("MainActivity.kt")
        assertTrue(activity.contains("onOpenHelp = { nav.page = SettingsPage.HELP }"))
        assertTrue(activity.contains("SettingsPage.HELP -> com.reau.app.ui.HelpScreen(onBack, pod)"))
        assertTrue("the icons are there", File(src, "res/drawable/ic_ms_lightbulb.xml").isFile && File(src, "res/drawable/ic_ms_help.xml").isFile)
    }

    @Test
    fun `each of the other five screens has the question mark in its bar, for its own help`() {
        val bars = mapOf(
            "ui/AndroidAutoScreen.kt" to "HelpAction(HelpScreenId.AA_SCREEN)",
            "ui/JoystickScreen.kt" to "titleTag = \"joystick_title\") { HelpAction(HelpScreenId.JOYSTICK) }",
            "ui/SettingsScreen.kt" to "titleTag = \"settings_title\") { HelpAction(HelpScreenId.SETTINGS, pod) }",
            "ui/PermissionsScreen.kt" to "titleTag = \"permissions_title\") { HelpAction(HelpScreenId.PERMISSIONS, pod) }",
        )
        for ((file, wired) in bars) assertTrue("$file: $wired", source(file).contains(wired))
        // The screen of the Android Auto picture has the mask's chip too; the question mark comes after it.
        val aa = source("ui/AndroidAutoScreen.kt")
        assertTrue(aa.indexOf("mask?.let { MaskChip(it) }") in 0 until aa.indexOf("HelpAction(HelpScreenId.AA_SCREEN)"))
        // Each is its own screen's: nothing asks for another's.
        for (screen in HelpScreenId.entries) {
            val users = File(src, "java/com/reau/app/ui").listFiles { f -> f.extension == "kt" && "HelpScreenId.${screen.name}" in f.readText() }.orEmpty().map { it.name }
            assertTrue("$screen is used by a screen: $users", users.any { it !in setOf("Help.kt") })
        }
    }

    @Test
    fun `the lock screen has the question mark with its texts, and the sheet belongs to the screen so that it stays when they go`() {
        val lock = source("ui/ScreenLockScreen.kt")
        assertTrue(lock.contains("HelpButton("))
        assertTrue("the button is only with the texts", lock.contains("if (show) HelpButton("))
        assertTrue("the sheet is the screen's, outside the texts' `if`", lock.contains("if (helpOpen) HelpSheet(HelpScreenId.LOCK) { helpOpen = false }"))
        assertTrue("the screen stays lit and whole while the sheet is open", lock.contains("val noticeUp = repair || helpOpen") && lock.contains("rule.notice(noticeUp,"))
        assertTrue(lock.contains("val onlyTrack = faded && !noticeUp") && lock.contains("BlackOut(black && !noticeUp)"))
    }

    @Test
    fun `the sheet lists the screen's questions with their links, and closes with Entendi`() {
        val sheet = source("ui/HelpSheet.kt")
        assertTrue(sheet.contains("for (question in Help.of(screen, pod).filter { only == null || it.tag == only }) HelpQuestionBlock(question, pod)"))
        assertTrue(sheet.contains("REauSheet(onDismiss, \"help_sheet\")"))
        assertTrue(sheet.contains("HelpLinks.faqUrl(language, anchor)"))
        assertTrue(sheet.contains("question.faq?.let"))
        assertTrue(sheet.contains("\"help_sheet_ok\""))
        assertTrue("the tap on a link of the site is handed to Android, whatever may fail", sheet.contains("runCatching { uri.openUri("))
    }

    @Test
    fun `the page lists every question by screen from the same list, with the first steps button and the FAQ link`() {
        val page = source("ui/HelpScreen.kt")
        assertTrue(page.contains("REauTopBar(stringResource(R.string.help_title), onBack, titleTag = \"help_title\")"))
        assertTrue(page.contains("for (screen in HelpScreenId.entries)"))
        assertTrue(page.contains("val questions = Help.of(screen, pod)") && page.contains("for (question in questions)"))
        assertTrue(page.contains("\"help_first_steps\"") && page.contains("FirstStepsSheet({ steps = false }, pod)"))
        assertTrue(page.contains("HelpLinks.faqUrl(language)") && page.contains("\"help_faq\""))
        assertTrue(page.contains("MaterialTheme.shapes.large") && page.contains("MaterialTheme.colorScheme.surfaceContainer"))
        assertEquals("Ver o FAQ completo no site", text("values-pt", "help_faq_link"))
        assertEquals("Ver os primeiros passos", text("values-pt", "help_first_steps_button"))
        assertEquals("Respostas curtas, tela por tela. As mesmas do “?” que fica no alto de várias telas.", text("values-pt", "help_intro"))
    }

    @Test
    fun `the help is in the release build too, not only in the debug one`() {
        for (name in listOf("Help.kt", "HelpScreen.kt", "HelpSheet.kt", "FirstStepsCard.kt", "MainScreen.kt")) {
            assertFalse("$name is behind the debug flag", source("ui/$name").contains("BuildConfig.DEBUG"))
        }
        val wiring = source("MainActivity.kt").lines().filter { "HELP" in it }
        assertTrue(wiring.toString(), wiring.none { "DEBUG" in it })
    }

    @Test
    fun `the public texts of the help, the first steps and the update check name no firmware and none of the words kept below as hashes`() {
        // The words that the public repository must not carry are kept here as the SHA-256 of their lower-case text and their length, never in the clear.
        val forbidden = mapOf(
            "8792c39bd79f0d06b065833cbce7d0bf4c6dce32cbe443145e401fb2bb00e789" to 11,
            "38f0346a0b609207168b60df922db47247e4a0907e72049da28eae9b29cd79e4" to 12,
            "fd0ff390443eca2e4bb6f16b1fd9fdd485dae78b63fa70385e5ca403581f0de2" to 11,
            "b9c00f046d564717a7e48e3fbc3c3b9524d48b43e7381fb65c92852440ad4691" to 11,
            "66db3ecdb51627d975027bf2b35775267ae4e89dc99578c6e62c4ea0e7733900" to 18,
            "fd879297d63220a1e2908e4c9209180472bc55e15be0af9733720dc3db531d5b" to 10,
            "a1e8a4a308dbcdb53eef25060079d344ecb2056add48809f8ebd05ecfa843af4" to 9,
            "c55c616f61516a5e5862a8f1ed4f3e3202bec4f32a960d3a48e8f00e2030280a" to 19,
        )
        fun sha(text: String) = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        fun hasForbidden(text: String, words: Map<String, Int> = forbidden): Boolean {
            val low = text.lowercase()
            return words.any { (hash, length) -> low.length >= length && (0..low.length - length).any { sha(low.substring(it, it + length)) == hash } }
        }
        // The scan itself, with a harmless word: found inside a text, in any case, and not found in another.
        val control = mapOf(sha("hello world") to 11)
        assertTrue(hasForbidden("Say Hello World again", control))
        assertFalse(hasForbidden("Say hello again", control))
        var scanned = 0
        for (folder in folders) {
            val xml = strings(folder)
            for (m in Regex("""<string name="((?:help|first_steps|update|notif_update)_[^"]+)">([^<]*)</string>""").findAll(xml)) {
                scanned++
                assertFalse("$folder/${m.groupValues[1]}", hasForbidden(m.groupValues[2]))
                assertFalse("$folder/${m.groupValues[1]} names firmware", m.groupValues[2].contains("firmware", ignoreCase = true))
            }
        }
        assertTrue("it scanned the new texts of the update check too: $scanned", scanned > 4 * 60)
    }

    @Test
    fun `a title is of a few words and an answer is one or two sentences, in Portuguese`() {
        for (question in Help.ALL.values.flatten()) {
            val title = text("values-pt", "help_${question.tag}_title")!!
            val answer = text("values-pt", "help_${question.tag}_text")!!
            assertTrue("$title: ${title.split(" ").size} words", title.split(" ").size <= 6)
            assertTrue("$answer: ${answer.split(" ").size} words", answer.split(" ").size <= 26)
        }
    }
    @Test
    fun `the main screen's top bar draws the actions it is given, at its end`() {
        val bar = File(src, "java/com/reau/app/ui/components/TopBar.kt").readText().substringAfter("private fun MainBar(").substringBefore("\n}\n")
        assertTrue(bar, bar.contains("Modifier.align(Alignment.CenterEnd)"))
        assertTrue(bar, bar.contains("{ actions() }"))
    }

    @Test
    fun `the question about the search says in four languages that Android Auto blocks typing and to use Google Maps on the phone`() {
        // What a rider told on 26/11/2026: tapping search did nothing, and the destination set in Google Maps on the phone worked.
        val key = mapOf("values" to "does not let you type", "values-pt" to "não deixa digitar", "values-es" to "no deja escribir", "values-hi" to "टाइप करने नहीं देता", "values-it" to "non lascia scrivere", "values-th" to "ไม่ให้พิมพ์", "values-de" to "keine Eingabe zu", "values-fr" to "ne permet pas de saisir", "values-in" to "tidak mengizinkan mengetik", "values-ko" to "입력할 수 없습니다")
        for ((folder, phrase) in key) {
            val body = text(folder, "help_destination_text")!!
            assertTrue("$folder: $body", body.contains(phrase) && body.contains("Google Maps") && body.contains("Android Auto"))
        }
        assertEquals(HelpScreenId.AA_SCREEN, Help.ALL.entries.single { entry -> entry.value.any { it.tag == "destination" } }.key)
    }

    @Test
    fun `the questions page of each language answers the search that does nothing, right after the one about the destination in Waze`() {
        val docs = File("../docs").takeIf { it.isDirectory } ?: File("docs")
        val phrase = mapOf("en" to "does not let you type", "pt" to "não deixa digitar", "es" to "no deja escribir")
        for ((language, said) in phrase) {
            val page = File(docs, "$language/faq.html").readText()
            val answer = page.substringAfter("id=\"s6-q11\"").substringBefore("</article>")
            assertTrue("$language: the question is there", page.contains("id=\"s6-q11\"") && answer.contains(said) && answer.contains("Google Maps"))
            assertTrue("$language: after the Waze one", page.indexOf("id=\"s6-q3\"") in 0 until page.indexOf("id=\"s6-q11\""))
        }
    }

    @Test
    fun `the site and the readmes speak of the Help page and the question mark, not of the Tips page, its lightbulb tip list or its picture`() {
        val root = File("..").takeIf { File(it, "docs").isDirectory } ?: File(".")
        val help = mapOf("en" to "Help", "pt" to "Ajuda", "es" to "Ayuda")
        val old = mapOf("en" to "Tips page", "pt" to "página Dicas", "es" to "página Consejos")
        for ((language, word) in help) {
            val faq = File(root, "docs/$language/faq.html").readText()
            val index = File(root, "docs/$language/index.html").readText()
            assertTrue("$language/index says Help", index.contains(word) && index.contains("“?”"))
            assertTrue("$language/faq says Help, with the question mark", faq.contains("<strong>$word</strong>") && faq.contains("“?”"))
            for ((name, page) in mapOf("faq" to faq, "index" to index)) {
                assertFalse("$language/$name still names the old page", page.contains(old.getValue(language)) || page.contains("tips.jpg") || page.contains("tips_$language.jpg"))
            }
        }
        for (readme in listOf("README.md", "README.pt-br.md", "README.es.md")) {
            assertFalse("$readme quotes the old picture", File(root, readme).readText().contains("tips"))
        }
        assertTrue("the old pictures are gone", File(root, "docs/assets/img").listFiles { f -> f.name.startsWith("tips") }.orEmpty().isEmpty())
    }
}
