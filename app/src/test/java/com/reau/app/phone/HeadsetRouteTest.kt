package com.reau.app.phone

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** The headset's microphone for one listening: asked, watched without ever stopping the recording, let go. */
class HeadsetRouteTest {
    private val sco = AudioDeviceInfo.TYPE_BLUETOOTH_SCO
    private val ble = AudioDeviceInfo.TYPE_BLE_HEADSET
    private val own = AudioDeviceInfo.TYPE_BUILTIN_MIC

    private var now = 1_000L
    private val lines = mutableListOf<String>()
    private val holds = AtomicInteger()

    private inner class FakeAudio(override val legacy: Boolean = false) : HeadsetAudio {
        var there: Headset? = Headset(sco, "A")
        var link = true
        var mics = listOf(HeadsetInput(own, "", 1), HeadsetInput(sco, "A", 2))
        var audioMode = 0
        val answers = ArrayDeque<() -> Boolean>()
        var requests = 0
        var releases = 0
        var looksAtInputs = 0

        override fun headset() = there

        override fun linkAvailable() = link

        override fun request(headset: Headset?): Boolean {
            requests++
            return answers.removeFirstOrNull()?.invoke() ?: true
        }

        override fun release() {
            releases++
        }

        override fun inputs(): List<HeadsetInput> {
            looksAtInputs++
            return mics
        }

        override fun mode() = audioMode
    }

    private class FakeRecording(var on: () -> Int?) : VoiceRecording {
        val pointed = mutableListOf<Int>()
        var looks = 0
        var takes = true

        override fun routedType(): Int? {
            looks++
            return on()
        }

        override fun prefer(input: HeadsetInput): Boolean {
            pointed += input.id
            return takes
        }
    }

    private val audio = FakeAudio()
    private var routed: Int? = own
    private val recording = FakeRecording { routed }
    private var released = 0

    private fun route(a: HeadsetAudio = audio) = HeadsetRoute(a, holds, { now }, { lines += it })

    /** As PhoneVoice opens: ask, point, say. */
    private fun opened(a: HeadsetAudio = audio, r: VoiceRecording = recording): HeadsetRoute = route(a).also {
        val type = it.ask()
        it.pointAtStart(r)
        it.opened(type)
    }

    private fun HeadsetRoute.until(ms: Long, r: VoiceRecording = recording) {
        while (now < ms) {
            now += 20
            look(r)
        }
    }

    private fun HeadsetRoute.end() = close(recording) { released++ }

    private fun said(part: String) = lines.count { part in it }

    @Test
    fun `an accepted headset that takes is said once, with the time, and let go at the close`() {
        audio.answers += { true }
        val r = opened()
        assertEquals(listOf("microphone: asked for a Bluetooth headset (BLUETOOTH_SCO), the request was accepted; audio mode NORMAL"), lines)
        assertEquals("pointed before the recording starts", listOf(2), recording.pointed)
        routed = sco
        r.until(9_000L)
        r.end()
        assertEquals(1, said("microphone: listening on a Bluetooth headset (BLUETOOTH_SCO) after 20 ms"))
        assertEquals(1, said("microphone: closed after 8000 ms, recording on BLUETOOTH_SCO; audio mode NORMAL"))
        assertEquals("microphone: headset link held 8000 ms", lines.last())
        assertEquals(1, audio.requests)
        assertEquals(1, audio.releases)
        assertEquals(1, released)
    }

    @Test
    fun `the looks are spaced and stop after eight seconds`() {
        val r = opened()
        r.until(1_240L)
        assertEquals("the first read looks, the next ones wait", 1, recording.looks)
        r.until(21_000L)
        assertEquals("every 260 ms of 20 ms reads, up to 8 s", 31, recording.looks)
    }

    @Test
    fun `an accepted request is never made again, however long it does not take`() {
        val r = opened()
        r.until(20_000L)
        r.end()
        assertEquals(1, audio.requests)
        assertEquals("pointed once at the same input", listOf(2), recording.pointed)
        assertEquals(1, said(", recording on BUILTIN_MIC, the headset never took"))
        assertEquals("let go only at the close", 1, audio.releases)
    }

    @Test
    fun `a refused request is made once more at two seconds, and then held and let go`() {
        audio.answers += { false }
        val r = opened()
        assertEquals("not pointed at a refused headset before starting", emptyList<Int>(), recording.pointed)
        assertEquals(1, said("the request was not accepted"))
        r.until(2_900L)
        assertEquals(1, audio.requests)
        r.until(9_000L)
        assertEquals(2, audio.requests)
        assertEquals(1, said("asked for the headset again after 2100 ms, the request was accepted"))
        r.end()
        assertEquals(1, audio.releases)
        assertEquals(0, holds.get())
    }

    @Test
    fun `a refused headset is never pointed at, until a second request is accepted`() {
        audio.answers += { false }
        val r = opened()
        r.until(2_900L)
        assertEquals("a link that was not opened could be silent", emptyList<Int>(), recording.pointed)
        r.until(3_200L)
        assertEquals(listOf(2), recording.pointed)
    }

    @Test
    fun `refused twice, or throwing, asks no third time and holds nothing`() {
        audio.answers += { throw IllegalArgumentException("x") }
        audio.answers += { throw IllegalStateException("y") }
        val r = opened()
        r.until(9_000L)
        r.end()
        assertEquals(emptyList<Int>(), recording.pointed)
        assertEquals(2, audio.requests)
        assertEquals(1, said("could not be chosen"))
        assertEquals(1, said("asked for the headset again after 2100 ms, the request was not accepted"))
        assertEquals(0, audio.releases)
        assertEquals(0, said("headset link held"))
        assertEquals(1, released)
    }

    @Test
    fun `an input that comes late is pointed at on the live recorder, and a new one again`() {
        audio.mics = listOf(HeadsetInput(own, "", 1))
        val r = opened()
        r.until(3_000L)
        assertEquals(emptyList<Int>(), recording.pointed)
        audio.mics += HeadsetInput(sco, "A", 7)
        r.until(4_000L)
        assertEquals(listOf(7), recording.pointed)
        audio.mics = listOf(HeadsetInput(sco, "A", 9))
        r.until(5_000L)
        assertEquals(listOf(7, 9), recording.pointed)
        assertEquals(2, said("the recorder pointed at the headset's input"))
    }

    @Test
    fun `an input the recorder would not take is tried again, and none once on the headset`() {
        recording.takes = false
        val r = opened()
        r.until(1_600L)
        assertEquals("before starting, then at each look", listOf(2, 2, 2, 2), recording.pointed)
        routed = sco
        r.until(5_000L)
        assertEquals(4, recording.pointed.size)
    }

    @Test
    fun `a route that is never said changes nothing and is noted once`() {
        audio.mics = emptyList()
        routed = null
        val r = opened()
        audio.mics = listOf(HeadsetInput(sco, "A", 2))
        r.until(9_000L)
        r.end()
        assertEquals(emptyList<Int>(), recording.pointed)
        assertEquals(1, audio.requests)
        assertEquals(1, said("where it records is not said"))
        assertEquals(1, said("recording on a microphone that was not said"))
    }

    @Test
    fun `a change during the listening is said, and at the close the one that counted`() {
        val r = opened()
        r.until(1_300L)
        routed = ble
        r.until(1_600L)
        routed = own
        audio.audioMode = 3
        r.until(2_000L)
        r.end()
        assertEquals(1, said("listening on a Bluetooth headset (BLE_HEADSET)"))
        assertEquals(1, said("the recording moved from BLE_HEADSET to BUILTIN_MIC"))
        assertEquals(1, said("recording on BUILTIN_MIC; audio mode IN_COMMUNICATION, set by another"))
    }

    @Test
    fun `an exception looking, listing or pointing never leaves the watch`() {
        val broken = FakeRecording { throw IllegalStateException("x") }
        val failing = object : HeadsetAudio by audio {
            override fun inputs(): List<HeadsetInput> = throw SecurityException("y")

            override fun mode(): Int = throw SecurityException("z")
        }
        val r = opened(failing, broken)
        r.until(3_000L, broken)
        r.close(broken) { released++ }
        assertEquals(1, released)
        assertEquals(1, audio.releases)
        assertEquals(1, said("audio mode not said; ") + said("the request was accepted; audio mode not said"))
    }

    @Test
    fun `closed before any look, the headset and the recorder are let go and nothing is touched after`() {
        val r = opened()
        r.end()
        val looks = recording.looks
        val inputs = audio.looksAtInputs
        r.until(5_000L)
        assertEquals(looks, recording.looks)
        assertEquals(inputs, audio.looksAtInputs)
        assertEquals(1, released)
        assertEquals(1, audio.releases)
    }

    /** A look held inside [hold] on another thread while the close comes: the close returns at once. */
    private fun closeDuring(r: HeadsetRoute, inside: CountDownLatch, go: CountDownLatch, then: () -> Unit) {
        now += 3_000
        val reading = thread { r.look(recording) }
        assertTrue(inside.await(2, TimeUnit.SECONDS))
        val closing = thread { r.end() }
        closing.join(2_000)
        assertTrue("the close does not wait for the look", !closing.isAlive)
        then()
        go.countDown()
        reading.join(2_000)
    }

    @Test
    fun `closed while the route is looked at, the recorder is released by the look, after it`() {
        val inside = CountDownLatch(1)
        val go = CountDownLatch(1)
        val r = opened()
        recording.on = {
            inside.countDown()
            go.await(2, TimeUnit.SECONDS)
            own
        }
        closeDuring(r, inside, go) {
            assertEquals("not under the look's feet", 0, released)
            assertEquals("the headset is let go at once", 1, audio.releases)
        }
        assertEquals(1, released)
        assertEquals("not pointed after the close", listOf(2), recording.pointed)
    }

    @Test
    fun `closed during the second request, one accepted afterwards is let go`() {
        val inside = CountDownLatch(1)
        val go = CountDownLatch(1)
        audio.answers += { false }
        audio.answers += {
            inside.countDown()
            go.await(2, TimeUnit.SECONDS)
            true
        }
        val r = opened()
        closeDuring(r, inside, go) { assertEquals(0, audio.releases) }
        assertEquals(1, audio.releases)
        assertEquals(0, holds.get())
        assertEquals(1, released)
    }

    @Test
    fun `an old listening never lets go the headset a newer one holds`() {
        val inside = CountDownLatch(1)
        val go = CountDownLatch(1)
        audio.answers += { false }
        audio.answers += {
            inside.countDown()
            go.await(2, TimeUnit.SECONDS)
            true
        }
        val old = opened()
        var newer: HeadsetRoute? = null
        closeDuring(old, inside, go) { newer = opened() }
        assertEquals(0, audio.releases)
        newer!!.end()
        assertEquals(1, audio.releases)
    }

    @Test
    fun `of two listenings holding the headset, only the last to close lets it go`() {
        val old = opened()
        val newer = opened()
        old.end()
        assertEquals(0, audio.releases)
        newer.end()
        assertEquals(1, audio.releases)
    }

    @Test
    fun `below Android 12 what took is still said`() {
        val legacy = FakeAudio(legacy = true)
        legacy.there = Headset(sco, null)
        val r = opened(legacy)
        r.until(2_000L)
        routed = sco
        r.until(3_000L)
        r.end()
        assertEquals(1, said("microphone: listening on a Bluetooth headset (BLUETOOTH_SCO)"))
        assertEquals(emptyList<Int>(), recording.pointed)
    }

    @Test
    fun `below Android 12 the link is asked for once and let go only at the close`() {
        val legacy = FakeAudio(legacy = true)
        legacy.there = Headset(sco, null)
        val r = opened(legacy)
        r.until(20_000L)
        assertEquals(1, legacy.requests)
        assertEquals(0, legacy.releases)
        assertEquals("the recorder is never pointed below Android 12", emptyList<Int>(), recording.pointed)
        assertEquals(0, legacy.looksAtInputs)
        r.end()
        assertEquals("the link never came up: the phone's own microphone goes on", 1, said("recording on BUILTIN_MIC, the headset never took"))
        assertEquals(1, legacy.releases)
    }

    @Test
    fun `without a headset the lines and the calls are the ones of before`() {
        audio.there = null
        val r = opened()
        r.until(5_000L)
        r.end()
        assertEquals(listOf("microphone: listening on the phone's own microphone"), lines)
        assertEquals(0, audio.requests + audio.releases + audio.looksAtInputs + recording.looks)
        assertEquals(1, released)
    }

    @Test
    fun `without a headset below Android 12 the link is asked for and held as before, and nothing is watched`() {
        val legacy = FakeAudio(legacy = true)
        legacy.there = null
        val r = opened(legacy)
        r.until(5_000L)
        r.end()
        assertEquals(listOf("microphone: listening on the phone's own microphone", "microphone: headset link held 4000 ms"), lines)
        assertEquals(1, legacy.requests)
        assertEquals(1, legacy.releases)
        assertEquals(0, recording.looks)

        lines.clear()
        legacy.link = false
        opened(legacy).end()
        assertEquals(1, legacy.requests)
        assertEquals(listOf("microphone: listening on the phone's own microphone"), lines)
    }

    @Test
    fun `a recorder that never started lets the headset go and says only how long it was held`() {
        val r = route()
        r.ask()
        now += 30
        r.close(null) {}
        assertEquals(listOf("microphone: headset link held 30 ms"), lines)
        assertEquals(1, audio.releases)
    }

    @Test
    fun `two headsets, the input with the headset's address, else the only one, else Android's choice`() {
        val mine = Headset(sco, "A")
        val two = listOf(HeadsetInput(sco, "B", 1), HeadsetInput(sco, "A", 2))
        assertEquals(2, HeadsetRoute.pickInput(two, mine)?.id)
        assertNull(HeadsetRoute.pickInput(listOf(HeadsetInput(sco, "B", 1), HeadsetInput(ble, "C", 2)), mine))
        assertEquals("another address", 2, HeadsetRoute.pickInput(listOf(HeadsetInput(own, "", 1), HeadsetInput(ble, "", 2)), mine)?.id)
        assertNull(HeadsetRoute.pickInput(listOf(HeadsetInput(own, "A", 1)), mine))
    }

    @Test
    fun `the voice never stops the recorder before the close, never sets the audio mode and names no device`() {
        val sources = listOf("PhoneVoice", "HeadsetRoute", "AndroidHeadsetAudio").associateWith { File("src/main/java/com/reau/app/phone/$it.kt").readText() }
        val voice = sources.getValue("PhoneVoice").replace(Regex("\\s+"), " ")
        assertEquals("one stop, in the close", 1, Regex("record\\.stop\\(\\)").findAll(voice).count())
        assertTrue("was.route.close(was) { runCatching { was.record.stop() } was.record.release() }" in voice)
        assertTrue("val n = now.record.read(into, 0, into.size) if (n >= 0) now.route.look(now)" in voice)
        assertTrue("new.route.pointAtStart(new) runCatching { new.record.startRecording() }" in voice)
        sources.values.forEach { assertTrue("setMode" !in it && ".mode = " !in it && "productName" !in it) }
    }
}
