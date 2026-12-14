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

    @Test
    fun `the settings tell the wind only with the voice on and no headset`() {
        assertTrue(HelmetMic.windWarning(geminiOn = true, helmetMic = false))
        assertFalse("a headset is there", HelmetMic.windWarning(geminiOn = true, helmetMic = true))
        assertFalse("the voice is off: nothing listens", HelmetMic.windWarning(geminiOn = false, helmetMic = false))
        assertFalse(HelmetMic.windWarning(geminiOn = false, helmetMic = true))
    }

    @Test
    fun `the ride log tells the wind only when the phone's own microphone listens and no headset is in sight`() {
        assertEquals(HelmetMic.NO_HELMET_LINE, HelmetMic.noticeLine(headsetType = null, helmetMic = false))
        assertNull("through a headset", HelmetMic.noticeLine(headsetType = AudioDeviceInfo.TYPE_BLUETOOTH_SCO, helmetMic = true))
        assertNull("the headset's choice failed but one is there: the route line already said which microphone it was", HelmetMic.noticeLine(headsetType = null, helmetMic = true))
        assertNull(HelmetMic.noticeLine(headsetType = AudioDeviceInfo.TYPE_BLE_HEADSET, helmetMic = false))
    }

    @Test
    fun `the line says the wind and no device's name`() {
        assertTrue(HelmetMic.NO_HELMET_LINE.contains("wind"))
        assertTrue(HelmetMic.NO_HELMET_LINE.startsWith("microphone: "))
        val code = File("src/main/java/com/reau/app/phone/HelmetMic.kt").readText()
        for (word in listOf(".productName", ".address", ".id)", "it.id")) assertFalse("the helmet's code reads $word", word in code)
    }

    @Test
    fun `the voice asks for the notice after the lines it always said, where it cannot keep the voice from opening`() {
        val voice = File("src/main/java/com/reau/app/phone/PhoneVoice.kt").readText()
        val open = voice.substringAfter("override fun open(): Boolean {").substringBefore("/** A recorder ready to start")
        val route = open.indexOf("log(CallAudioRoute.microphoneLine(headset?.type))")
        val up = open.indexOf("runCatching { log(CallAudioRoute.microphoneUpLine(clockMs() - beganMs)) }")
        val wind = open.indexOf("runCatching { HelmetMic.noticeLine(headset?.type, HelmetMic.read(context))?.let(log) }")
        assertTrue(open, route in 0 until up && up < wind)
        assertEquals("said once, and only where the voice is up", 1, Regex("noticeLine").findAll(voice).count())
    }
}
