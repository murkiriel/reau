package com.reau.app.ui

import com.reau.app.aa.JoystickProfile
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R32 (08/12/2026): the profile on the joystick page, read from its source (there is no Compose test on the JVM; the taps are JoystickScreenTest's, on a device), and the words
 * of the profiles in the four languages and the three FAQ pages.
 */
class JoystickProfileWiringTest {
    private val src = File("src/main")
    private fun source(path: String) = File(src, "java/com/reau/app/$path").readText()
    private fun strings(folder: String) = File(src, "res/$folder/strings.xml").readText()
    private fun text(folder: String, name: String) = Regex("""<string name="$name">([^<]*)</string>""").find(strings(folder))?.groupValues?.get(1)
    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
    private val screen get() = source("ui/JoystickScreen.kt")

    @Test
    fun `the profile card is the first thing on the page, above the tabs`() {
        val body = screen.substringAfter("fun JoystickScreen(")
        assertTrue(body.indexOf("ProfileCard(profile,") in 0 until body.indexOf("TabRail("))
        assertTrue("it opens the list of the three", screen.contains("choosingProfile = true") && screen.contains("val all = JoystickProfile.entries"))
        assertTrue("the page says it was changed against the profile's own preset", screen.contains("!profile.matches(settings.joystick)"))
    }

    @Test
    fun `picking a profile saves its page and the profile together and says so, and nothing else saves a profile`() {
        assertTrue(screen, screen.contains("onSettings(settings.copy(joystick = all[it].preset, joystickProfile = all[it]))"))
        assertTrue("the short notice", screen.contains("snackbar.showSnackbar(appliedText.format(profileNames.getValue(all[it])))"))
        val pick = screen.substringAfter("val all = JoystickProfile.entries").substringBefore("{ choosingProfile = false },")
        assertTrue("the profile in use closes the list and nothing else", "choosingProfile = false\n" in pick.substringBefore("if (all[it].replaces(profile)) {"))
        val guarded = pick.substringAfter("if (all[it].replaces(profile)) {", "").substringBefore("\n                    }\n")
        assertTrue(pick, "onSettings(" in guarded && "showSnackbar(" in guarded)
        assertEquals("nothing is saved outside the guard", 1, Regex("onSettings\\(").findAll(pick).count())
        assertEquals("only the page's own list writes the profile", 1, Regex("joystickProfile = ").findAll(screen).count())
        for (file in File(src, "java").walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "JoystickScreen.kt" }) {
            assertFalse("${file.name} chooses a profile outside the joystick page", file.readText().contains("copy(joystickProfile") || file.readText().contains("joystickProfile = JoystickProfile"))
        }
    }

    @Test
    fun `back to the default saves the preset of the profile in use, not the new install's page`() {
        val reset = screen.substringAfter("\"reset_joystick\"").substringBefore("})")
        assertTrue(reset, reset.contains("onSettings(settings.copy(joystick = profile.preset))"))
        assertFalse(reset, reset.contains("DEFAULT_JOYSTICK"))
    }

    @Test
    fun `a pick of one action does not change the profile`() {
        val pick = screen.substringAfter("{ picking = false; onSettings(").substringBefore(") }")
        assertTrue(pick, pick.contains("settings.copy(joystick = page.with(slot, actions[it]).encode())"))
        assertFalse(pick, pick.contains("joystickProfile"))
    }

    @Test
    fun `the profiles have a name, a line and a notice in the four languages, the notice with its one place for the name`() {
        for (folder in folders) {
            for (name in listOf(
                "joystick_profile_title", "joystick_profile_changed", "joystick_profile_applied", "joystick_profile_full", "joystick_profile_full_about",
                "joystick_profile_map_music", "joystick_profile_map_music_about", "joystick_profile_map_only", "joystick_profile_map_only_about", "joystick_media_hint",
            )) assertTrue("$folder: $name", !text(folder, name).isNullOrBlank())
            assertEquals("$folder: the notice says which profile", 1, Regex("%1\\\$s").findAll(text(folder, "joystick_profile_applied")!!).count())
        }
        assertEquals("Completo", text("values-pt", "joystick_profile_full"))
        assertEquals("Mapa e música, sem navegação", text("values-pt", "joystick_profile_map_music"))
        assertEquals("Só mapa com controle de mídia", text("values-pt", "joystick_profile_map_only"))
        assertEquals("(alterado)", text("values-pt", "joystick_profile_changed"))
    }

    @Test
    fun `the text under the media tab and the volume notice say the three things that make play-pause do nothing`() {
        val hint = text("values-pt", "joystick_media_hint")!!
        assertTrue(hint, "fora do Spotify" in hint && "“Tocar/pausar”" in hint && "abre o controle de mídia" in hint && "Com o aviso de volume ligado" in hint && "5 s" in hint)
        assertFalse("the map centre is no 'only' of a control", "só abre" in hint)
        assertTrue(text("values-pt", "volume_card")!!.contains("5 s o joystick só aceita volume"))
        assertTrue(text("values-pt", "help_music_text")!!.contains("“Tocar/pausar”") && text("values-pt", "help_music_text")!!.contains("“Botão central” da aba Mídia"))
        // The help of the music says the 5 s with its two conditions, in each language: it comes from the joystick's own volume taps, and only with the volume notice on (VolumeLock.enabled).
        val joystickAndNotice = mapOf(
            "values-pt" to listOf("joystick", "aviso ligado"), "values" to listOf("joystick", "volume notice on"), "values-es" to listOf("joystick", "aviso activado"),
            "values-it" to listOf("joystick", "avviso attivo"), "values-de" to listOf("Joystick", "eingeschaltetem Lautstärkehinweis"), "values-fr" to listOf("joystick", "indicateur de volume activé"),
            "values-hi" to listOf("जॉयस्टिक", "वॉल्यूम सूचना चालू"), "values-th" to listOf("จอยสติ๊ก", "เปิดการแจ้งระดับเสียง"), "values-in" to listOf("joystick", "pemberitahuan volume aktif"),
            "values-ko" to listOf("조이스틱", "볼륨 알림이 켜진"),
        )
        for ((folder, words) in joystickAndNotice) {
            val help = text(folder, "help_music_text")!!
            for (word in words) assertTrue("$folder: help_music_text says \"$word\": $help", help.contains(word))
            assertTrue("$folder: help_music_text has the 5 s", Regex("""(?<!\d)5(?!\d)""").containsMatchIn(help))
        }
        assertFalse("pt: the old line, with no condition", text("values-pt", "help_music_text")!!.contains("Mexeu no volume"))
        for (folder in folders) assertTrue("$folder: the 5 s", text(folder, "volume_card")!!.contains("5") && text(folder, "joystick_media_hint")!!.contains("5"))
    }

    @Test
    fun `each FAQ page has the two new questions of section 8, with the profiles' names as the app says them and the help links to the one about play-pause`() {
        val names = mapOf(
            "pt" to ("values-pt" to listOf("Completo", "Mapa e música, sem navegação", "Só mapa com controle de mídia")),
            "en" to ("values" to listOf("Full", "Map and music, no navigation", "Map only, with media control")),
            "es" to ("values-es" to listOf("Completo", "Mapa y música, sin navegación", "Solo mapa, con control multimedia")),
        )
        val docs = File("../docs").takeIf { it.isDirectory } ?: File("docs")
        for ((language, pair) in names) {
            val (folder, header) = pair
            val page = File(docs, "$language/faq.html").readText()
            val section = page.substringAfter("id=\"s8\"").substringBefore("id=\"s9\"")
            assertTrue("$language: s8-q10", section.contains("id=\"s8-q10\"") && section.contains("id=\"s8-q11\""))
            val profiles = section.substringAfter("id=\"s8-q10\"").substringBefore("id=\"s8-q11\"")
            for (name in header) assertTrue("$language: $name in the table of the profiles", profiles.contains("<th>$name</th>"))
            // The three headers are the app's own words.
            assertEquals("$language: the first is the app's", header[0], text(folder, "joystick_profile_full"))
            assertEquals("$language: the second is the app's", header[1], text(folder, "joystick_profile_map_music"))
            assertEquals("$language: the third is the app's", header[2], text(folder, "joystick_profile_map_only"))
        }
        assertEquals("s8-q11", Help.ALL.values.flatten().first { it.tag == "music" }.faq)
    }

    @Test
    fun `the page the profile writes is the table the FAQ shows, row by row`() {
        val docs = File("../docs").takeIf { it.isDirectory } ?: File("docs")
        val page = File(docs, "pt/faq.html").readText()
        val table = page.substringAfter("id=\"s8-q10\"").substringBefore("</table>")
        // The last two columns of the media rows, from the preset: music and volume.
        for (profile in listOf(JoystickProfile.MAP_AND_MUSIC, JoystickProfile.MAP_ONLY_MEDIA)) {
            assertTrue(profile.preset, profile.preset.contains("media.up.once=VOLUME_UP") && profile.preset.contains("media.center.once=PLAY_PAUSE"))
        }
        assertTrue(table, table.contains("<tr><td>Modo mapa, esquerda</td><td>Afastar</td><td>Afastar</td><td>Música anterior</td></tr>"))
        assertTrue(table, table.contains("<tr><td>Modo mapa, baixo</td><td>Anel de informações</td><td>Anel de informações</td><td>Tocar/pausar</td></tr>"))
        assertTrue(table, table.contains("<tr><td>Mídia, cima</td><td>Menu de apps</td><td>Aumentar volume</td><td>Aumentar volume</td></tr>"))
        assertTrue(table, table.contains("<tr><td>Mídia, centro</td><td>Confirmar</td><td>Tocar/pausar</td><td>Tocar/pausar</td></tr>"))
    }

    @Test
    fun `the FAQ about the music says the side waits in any player and in both modes, and that the map mode does not become the music mode`() {
        val docs = File("../docs").takeIf { it.isDirectory } ?: File("docs")
        val words = mapOf(
            "pt" to listOf("com ou sem o Spotify, em qualquer player", "do mesmo modo", "o modo mapa não vira modo música"),
            "en" to listOf("with or without Spotify, in any player", "of the same mode", "map mode does not become music mode"),
            "es" to listOf("con o sin Spotify, en cualquier reproductor", "del mismo modo", "el modo mapa no se vuelve modo música"),
        )
        for ((language, needed) in words) {
            val q8 = File(docs, "$language/faq.html").readText().substringAfter("id=\"s8-q8\"").substringBefore("id=\"s8-q9\"")
            for (word in needed) assertTrue("$language: $word", q8.contains(word))
            assertFalse("$language: the old promise that the map mode never changes", q8.contains("nunca muda") || q8.contains("never changes") || q8.contains("nunca cambia"))
        }
    }
}
