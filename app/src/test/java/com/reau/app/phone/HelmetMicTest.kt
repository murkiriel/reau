package com.reau.app.phone

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The helmet and the wind (the owner's decision of 14/12/2026): without a Bluetooth headset the phone's microphone listens and the rider is told that the wind may disturb it; with one, nothing is
 * said. What counts as a headset, when the settings say it and when the ride log says it, all by behaviour; only kinds, never a name or an address.
 */
class HelmetMicTest {
    @Test
    fun `the kinds of headset the numbers stand for are the ones Android has`() {
        assertTrue(HelmetMic.present(listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)))
        assertTrue(HelmetMic.present(listOf(AudioDeviceInfo.TYPE_BLE_HEADSET)))
    }

    @Test
    fun `a headset is a helmet's microphone and nothing else is`() {
        assertFalse("no input at all", HelmetMic.present(emptyList()))
        assertFalse("the phone's own microphone", HelmetMic.present(listOf(AudioDeviceInfo.TYPE_BUILTIN_MIC)))
        assertFalse("a Bluetooth output for music only", HelmetMic.present(listOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)))
        assertFalse("a wired headset is not a helmet", HelmetMic.present(listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET)))
        assertTrue("one among others", HelmetMic.present(listOf(AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO)))
    }

    private val here = HelmetMic.Presence.HERE
    private val none = HelmetMic.Presence.NONE
    private val unknown = HelmetMic.Presence.UNKNOWN
    private val phoneMic = listOf(AudioDeviceInfo.TYPE_BUILTIN_MIC)

    @Test
    fun `from Android 12 the two lists settle it, a headset in either is there and none in both is known not to be`() {
        assertEquals(here, HelmetMic.presence(phoneMic, listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)))
        assertEquals(here, HelmetMic.presence(listOf(AudioDeviceInfo.TYPE_BLE_HEADSET), emptyList()))
        assertEquals(none, HelmetMic.presence(phoneMic, listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)))
        assertEquals(none, HelmetMic.presence(emptyList(), emptyList()))
    }

    @Test
    fun `on Android 10 and 11 no list of the call's devices exists, a headset seen is there, none seen is not known, never none`() {
        assertEquals(here, HelmetMic.presence(listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO), null))
        assertEquals(unknown, HelmetMic.presence(phoneMic, null))
        assertEquals(unknown, HelmetMic.presence(emptyList(), null))
    }

    @Test
    fun `the settings tell the wind only with the voice on and a headset known not to be there`() {
        assertTrue(HelmetMic.windWarning(geminiOn = true, helmet = none))
        assertFalse("a headset is there", HelmetMic.windWarning(geminiOn = true, helmet = here))
        assertFalse("not known: no notice (Android 10 and 11)", HelmetMic.windWarning(geminiOn = true, helmet = unknown))
        assertFalse("the voice is off: nothing listens", HelmetMic.windWarning(geminiOn = false, helmet = none))
        assertFalse(HelmetMic.windWarning(geminiOn = false, helmet = here))
    }

    @Test
    fun `the ride log tells the wind only when the phone's own microphone listens and no headset is known to be there`() {
        assertEquals(HelmetMic.NO_HELMET_LINE, HelmetMic.noticeLine(headsetType = null, helmet = none))
        assertNull("through a headset", HelmetMic.noticeLine(headsetType = AudioDeviceInfo.TYPE_BLUETOOTH_SCO, helmet = here))
        assertNull("the headset's choice failed but one is there: the route line already said which one it was", HelmetMic.noticeLine(headsetType = null, helmet = here))
        assertNull("not known", HelmetMic.noticeLine(headsetType = null, helmet = unknown))
        assertNull(HelmetMic.noticeLine(headsetType = AudioDeviceInfo.TYPE_BLE_HEADSET, helmet = none))
    }

    @Test
    fun `the pod asks for the notice and the dash's voice neither writes it nor asks Android a thing`() {
        var asked = 0
        val read = { asked++; none }
        assertNull("the dash mode: no line", HelmetMic.afterOpen(wanted = false, headsetType = null, read = read))
        assertEquals("the dash mode: Android is not asked", 0, asked)
        assertEquals("the pod mode: the line", HelmetMic.NO_HELMET_LINE, HelmetMic.afterOpen(wanted = true, headsetType = null, read = read))
        assertEquals(1, asked)
        assertNull("the pod mode with a headset: nothing", HelmetMic.afterOpen(wanted = true, headsetType = AudioDeviceInfo.TYPE_BLUETOOTH_SCO) { here })
    }

    @Test
    fun `only the pod's session switches the notice on, and the voice's default is off`() {
        fun flat(path: String) = File("src/main/java/com/reau/app/$path").readText().replace(Regex("\\s+"), " ")
        assertTrue("the pod switches it on", "voice = { PhoneVoice(appContext, windNotice = true)" in flat("service/PodSides.kt"))
        assertFalse("the dash's session never", "windNotice" in flat("service/LiveSides.kt"))
        assertTrue("off by default", "private val windNotice: Boolean = false," in flat("phone/PhoneVoice.kt"))
    }

    @Test
    fun `the line says the wind and no device's name`() {
        assertTrue(HelmetMic.NO_HELMET_LINE.contains("wind"))
        assertTrue(HelmetMic.NO_HELMET_LINE.startsWith("microphone: "))
        val code = File("src/main/java/com/reau/app/phone/HelmetMic.kt").readText()
        for (word in listOf(".productName", ".address", ".id)", "it.id")) assertFalse("the helmet's code reads $word", word in code)
    }

    @Test
    fun `the voice writes the notice after the lines it always said, where it cannot keep the voice from opening`() {
        val voice = File("src/main/java/com/reau/app/phone/PhoneVoice.kt").readText()
        val open = voice.substringAfter("override fun open(): Boolean {").substringBefore("/** A recorder ready to start").replace(Regex("\\s+"), " ")
        val route = open.indexOf("log(CallAudioRoute.microphoneLine(headset?.type))")
        val up = open.indexOf("runCatching { log(CallAudioRoute.microphoneUpLine(clockMs() - beganMs)) }")
        val wind = open.indexOf("runCatching { HelmetMic.afterOpen(windNotice, headset?.type) { HelmetMic.read(context) }?.let(log) }")
        assertTrue(open, route in 0 until up && up < wind)
        assertEquals("said once, and only where the voice is up", 1, Regex("afterOpen").findAll(voice).count())
    }
}
