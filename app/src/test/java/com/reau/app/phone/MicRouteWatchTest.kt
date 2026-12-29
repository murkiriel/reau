package com.reau.app.phone

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The watch of the microphone the recording really gets: on the headset, asked once more, or left as it is. */
class MicRouteWatchTest {
    private val sco = AudioDeviceInfo.TYPE_BLUETOOTH_SCO
    private val ble = AudioDeviceInfo.TYPE_BLE_HEADSET
    private val own = AudioDeviceInfo.TYPE_BUILTIN_MIC

    private var now = 1_000L
    private var routed: Int? = own
    private var asked = 0
    private var looks = 0
    private val lines = mutableListOf<String>()

    private fun watch(askAgain: () -> Unit = {}, type: Int = sco) = MicRouteWatch(
        type, askedAtMs = 1_000L, clockMs = { now },
        recording = recording({ looks++; routed }, { asked++; askAgain() }), log = { lines += it },
    )

    private fun recording(look: () -> Int?, again: () -> Unit) = object : MicRouteWatch.Recording {
        override fun routedType(): Int? = look()

        override fun askAgain() = again()
    }

    private fun MicRouteWatch.at(ms: Long) {
        now = ms
        check()
    }

    @Test
    fun `a headset that takes at once is said once and never looked at again`() {
        routed = sco
        val w = watch()
        w.at(1_020L)
        routed = own
        w.at(9_000L)
        w.closed()
        assertEquals(listOf("microphone: listening on a Bluetooth headset (BLUETOOTH_SCO) after 20 ms, asked once"), lines)
        assertEquals("nothing is asked of Android once the answer is known", 1, looks)
        assertEquals(0, asked)
    }

    @Test
    fun `a slow link is waited for and needs no second request`() {
        val w = watch(type = ble)
        w.at(1_500L)
        w.at(2_499L)
        assertTrue(lines.isEmpty())
        routed = ble
        w.at(2_600L)
        assertEquals(listOf("microphone: listening on a Bluetooth headset (BLE_HEADSET) after 1600 ms, asked once"), lines)
        assertEquals(0, asked)
    }

    @Test
    fun `not there after the wait, the headset is asked for once more and may then take`() {
        val w = watch()
        w.at(2_499L)
        assertEquals(0, asked)
        w.at(2_500L)
        assertEquals(1, asked)
        routed = sco
        w.at(2_900L)
        assertEquals(
            listOf(
                "microphone: still on BUILTIN_MIC after 1500 ms, asking for BLUETOOTH_SCO once more",
                "microphone: listening on a Bluetooth headset (BLUETOOTH_SCO) after 1900 ms, asked twice",
            ),
            lines,
        )
    }

    @Test
    fun `a headset that never takes is asked for twice only and the recording is left as it is`() {
        val w = watch()
        for (ms in 1_000L..20_000L step 20) w.at(ms)
        w.closed()
        assertEquals("never a third request", 1, asked)
        assertEquals(
            listOf(
                "microphone: still on BUILTIN_MIC after 1500 ms, asking for BLUETOOTH_SCO once more",
                "microphone: the headset did not take after 3000 ms and two requests, listening on BUILTIN_MIC",
            ),
            lines,
        )
    }

    @Test
    fun `the second wait counts from when the second request returned`() {
        val w = watch(askAgain = { now += 400 })
        w.at(2_500L)
        w.at(4_399L)
        assertEquals(1, lines.size)
        w.at(4_400L)
        assertEquals(2, lines.size)
    }

    @Test
    fun `a phone that does not say where it records is not taken for the headset`() {
        routed = null
        val w = watch()
        w.at(2_500L)
        w.at(4_000L)
        assertTrue(lines.last(), lines.last().endsWith("listening on none"))
        assertEquals(1, asked)
    }

    @Test
    fun `an exception from Android, asking or looking, never leaves the watch`() {
        val w = MicRouteWatch(sco, 1_000L, { now }, recording({ throw SecurityException("x") }, { throw IllegalStateException("y") }), { lines += it })
        w.at(2_500L)
        w.at(4_000L)
        assertEquals("microphone: the headset could not be asked for again (IllegalStateException)", lines[1])
        assertTrue(lines.last().startsWith("microphone: the headset did not take"))
    }

    @Test
    fun `closed before the answer is known, it says so once and asks nothing more`() {
        val w = watch()
        now = 1_700L
        w.closed()
        w.closed()
        w.at(9_000L)
        assertEquals(listOf("microphone: closed after 700 ms, before the headset took, asked once"), lines)
        assertEquals(0, asked)
        assertEquals(0, looks)
    }

    @Test
    fun `the input is the one of the same kind and address`() {
        assertEquals(2, MicRouteWatch.pickInput(listOf(own to "", sco to "A", sco to "B"), sco, "B"))
    }

    @Test
    fun `with another address or none, the only headset microphone there is is taken`() {
        assertEquals("another address", 1, MicRouteWatch.pickInput(listOf(own to "", sco to "other"), sco, "A"))
        assertEquals("an empty one", 1, MicRouteWatch.pickInput(listOf(own to "", ble to ""), ble, "A"))
        assertEquals("below Android 12, no address to match", 0, MicRouteWatch.pickInput(listOf(sco to "A", own to ""), sco, null))
        assertEquals("the other kind", 0, MicRouteWatch.pickInput(listOf(sco to "A"), ble, "A"))
    }

    @Test
    fun `two headset microphones and no match, or none at all, leave the choice to Android`() {
        assertNull(MicRouteWatch.pickInput(listOf(sco to "B", ble to "C"), sco, "A"))
        assertNull(MicRouteWatch.pickInput(listOf(own to "A"), sco, "A"))
        assertNull(MicRouteWatch.pickInput(emptyList(), sco, null))
    }

    private val voice = File("src/main/java/com/reau/app/phone/PhoneVoice.kt").readText().replace(Regex("\\s+"), " ")
    private fun body(from: String, to: String): String = voice.substringAfter(from).substringBefore(to)

    @Test
    fun `opening never waits for the link, and only a headset asked for is watched`() {
        val open = body("override fun open(): Boolean {", "/** A recorder ready to start")
        assertTrue("the thread that reads Android Auto's messages is never held", listOf("sleep", "await", "wait(", "join(", "CountDownLatch").none { it in voice })
        assertTrue(open, "watch = wanted?.let { MicRouteWatch(it.type, beganMs, clockMs, recording, log) }" in open)
        assertTrue("override fun routedType(): Int? = recorder?.routedDevice?.type" in voice)
        assertTrue("nothing left from the last listening", "asked = null val headset = preferHeadset()" in open)
    }

    @Test
    fun `the watch looks between reads, under the same lock as closing`() {
        assertTrue("if (n >= 0 && watch != null) synchronized(this) { watch?.check() } return n }" in voice)
        assertTrue(body("@Synchronized override fun close() {", "releaseHeadset()").startsWith(" watch?.let { w -> runCatching { w.closed() } } watch = null asked = null "))
    }

    @Test
    fun `the second request restarts the recorder, and a plain one stands in if it will not`() {
        val again = body("private fun askOnceMore() {", "@Synchronized override fun close()")
        assertTrue(again, "runCatching { r.stop() }" in again)
        assertTrue(again, "if (start(r, wanted) == null) recorder = newRecorder()?.let { start(it, null) }" in again)
        assertTrue("what was accepted is let go at the close", "routed = routed || wanted.accepted" in again)
    }

    @Test
    fun `the recorder is pointed only at an accepted headset, and the audio mode is left alone`() {
        assertTrue("wanted?.takeIf { it.accepted }?.let { w -> runCatching { inputOf(w)?.let { r.preferredDevice = it } } }" in voice)
        assertTrue("audio.mode" !in voice && "setMode" !in voice)
        assertTrue("MicRouteWatch.pickInput(inputs.map { it.type to it.address }, wanted.type, wanted.device?.address)" in voice)
        assertTrue("if (there.getOrDefault(false)) asked = Asked(null, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, accepted = true)" in voice)
    }
}
