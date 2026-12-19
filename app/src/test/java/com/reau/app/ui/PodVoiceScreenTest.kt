package com.reau.app.ui

import com.reau.app.R
import com.reau.app.phone.HelmetMic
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

    private val here = HelmetMic.Presence.HERE
    private val none = HelmetMic.Presence.NONE
    private val unknown = HelmetMic.Presence.UNKNOWN

    @Test
    fun `the line's words are the wind's notice only with the voice on and a headset known not to be there`() {
        assertEquals(R.string.voice_gemini_sub_no_helmet, voiceSub(geminiOn = true, helmet = none))
        assertEquals(R.string.voice_gemini_sub, voiceSub(geminiOn = true, helmet = here))
        assertEquals("not known (Android 10 and 11): no notice", R.string.voice_gemini_sub, voiceSub(geminiOn = true, helmet = unknown))
        assertEquals("off: nothing listens", R.string.voice_gemini_sub, voiceSub(geminiOn = false, helmet = none))
        assertEquals(R.string.voice_gemini_sub, voiceSub(geminiOn = false, helmet = here))
    }

    @Test
    fun `the missing permission comes first in the line, and only with the voice on`() {
        for (helmet in listOf(here, none, unknown)) {
            assertEquals("on, no permission: $helmet", R.string.voice_gemini_sub_no_permission, voiceSub(geminiOn = true, helmet = helmet, microphoneGranted = false))
        }
        assertEquals("off: nothing is wanted of the microphone", R.string.voice_gemini_sub, voiceSub(geminiOn = false, helmet = here, microphoneGranted = false))
        assertEquals("the permission is there: the wind's notice", R.string.voice_gemini_sub_no_helmet, voiceSub(geminiOn = true, helmet = none, microphoneGranted = true))
        assertEquals("the default is the permission given", voiceSub(true, none, true), voiceSub(true, none))
    }

    @Test
    fun `the group asks the headset and the permission of the phone and the rows take them as plain answers`() {
        fun flat(path: String) = File("src/main/java/com/reau/app/$path").readText().replace(Regex("\\s+"), " ")
        val screen = flat("ui/SettingsScreen.kt")
        assertTrue(screen.contains("val rows = voiceRows(s, change, rememberHelmetMic(), rememberMicrophoneGranted())"))
        assertTrue("nothing is known by default: no notice", screen.contains("helmet: HelmetMic.Presence = HelmetMic.Presence.UNKNOWN, microphoneGranted: Boolean = true,"))
        assertTrue("the line's words come from the one choice", screen.contains("R.string.voice_gemini_title, voiceSub(s.gemini, helmet, microphoneGranted), R.string.voice_gemini_info, s.gemini, \"gemini\""))
        val state = flat("ui/HelmetMicState.kt")
        assertTrue("followed while the screen is on and given back", state.contains("audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))") && state.contains("audio.unregisterAudioDeviceCallback(callback)"))
        assertTrue("the permission is read again at each return to the screen", state.contains("if (event == Lifecycle.Event.ON_RESUME) granted = now()"))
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
        val wind = mapOf("values" to "wind", "values-pt" to "vento", "values-es" to "viento", "values-hi" to "हवा", "values-it" to "vento", "values-th" to "ลม", "values-de" to "Wind", "values-fr" to "vent", "values-in" to "angin", "values-ko" to "바람")
        for ((folder, word) in wind) {
            for (name in listOf("voice_gemini_sub_no_helmet", "voice_gemini_sub_no_permission", "help_pod_sound_text", "voice_gemini_info")) {
                val body = text(folder, name)
                assertTrue("$folder/$name exists", !body.isNullOrBlank())
                if (name != "voice_gemini_sub_no_permission") assertTrue("$folder/$name says the wind: $body", body!!.contains(word))
                if (folder != "values") assertNotEquals("$folder/$name is the English text", text("values", name), body)
            }
            assertTrue("$folder/help_pod_sound_title", !text(folder, "help_pod_sound_title").isNullOrBlank())
            // The line under the switch stays short: it is read at the bench, in one or two lines.
            assertTrue("$folder: ${text(folder, "voice_gemini_sub_no_helmet")}", text(folder, "voice_gemini_sub_no_helmet")!!.length <= 90)
        }
        assertEquals("Falta a permissão do microfone", text("values-pt", "voice_gemini_sub_no_permission"))
        assertEquals("Sem capacete conectado: vale o microfone do celular e o vento pode atrapalhar", text("values-pt", "voice_gemini_sub_no_helmet"))
    }
}
