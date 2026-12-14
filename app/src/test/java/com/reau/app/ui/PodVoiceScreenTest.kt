package com.reau.app.ui

import com.reau.app.R
import com.reau.app.settings.REauSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the pod's voice shows the rider (the study of 14/12/2026, E2, with the owner's decisions of that day): the Voice group is in the Settings of the pod and not of the dash; with the voice on and
 * no helmet headset its line says the phone's microphone is used and the wind may disturb it; the help has the sound's question for the pod only. Texts in the four languages.
 */
class PodVoiceScreenTest {
    private fun text(folder: String, name: String) =
        Regex("""<string name="$name">([^<]*)</string>""").find(File("src/main/res/$folder/strings.xml").readText())?.groupValues?.get(1)

    @Test
    fun `the voice group is in the pod's settings with its line and not in the dash's`() {
        assertTrue(SettingsSection.VOICE in SettingsSection.of(pod = true))
        assertFalse(SettingsSection.VOICE in SettingsSection.of(pod = false))
        val rows = voiceRows(REauSettings(), {})
        assertEquals(listOf("gemini"), rows.forMode(pod = true).map { it.tag })
        assertTrue("the dash draws no line of this group", rows.forMode(pod = false).isEmpty())
    }

    @Test
    fun `the line's words are the wind's notice only with the voice on and no headset`() {
        assertEquals(R.string.voice_gemini_sub_no_helmet, voiceSub(geminiOn = true, helmetMic = false))
        assertEquals(R.string.voice_gemini_sub, voiceSub(geminiOn = true, helmetMic = true))
        assertEquals("off: nothing listens", R.string.voice_gemini_sub, voiceSub(geminiOn = false, helmetMic = false))
        assertEquals(R.string.voice_gemini_sub, voiceSub(geminiOn = false, helmetMic = true))
    }

    @Test
    fun `the group asks the headset of the phone and the rows take it as a plain answer`() {
        val screen = File("src/main/java/com/reau/app/ui/SettingsScreen.kt").readText()
        assertTrue(screen.contains("val rows = voiceRows(s, change, rememberHelmetMic())"))
        assertTrue("no notice where nothing is known", screen.contains("helmetMic: Boolean = true"))
        val state = File("src/main/java/com/reau/app/ui/HelmetMicState.kt").readText()
        assertTrue("followed while the screen is on and given back", state.contains("audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))") && state.contains("audio.unregisterAudioDeviceCallback(callback)"))
        assertTrue("the line's words come from the notice's choice", screen.contains("R.string.voice_gemini_title, voiceSub(s.gemini, helmetMic), R.string.voice_gemini_info"))
        assertFalse("no permission, no name, no address", listOf("BLUETOOTH_CONNECT", ".productName", ".address").any { it in state })
    }

    @Test
    fun `the help has the sound's question for the pod, on the Android Auto screen, and the dash does not see it`() {
        val question = Help.ALL.getValue(HelpScreenId.AA_SCREEN).single { it.tag == "pod_sound" }
        assertEquals(Serves.POD, question.serves)
        assertTrue(question in Help.of(HelpScreenId.AA_SCREEN, pod = true))
        assertFalse(question in Help.of(HelpScreenId.AA_SCREEN, pod = false))
        assertTrue("within the pod's ceiling", Help.of(HelpScreenId.AA_SCREEN, pod = true).size <= Help.MAX_PER_SCREEN_POD)
    }

    @Test
    fun `the notice and the help say the wind in every language and are not the English text`() {
        val wind = mapOf("values" to "wind", "values-pt" to "vento", "values-es" to "viento", "values-hi" to "हवा")
        for ((folder, word) in wind) {
            for (name in listOf("voice_gemini_sub_no_helmet", "help_pod_sound_text", "voice_gemini_info")) {
                val body = text(folder, name)
                assertTrue("$folder/$name exists", !body.isNullOrBlank())
                assertTrue("$folder/$name says the wind: $body", body!!.contains(word))
                if (folder != "values") assertNotEquals("$folder/$name is the English text", text("values", name), body)
            }
            assertTrue("$folder/help_pod_sound_title", !text(folder, "help_pod_sound_title").isNullOrBlank())
            // The line under the switch stays short: it is read at the bench, in one or two lines.
            assertTrue("$folder: ${text(folder, "voice_gemini_sub_no_helmet")}", text(folder, "voice_gemini_sub_no_helmet")!!.length <= 90)
        }
        assertEquals("Sem capacete conectado: vale o microfone do celular e o vento pode atrapalhar", text("values-pt", "voice_gemini_sub_no_helmet"))
    }
}
