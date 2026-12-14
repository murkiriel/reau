package com.reau.app.phone

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The log's line for the microphone of the assistant's voice: the kind of headset, never the name the rider gave it. */
class MicrophoneLineTest {
    @Test
    fun `the phone's own microphone is said as it always was`() {
        assertEquals("microphone: listening on the phone's own microphone", CallAudioRoute.microphoneLine(null))
    }

    @Test
    fun `a headset is said by its kind`() {
        val line = CallAudioRoute.microphoneLine(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        assertEquals("microphone: listening on a Bluetooth headset (${CallAudioRoute.deviceName(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)})", line)
    }

    @Test
    fun `the voice's code asks for the line by the kind, and the headset's name is nowhere in it`() {
        val voice = File("src/main/java/com/reau/app/phone/PhoneVoice.kt").readText()
        assertTrue(voice.contains("log(CallAudioRoute.microphoneLine(headset?.type))"))
        assertTrue("the name a rider gives a headset is personal", !voice.contains("productName"))
    }

    @Test
    fun `the time the microphone took and the time the headset link was held are said in milliseconds only`() {
        assertEquals("microphone: up in 840 ms (headset choice and recorder start)", CallAudioRoute.microphoneUpLine(840))
        assertEquals("microphone: headset link held 5200 ms", CallAudioRoute.headsetHeldLine(5200))
    }

    @Test
    fun `the voice's code writes the up time after the route line, and the held time after the headset is let go, both where they cannot stop what was always done`() {
        val voice = File("src/main/java/com/reau/app/phone/PhoneVoice.kt").readText()
        val open = voice.substringAfter("override fun open(): Boolean {").substringBefore("/** A recorder ready to start")
        assertTrue(open.indexOf("log(CallAudioRoute.microphoneLine(headset?.type))") in 0 until open.indexOf("runCatching { log(CallAudioRoute.microphoneUpLine(clockMs() - beganMs)) }"))
        assertTrue("the line that was always said stays as it was", open.contains("            log(CallAudioRoute.microphoneLine(headset?.type))\n"))
        val release = voice.substringAfter("private fun releaseHeadset()").substringBefore("private companion object")
        val taken = release.indexOf("val heldMs = clockMs() - routedAtMs")
        val letGo = release.indexOf("audio.clearCommunicationDevice()")
        val said = release.indexOf("runCatching { log(CallAudioRoute.headsetHeldLine(heldMs)) }")
        assertEquals("the line is said once, and only there", 1, Regex("headsetHeldLine").findAll(release).count())
        assertTrue("the time is read, the headset is let go, then it is said: $release", taken in 0 until letGo && letGo < said)
        assertTrue("the link's clock starts when it is asked, on both paths", Regex("routedAtMs = clockMs\\(\\)").findAll(voice).count() == 2)
    }
}
