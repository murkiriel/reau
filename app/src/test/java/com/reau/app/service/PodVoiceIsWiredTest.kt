package com.reau.app.service

import com.reau.app.settings.AppPermissions
import com.reau.app.settings.REauSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pod's voice and its measuring (the study of 14/12/2026, E0 and E1): the pod mode passes the assistant's voice to Android Auto behind the dash mode's own switch, writes the Bluetooth sound's
 * lines to the ride log while Android Auto runs, and asks for the microphone as the dash mode does. These are of the text of the sources (the places need a Context, an AudioManager or an
 * Activity, as in the other "...IsWired" tests); what each piece decides is held by the behaviour tests beside them (AaMicrophoneTest, MicrophoneStatsTest, MicrophoneLineTest, AudioDeviceLinesTest,
 * AppPermissionsTest, PodSidesTest) and what is announced to Android Auto by ServiceDiscoveryPodVideoTest and PanelModeGoldenTest.
 */
class PodVoiceIsWiredTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()
    private val sides = source("service/PodSides.kt")

    @Test
    fun `the pod passes the voice to Android Auto, behind the switch the dash mode uses, read at the start of the run`() {
        val options = sides.substringAfter("AaReceiver.Options(").substringBefore("    /** The network server, with the pod's picture and touch. */")
        assertTrue(options, "voice = { PhoneVoice(appContext, windNotice = true) { RideDiagnostics.log(\"aa\", it) } }.takeIf { settings.gemini }," in options)
        // The dash mode's own line, for the same switch.
        val live = source("service/LiveSides.kt")
        assertTrue("PhoneVoice(context) { RideDiagnostics.log(\"aa\", it) } }\n                    .takeIf { settings.gemini }" in live)
        assertTrue("the voice is the receiver's option, so a session makes one AaMicrophone for it", "val microphone = voice?.let { AaMicrophone(it(), transport::send" in source("aa/AaReceiver.kt"))
    }

    @Test
    fun `the pod still announces no sound sink, and the microphone is announced whatever the switch says`() {
        val on = PodSides.aaConfigOf(REauSettings(gemini = true))
        val off = PodSides.aaConfigOf(REauSettings(gemini = false))
        assertFalse(on.audio || on.media)
        assertEquals("the announcement does not follow the switch: the microphone is always in it", on, off)
        val discovery = source("aa/ServiceDiscoveryResponse.kt")
        assertFalse("the voice's switch is not read where Android Auto is told what the pod has", ".gemini" in discovery)
    }

    @Test
    fun `the Bluetooth sound is written to the ride log while Android Auto runs and given back when it stops`() {
        assertTrue("private val audioDeviceWatch = AudioDeviceWatch(appContext)" in sides)
        val start = sides.substringAfter("override fun startAndroidAuto() {").substringBefore("    override fun stopAndroidAuto()")
        assertTrue(start, start.indexOf("audioDeviceWatch.start()") in 0 until start.indexOf("receiver.start()"))
        val stop = sides.substringAfter("override fun stopAndroidAuto() {").substringBefore("    // The dash and its video are not part")
        assertTrue(stop, "try {\n            receiver.stop()\n            AaDialNow.stopped(dialNumber)\n        } finally {\n            audioDeviceWatch.stop()\n        }" in stop)
        // The pod's release runs the stop of Android Auto, so the watch is given back there too.
        assertTrue("stopAndroidAuto = ::stopAndroidAuto" in sides)
    }

    @Test
    fun `the watch says kinds and numbers only, never a device's name, address or id`() {
        val watch = source("service/AudioDeviceWatch.kt")
        for (word in listOf(".productName", ".address", ".id)", "it.id", "device.id")) assertFalse("the watch reads $word", word in watch)
        val facts = source("phone/AudioDeviceLines.kt").substringAfter("data class AudioDeviceFacts(").substringBefore("\n)")
        assertEquals(listOf("type", "sink", "sampleRates", "channelCounts", "encodings"), Regex("""val (\w+):""").findAll(facts).map { it.groupValues[1] }.toList())
    }

    @Test
    fun `the microphone permission is asked through the one decision, when the switch is turned on, in the dash and in the pod mode alike`() {
        val activity = source("MainActivity.kt")
        val hook = activity.substringAfter("private fun settingsChanged(before: REauSettings, after: REauSettings) {").substringBefore("// The detailed log follows its switch at once.")
        assertTrue(hook, "if (MicrophoneAsk.needed(before, after, this)) askForMicrophone.launch(Manifest.permission.RECORD_AUDIO)" in hook)
        assertTrue("the permission is read as it stands, for the microphone", "context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED" in source("settings/MicrophoneAsk.kt").replace(Regex("\\s+"), " "))
        val asks = hook.substringAfter("MicrophoneAsk.needed").substringBefore("// The detailed log")
        assertFalse("no mode in the way: the same hook serves both panels", "tripperPod" in asks || "podSide" in asks || "pod" in asks.lowercase())
        // Refused, the switch goes back off for both, by the same decision the JVM tests hold (MicrophoneAskTest).
        val refusal = activity.substringAfter("private val askForMicrophone")
        assertTrue("store.save(MicrophoneAsk.afterRefusal(store.load()))" in refusal)
        assertTrue("the dash's refusal line is the one it always wrote", "the microphone permission was refused: Gemini by the joystick stays off" in refusal)
        // Every settings change of the screens goes through the hook.
        assertTrue("val saveSettings: (REauSettings) -> Unit = { settings = saved(store, settings, it) }" in activity)
    }

    @Test
    fun `the pod's Ligar asks for the microphone with its other questions, and a refusal puts the voice back off before the projection starts`() {
        val activity = source("MainActivity.kt").replace(Regex("\\s+"), " ")
        assertTrue("podVoice = MicrophoneAsk.podVoiceWantedBy { SettingsStore.open(this).load() }, microphoneGranted = granted(StartAsks.MICROPHONE)," in activity)
        val answered = activity.substringAfter("private val askBeforeStart").substringBefore("// When Ligar's window was launched")
        assertTrue(answered, answered.indexOf("answers[StartAsks.MICROPHONE]?.let { if (!MicrophoneAsk.answeredAtStart(SettingsStore.open(this), it)) settingsVersion++ }") in 0 until answered.indexOf("ProjectionService.start(this)"))
        assertTrue("store.save(afterStartAnswer(store.load(), granted))" in source("settings/MicrophoneAsk.kt").replace(Regex("\\s+"), " "))
    }

    @Test
    fun `the microphone row is asked, counted as missing only with the switch on, and optional without it`() {
        val mic = AppPermissions.Row(AppPermissions.explain("android.permission.RECORD_AUDIO"), granted = false)
        assertEquals(AppPermissions.Kind.ASKED, mic.explained.kind)
        val on = AppPermissions.functionsOf(REauSettings(gemini = true))
        val off = AppPermissions.functionsOf(REauSettings(gemini = false))
        assertEquals(1, AppPermissions.missing(listOf(mic), sdk = 34, locationAllowed = false, functions = on))
        assertEquals(0, AppPermissions.missing(listOf(mic), sdk = 34, locationAllowed = false, functions = off))
        assertEquals(listOf("android.permission.RECORD_AUDIO"), AppPermissions.askAll(listOf(mic), 34, false, on))
        assertTrue(AppPermissions.askAll(listOf(mic), 34, false, off).isEmpty())
    }

    @Test
    fun `the texts of the microphone are in the four languages and none names the maker, an official thing or another app`() {
        val banned = listOf("oficial", "official", "fabricante", "manufacturer", "maker", "fabricant", "निर्माता", "आधिकारिक")
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val text = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("perm_microphone_why", "voice_gemini_info", "voice_gemini_sub", "voice_gemini_sub_no_helmet", "voice_gemini_sub_no_permission", "help_pod_sound_title", "help_pod_sound_text", "group_voice")) {
                val body = Regex("""<string name="$name">([^<]+)</string>""").find(text)?.groupValues?.get(1)
                assertTrue("$folder has $name", body != null)
                for (word in banned) assertFalse("$folder/$name says $word", body!!.lowercase().contains(word))
            }
        }
    }
}
