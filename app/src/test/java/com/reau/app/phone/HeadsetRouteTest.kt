package com.reau.app.phone

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    private var memory = LinkMemory { now }

    private inner class FakeAudio(override val legacy: Boolean = false) : HeadsetAudio {
        var there: Headset? = Headset(sco, "A")
        var outsideCalls = true
        var mics = listOf(HeadsetInput(own, "", 1), HeadsetInput(sco, "A", 2))
        var audioMode = 0
        val answers = ArrayDeque<() -> Boolean>()
        var requests = 0
        var releases = 0
        var looksAtInputs = 0

        /** An accepted request nobody let go: Android would keep the headset for REau. */
        @Volatile var asked = false

        override fun headset() = there

        override fun linkAvailable() = outsideCalls

        override fun request(headset: Headset?): Boolean {
            requests++
            return (answers.removeFirstOrNull()?.invoke() ?: true).also { if (it) asked = true }
        }

        override fun release() {
            releases++
            asked = false
        }

        override fun inputs(): List<HeadsetInput> {
            looksAtInputs++
            return mics
        }

        override fun mode() = audioMode

        override var assistantShutsLink = false

        /** Android's word that the call's audio is on the headset. */
        var onCall = false

        override fun callOnHeadset() = onCall

        /** Whether a mode taken by REau wins over the one there (a favoured owner keeps it). */
        var modeWins = true
        var takes = 0
        var leaves = 0
        var onTake: () -> Unit = {}
        private var before = 0

        override fun takeMode() {
            onTake()
            takes++
            before = audioMode
            if (modeWins) audioMode = 3
        }

        override fun leaveMode() {
            leaves++
            if (audioMode == 3) audioMode = before
        }

        val link = FakeLink()

        override fun voiceLink(): VoiceLink = link
    }

    private class FakeLink : VoiceLink {
        /** The link's proof: open, shut, or not known. */
        var on: () -> Boolean? = { true }
        val answers = ArrayDeque<LinkStart>()
        var onStart: () -> Unit = {}
        var starts = 0
        var stops = 0
        var closes = 0

        override fun connected(headset: Headset) = on()

        override fun start(headset: Headset): LinkStart {
            starts++
            onStart()
            return answers.removeFirstOrNull() ?: LinkStart.STARTED
        }

        override fun stop() {
            stops++
        }

        override fun close() {
            closes++
        }
    }

    private class FakeRecording(var on: () -> Int?) : VoiceRecording {
        val pointed = mutableListOf<Int?>()
        var looks = 0
        var takes = true

        override fun routedType(): Int? {
            looks++
            return on()
        }

        override fun prefer(input: HeadsetInput?): Boolean {
            pointed += input?.id
            return takes
        }
    }

    private val audio = FakeAudio()
    private var routed: Int? = own
    private val recording = FakeRecording { routed }
    private var released = 0

    private fun route(a: HeadsetAudio = audio) = HeadsetRoute(a, holds, memory, { now }, { lines += it })

    /** As PhoneVoice opens: ask, say. */
    private fun opened(a: HeadsetAudio = audio): HeadsetRoute = route(a).also { it.opened(it.ask()) }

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
        assertEquals("nothing is pointed before the link is proven", emptyList<Int?>(), recording.pointed)
        routed = sco
        r.until(9_000L)
        r.end()
        assertEquals(1, said("microphone: listening on a Bluetooth headset (BLUETOOTH_SCO) after 20 ms"))
        assertEquals(1, said("microphone: the headset took after 20 ms, by the call request"))
        assertEquals(1, said("microphone: closed after 8000 ms, recording on BLUETOOTH_SCO; the headset took by the call request; audio mode NORMAL"))
        assertEquals("mode NORMAL: no voice recognition", 0, audio.link.starts)
        assertEquals("on the headset by itself: nothing pointed", emptyList<Int?>(), recording.pointed)
        assertEquals(1, audio.link.closes)
        assertEquals("microphone: headset link held 8000 ms", lines.last())
        assertEquals(1, audio.requests)
        assertEquals(1, audio.releases)
        assertEquals(1, released)
    }

    @Test
    fun `the looks are spaced and stop after eight seconds`() {
        audio.link.on = { false }
        val r = opened()
        r.until(1_240L)
        assertEquals("the first read looks, the next ones wait", 1, recording.looks)
        r.until(21_000L)
        assertEquals("every 260 ms of 20 ms reads, up to 8 s", 31, recording.looks)
    }

    @Test
    fun `an accepted request is never made again, however long it does not take`() {
        audio.link.on = { false }
        val r = opened()
        r.until(20_000L)
        r.end()
        assertEquals(1, audio.requests)
        assertEquals("a shut link is never pointed at", emptyList<Int?>(), recording.pointed)
        assertEquals("mode NORMAL: no second opener", 0, audio.link.starts)
        assertEquals(1, said(", recording on BUILTIN_MIC, the headset never took; the link never opened"))
        assertEquals("let go only at the close", 1, audio.releases)
    }

    @Test
    fun `a refused request is made once more at two seconds, and then held and let go`() {
        audio.answers += { false }
        val r = opened()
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
    fun `refused twice, or throwing, asks no third time and holds nothing`() {
        audio.answers += { throw IllegalArgumentException("x") }
        audio.answers += { throw IllegalStateException("y") }
        val r = opened()
        r.until(9_000L)
        r.end()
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
        assertEquals(emptyList<Int?>(), recording.pointed)
        audio.mics += HeadsetInput(sco, "A", 7)
        r.until(4_000L)
        assertEquals(listOf<Int?>(7), recording.pointed)
        audio.mics = listOf(HeadsetInput(sco, "A", 9))
        r.until(5_000L)
        assertEquals(listOf<Int?>(7, 9), recording.pointed)
        assertEquals(2, said("the recorder pointed at the headset's input"))
    }

    @Test
    fun `an input the recorder would not take is tried again, and none once on the headset`() {
        recording.takes = false
        val r = opened()
        r.until(1_600L)
        assertEquals("at each look but the first", listOf<Int?>(2, 2), recording.pointed)
        routed = sco
        r.until(5_000L)
        assertEquals(2, recording.pointed.size)
    }

    @Test
    fun `a route that is never said changes nothing and is noted once`() {
        audio.mics = emptyList()
        routed = null
        val r = opened()
        audio.mics = listOf(HeadsetInput(sco, "A", 2))
        r.until(9_000L)
        r.end()
        assertEquals(emptyList<Int?>(), recording.pointed)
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
        assertEquals(1, said("recording on BUILTIN_MIC; the headset took by the call request; audio mode IN_COMMUNICATION, not NORMAL"))
    }

    @Test
    fun `an exception looking, listing or pointing never leaves the watch`() {
        val broken = FakeRecording { throw IllegalStateException("x") }
        val failing = object : HeadsetAudio by audio {
            override fun inputs(): List<HeadsetInput> = throw SecurityException("y")

            override fun mode(): Int = throw SecurityException("z")
        }
        val r = opened(failing)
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
        assertEquals("not pointed after the close", emptyList<Int?>(), recording.pointed)
        assertEquals("the profile is let go by the look", 1, audio.link.closes)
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

    /** The issue's records: accepted, another takes mode 7 some 0.3 s later, the link never opens by the request. */
    private fun assistantTakesTheMode(r: HeadsetRoute) {
        audio.link.on = { false }
        r.until(1_300L)
        audio.audioMode = 7
    }

    @Test
    fun `the records' sequence, REau takes the mode, the link opens and only then is the recorder pointed`() {
        val r = opened()
        assistantTakesTheMode(r)
        r.until(1_780L)
        assertEquals("not before 800 ms: the link asked first may still be coming down", 0, audio.takes)
        r.until(2_100L)
        assertEquals(1, audio.takes)
        assertEquals("asked again as the owner of the mode", 2, audio.requests)
        assertEquals(1, said("the headset not taken after 800 ms, taking the audio mode for this listening"))
        assertEquals("not pointed while the link is shut", emptyList<Int?>(), recording.pointed)
        audio.link.on = { true }
        r.until(2_400L)
        assertEquals(1, said("the headset took after 1320 ms, by taking the audio mode"))
        assertEquals("Android has a look's time to move it by itself", emptyList<Int?>(), recording.pointed)
        r.until(2_600L)
        assertEquals(listOf<Int?>(2), recording.pointed)
        routed = sco
        r.until(12_000L)
        assertEquals("held to the end of the listening", 0, audio.leaves)
        r.end()
        assertEquals("it took: not asked for again", 2, audio.requests)
        assertEquals(1, audio.takes)
        assertEquals(1, audio.leaves)
        assertEquals("voice recognition is not needed", 0, audio.link.starts)
        assertEquals(1, audio.releases)
        assertEquals(1, said("the audio mode given back after 11000 ms: the listening ended"))
        assertEquals(1, said("recording on BLUETOOTH_SCO; the headset took by taking the audio mode"))
        assertEquals("the mode is the assistant's again", 7, audio.audioMode)
    }

    @Test
    fun `without the permission the mode is still taken, and the recording on the headset is its proof`() {
        val r = opened()
        assistantTakesTheMode(r)
        audio.link.on = { null }
        r.until(2_100L)
        routed = sco
        r.until(9_000L)
        assertEquals(1, audio.takes)
        assertEquals("kept", 0, audio.leaves)
        assertEquals("never pointed without proof of the link", emptyList<Int?>(), recording.pointed)
        assertEquals(1, said("by taking the audio mode"))
        r.end()
        assertEquals(1, audio.leaves)
    }

    @Test
    fun `without the permission, the call's audio on the headset is the proof of the link`() {
        audio.link.on = { null }
        val r = opened()
        audio.audioMode = 7
        r.until(2_100L)
        assertEquals(1, audio.takes)
        audio.onCall = true
        r.until(2_400L)
        assertEquals(1, said("by taking the audio mode"))
        r.until(2_600L)
        assertEquals("left behind by Android", listOf<Int?>(2), recording.pointed)
        r.until(4_000L)
        audio.onCall = false
        r.until(4_300L)
        assertEquals("without the proof it is not pointed", listOf<Int?>(2, null), recording.pointed)
        assertEquals(1, said("the headset link is no longer seen open"))
        assertEquals(1, said("the link is no longer seen open, the recorder is no longer pointed"))
    }

    @Test
    fun `a link the profile knows to be shut is shut, whatever Android says of the call's audio`() {
        audio.link.on = { false }
        audio.onCall = true
        audio.audioMode = 7
        opened().until(2_100L)
        assertEquals(1, audio.takes)
        assertEquals(emptyList<Int?>(), recording.pointed)
    }

    @Test
    fun `a link no longer known, like one that closed, leaves the recorder pointed at none`() {
        val r = opened()
        r.until(1_500L)
        assertEquals(listOf<Int?>(2), recording.pointed)
        audio.link.on = { null }
        r.until(2_000L)
        assertEquals(listOf<Int?>(2, null), recording.pointed)
    }

    @Test
    fun `a link that closes before the recorder was pointed is not pointed at`() {
        val r = opened()
        r.until(1_020L)
        audio.link.on = { false }
        r.until(3_000L)
        assertEquals(emptyList<Int?>(), recording.pointed)
    }

    @Test
    fun `a recorder that Android moves by itself once the link opens is never pointed`() {
        audio.link.on = { false }
        val r = opened()
        r.until(2_000L)
        audio.link.on = { true }
        r.until(2_100L)
        assertEquals(1, said("by the call request"))
        routed = sco
        r.until(9_000L)
        assertEquals("pointing starts the recording over", emptyList<Int?>(), recording.pointed)
    }

    @Test
    fun `from Android 17 the mode is taken as soon as the assistant has it, for the link will not open by itself`() {
        audio.assistantShutsLink = true
        audio.link.on = { false }
        val r = opened()
        r.until(1_300L)
        assertEquals("not in mode NORMAL", 0, audio.takes)
        audio.audioMode = 7
        r.until(1_600L)
        assertEquals(1, audio.takes)
        assertEquals("asked again as the owner of the mode", 2, audio.requests)
        assertEquals(1, said("the headset not taken after 540 ms, taking the audio mode for this listening"))
        r.end()

        now = 1_000L
        audio.audioMode = 7
        opened().until(1_020L)
        assertEquals("with the mode there from the start, at the first look", 2, audio.takes)
    }

    @Test
    fun `from Android 17 voice recognition still waits for its time`() {
        audio.assistantShutsLink = true
        audio.onTake = { throw SecurityException("x") }
        val r = favoured()
        r.until(1_700L)
        assertEquals("the mode failed at the first look", 1, audio.leaves)
        assertEquals("a link asked for first may be coming down", 0, audio.link.starts)
        r.until(1_800L)
        assertEquals(1, audio.link.starts)
    }

    @Test
    fun `with the mode taken and no link the headset is asked for once more, and only once`() {
        val r = opened()
        assistantTakesTheMode(r)
        r.until(2_700L)
        assertEquals("at the opening and as the owner of the mode", 2, audio.requests)
        r.until(2_900L)
        assertEquals(3, audio.requests)
        assertEquals(1, said("no link 1040 ms after the audio mode was taken, asked for the headset once more, the request was accepted"))
        r.until(4_300L)
        assertEquals(3, audio.requests)
        assertEquals("still held, for it to open", 0, audio.leaves)
    }

    /** A whole listening of [ms] with the assistant's mode there from the start: the mode is taken 800 ms on, and given back 3400 ms on if it brings no link. */
    private fun listen(ms: Long) {
        audio.audioMode = 7
        val r = opened()
        r.until(now + ms)
        r.end()
    }

    @Test
    fun `a mode that brought no link twice in a row is skipped, said, and voice recognition goes in its place`() {
        audio.link.on = { false }
        repeat(2) { listen(3_500L) }
        assertEquals(2, audio.takes)
        assertEquals("closed before its time came", 0, audio.link.starts)
        listen(2_000L)
        assertEquals(2, audio.takes)
        assertEquals(1, said("the audio mode is not taken this time, it opened no link the last 2 times"))
        assertEquals(1, said("voice recognition at 1060 ms: started"))
        now += LinkMemory.FORGET_MS
        listen(2_000L)
        assertEquals("it may have been the headset's doing: tried again later", 3, audio.takes)
    }

    @Test
    fun `an owner that keeps the mode, and a mode that cannot be taken, count as failures too`() {
        audio.link.on = { false }
        audio.modeWins = false
        listen(1_500L)
        audio.onTake = { throw SecurityException("x") }
        listen(1_500L)
        audio.onTake = {}
        audio.modeWins = true
        listen(1_500L)
        assertEquals("the second never got to be taken", 1, audio.takes)
        assertEquals(1, said("not taken this time, it opened no link the last 2 times"))
    }

    @Test
    fun `a listening that closes before the mode had its time is no failure, nor is one that a call took`() {
        audio.link.on = { false }
        repeat(5) { listen(2_500L) }
        assertEquals(5, audio.takes)
        repeat(3) {
            audio.audioMode = 7
            val r = opened()
            r.until(now + 1_200L)
            audio.audioMode = 2
            r.until(now + 500L)
            r.end()
        }
        listen(2_500L)
        assertEquals(9, audio.takes)
        assertEquals(0, said("not taken this time"))
    }

    @Test
    fun `a mode that works clears the failures before it`() {
        audio.link.on = { false }
        listen(3_500L)
        audio.link.on = { audio.audioMode == 3 }
        listen(3_500L)
        audio.link.on = { false }
        listen(3_500L)
        listen(3_500L)
        assertEquals("one failure, one that worked, two failures", 4, audio.takes)
        listen(3_500L)
        assertEquals(4, audio.takes)
    }

    @Test
    fun `listenings that close as soon as the mode is taken, three in a row, leave the mode alone for good`() {
        audio.link.on = { audio.audioMode == 3 }
        repeat(2) { listen(1_500L) }
        listen(2_500L)
        repeat(3) { listen(1_500L) }
        assertEquals("two, one that went on, and three", 6, audio.takes)
        now += 10 * LinkMemory.FORGET_MS
        listen(2_500L)
        assertEquals("an assistant that stops listening without its mode is worse than no headset", 6, audio.takes)
        assertEquals(1, said("the audio mode is not taken this time, the last 3 listenings closed as soon as it was taken"))
    }

    @Test
    fun `a listening closed while the mode is being taken counts as closed at once`() {
        audio.link.on = { false }
        repeat(3) {
            audio.audioMode = 7
            lateinit var r: HeadsetRoute
            audio.onTake = { r.end() }
            r = opened()
            r.until(now + 1_000L)
        }
        assertEquals(3, audio.leaves)
        audio.onTake = {}
        listen(2_500L)
        assertEquals(3, audio.takes)
        assertEquals(1, said("closed as soon as it was taken"))
    }

    @Test
    fun `voice recognition that brought no link twice in a row is not started again, for the headset beeps`() {
        audio.link.on = { false }
        repeat(2) { listen(7_600L) }
        assertEquals(2, audio.link.starts)
        assertEquals(2, said("voice recognition stopped after 7560 ms: no link"))
        listen(7_600L)
        assertEquals(2, audio.link.starts)
        assertEquals("once in the listening", 1, said("voice recognition is not started this time, it opened no link the last 2 times"))
    }

    @Test
    fun `voice recognition that works clears the failure before it`() {
        audio.link.on = { false }
        listen(7_600L)
        audio.link.onStart = { audio.link.on = { true } }
        listen(7_600L)
        audio.link.onStart = {}
        audio.link.on = { false }
        repeat(2) { listen(7_600L) }
        assertEquals("one failure, one that worked, two failures", 4, audio.link.starts)
        listen(7_600L)
        assertEquals(4, audio.link.starts)
    }

    @Test
    fun `a mode that opens no link is given back, then voice recognition, stopped too if it opens none`() {
        val r = opened()
        assistantTakesTheMode(r)
        r.until(4_000L)
        assertEquals(0, audio.leaves)
        r.until(4_500L)
        assertEquals(1, audio.leaves)
        assertEquals(1, said("the audio mode given back after 3400 ms: no link"))
        assertEquals("one at a time", 0, audio.link.starts)
        r.until(6_000L)
        assertEquals(1, audio.link.starts)
        assertEquals(1, said("voice recognition at 4440 ms: started"))
        r.until(9_500L)
        assertEquals(1, audio.link.stops)
        assertEquals(1, said("voice recognition stopped after 7560 ms: no link"))
        r.until(20_000L)
        r.end()
        assertEquals("neither tried again", 2, audio.takes + audio.link.starts)
        assertEquals(1, audio.leaves)
        assertEquals(1, audio.link.stops)
        assertEquals(emptyList<Int?>(), recording.pointed)
        assertEquals(1, said("the headset never took; the link never opened"))
    }

    @Test
    fun `an owner the system favours keeps the mode, it is given back at once and voice recognition goes`() {
        audio.modeWins = false
        val r = opened()
        assistantTakesTheMode(r)
        r.until(2_400L)
        assertEquals(1, audio.leaves)
        assertEquals(1, said("given back after 1320 ms: another still owns it"))
        r.until(3_700L)
        assertEquals(1, audio.link.starts)
        audio.link.on = { true }
        r.until(4_200L)
        assertEquals(1, said("by voice recognition"))
        assertEquals(listOf<Int?>(2), recording.pointed)
        r.until(12_000L)
        assertEquals("open: not stopped during the listening", 0, audio.link.stops)
        r.end()
        assertEquals(1, audio.link.stops)
        assertEquals(1, audio.link.closes)
        assertEquals(1, audio.leaves)
    }

    @Test
    fun `a mode taken back after the headset took is given up, not fought over`() {
        val r = opened()
        assistantTakesTheMode(r)
        r.until(2_100L)
        audio.link.on = { true }
        r.until(3_000L)
        audio.audioMode = 7
        audio.link.on = { false }
        r.until(9_000L)
        r.end()
        assertEquals(1, said("given back after 2100 ms: another still owns it"))
        assertEquals(1, audio.takes)
        assertEquals(1, audio.leaves)
        assertEquals(0, audio.link.starts)
        assertEquals("unpointed as the link shut", listOf<Int?>(2, null), recording.pointed)
    }

    @Test
    fun `never in mode NORMAL, never in a call, never for a refused request`() {
        for (mode in listOf(0, 1, 2, 3, 4)) {
            now = 1_000L
            audio.link.on = { false }
            audio.audioMode = mode
            val r = opened()
            r.until(9_500L)
            r.end()
            assertEquals("mode $mode", 0, audio.takes + audio.leaves + audio.link.starts)
        }
        audio.audioMode = 7
        audio.answers += { false }
        audio.answers += { false }
        now = 1_000L
        opened().until(9_000L)
        assertEquals(0, audio.takes + audio.link.starts)
    }

    @Test
    fun `a link already open, or a recording already on the headset, is left alone in mode 7`() {
        audio.audioMode = 7
        val r = opened()
        r.until(9_000L)
        r.end()
        assertEquals(0, audio.takes + audio.leaves + audio.link.starts + audio.link.stops)

        now = 1_000L
        audio.link.on = { null }
        routed = sco
        opened().until(9_000L)
        assertEquals(0, audio.takes)
    }

    @Test
    fun `a link known to be shut is not taken for open because the recording says headset`() {
        audio.audioMode = 7
        audio.link.on = { false }
        routed = sco
        opened().until(2_100L)
        assertEquals(1, audio.takes)
        assertEquals(1, said("audio mode ASSISTANT_CONVERSATION, not NORMAL"))
    }

    @Test
    fun `a mode taken at the end of the watch is still given back when it opens no link`() {
        val r = opened()
        audio.link.on = { false }
        r.until(8_500L)
        audio.audioMode = 7
        r.until(8_900L)
        assertEquals(1, audio.takes)
        r.until(20_000L)
        assertEquals(1, audio.leaves)
    }

    @Test
    fun `a link that shuts past the watch brings nothing new`() {
        val r = opened()
        r.until(9_500L)
        audio.link.on = { false }
        audio.audioMode = 7
        r.until(12_000L)
        assertEquals(listOf<Int?>(2, null), recording.pointed)
        assertEquals(0, audio.takes + audio.link.starts)
    }

    @Test
    fun `past the watch nothing is tried`() {
        val r = opened()
        audio.link.on = { false }
        r.until(9_100L)
        audio.audioMode = 7
        r.until(12_000L)
        assertEquals(0, audio.takes + audio.link.starts)
    }

    @Test
    fun `a ring or a call gives the mode back at once and nothing else is tried`() {
        for (call in listOf(1, 2, 4)) {
            now = 1_000L
            audio.takes = 0
            audio.leaves = 0
            audio.audioMode = 0
            val r = opened()
            assistantTakesTheMode(r)
            r.until(2_100L)
            audio.audioMode = call
            r.until(2_400L)
            assertEquals("mode $call", 1, audio.leaves)
            assertEquals("the call's mode is not touched", call, audio.audioMode)
            r.until(9_000L)
            r.end()
            assertEquals(1, audio.takes)
            assertEquals(1, audio.leaves)
            assertEquals(0, audio.link.starts)
        }
    }

    @Test
    fun `a call or another's conversation stops voice recognition`() {
        for (call in listOf(1, 3, 3)) {
            now = 1_000L
            audio.link.stops = 0
            audio.audioMode = 0
            audio.modeWins = false
            val r = opened()
            assistantTakesTheMode(r)
            r.until(3_700L)
            audio.audioMode = call
            r.until(4_000L)
            assertEquals("mode $call", 1, audio.link.stops)
            r.end()
            assertEquals(1, audio.link.stops)
        }
        assertNull("the phone's doing, no failure of the headset's", memory.noRecognition)
    }

    @Test
    fun `a mode that cannot be taken is given back and voice recognition goes`() {
        audio.onTake = { throw SecurityException("x") }
        val r = opened()
        assistantTakesTheMode(r)
        r.until(2_400L)
        assertEquals(1, audio.leaves)
        assertEquals(1, said("the audio mode could not be taken (SecurityException)"))
        assertEquals(1, audio.link.starts)
    }

    /** The records' sequence with a favoured owner, up to the first start of voice recognition. */
    private fun favoured(): HeadsetRoute {
        audio.modeWins = false
        audio.link.on = { false }
        audio.audioMode = 7
        return opened()
    }

    @Test
    fun `without the permission voice recognition is not started, and the reason is said once`() {
        audio.link.answers.addAll(List(5) { LinkStart.NO_PERMISSION })
        val r = favoured()
        audio.link.on = { null }
        r.until(9_000L)
        r.end()
        assertEquals(1, audio.link.starts)
        assertEquals(0, audio.link.stops)
        assertEquals(emptyList<Int?>(), recording.pointed)
        assertEquals(1, said("the nearby devices permission is not granted"))
        assertEquals(1, said("the link is not known"))
    }

    @Test
    fun `a profile not up yet is waited for, look by look`() {
        audio.link.answers.addAll(listOf(LinkStart.NOT_READY, LinkStart.NOT_READY, LinkStart.STARTED))
        favoured().until(4_500L)
        assertEquals(3, audio.link.starts)
        assertEquals(1, said("not up yet"))
        assertEquals(1, said("ms: started"))
    }

    @Test
    fun `refused or busy is tried once more and no further`() {
        for (answer in listOf(LinkStart.IN_USE, LinkStart.REFUSED)) {
            now = 1_000L
            audio.link.starts = 0
            audio.link.answers.addAll(List(5) { answer })
            val r = favoured()
            r.until(3_500L)
            assertEquals(1, audio.link.starts)
            r.until(9_000L)
            assertEquals(2, audio.link.starts)
            r.end()
            assertEquals(0, audio.link.stops)
            audio.link.answers.clear()
        }
    }

    @Test
    fun `a headset that cannot, or cannot be told apart, is not tried again`() {
        for (answer in listOf(LinkStart.UNSUPPORTED, LinkStart.SEVERAL, LinkStart.NO_HEADSET)) {
            now = 1_000L
            audio.link.starts = 0
            audio.link.answers += answer
            favoured().until(9_000L)
            assertEquals(answer.name, 1, audio.link.starts)
            assertEquals(1, said(answer.why))
        }
    }

    @Test
    fun `a start that throws counts as refused and holds nothing`() {
        audio.link.onStart = { throw SecurityException("x") }
        val r = favoured()
        r.until(9_000L)
        r.end()
        assertEquals(2, audio.link.starts)
        assertEquals(0, audio.link.stops)
        assertEquals(1, audio.releases)
    }

    @Test
    fun `a BLE headset that accepted is pointed at before the recording starts, as always, and nothing else is tried`() {
        audio.there = Headset(ble, "A")
        audio.mics = listOf(HeadsetInput(own, "", 1), HeadsetInput(ble, "A", 4))
        audio.audioMode = 7
        val r = route()
        val type = r.ask()
        r.pointAtStart(recording)
        r.opened(type)
        assertEquals("Android takes no voice recognition recording to it by itself", listOf<Int?>(4), recording.pointed)
        r.until(12_000L)
        r.end()
        assertEquals("once, and never undone", listOf<Int?>(4), recording.pointed)
        assertEquals(0, audio.takes + audio.link.starts + audio.link.closes)
    }

    @Test
    fun `a BLE input that comes late is pointed at too, and one that was refused never`() {
        audio.there = Headset(ble, "A")
        val r = route()
        r.opened(r.ask())
        audio.mics = listOf(HeadsetInput(own, "", 1))
        r.pointAtStart(recording)
        r.until(2_000L)
        assertEquals(emptyList<Int?>(), recording.pointed)
        audio.mics += HeadsetInput(ble, "A", 5)
        r.until(3_000L)
        assertEquals(listOf<Int?>(5), recording.pointed)
        r.end()

        now = 1_000L
        recording.pointed.clear()
        repeat(2) { audio.answers += { false } }
        val refused = route()
        refused.opened(refused.ask())
        refused.pointAtStart(recording)
        refused.until(9_000L)
        assertEquals(emptyList<Int?>(), recording.pointed)
    }

    @Test
    fun `a hands-free headset is not pointed at before the recording starts, its link may be shut`() {
        val r = route()
        r.opened(r.ask())
        r.pointAtStart(recording)
        assertEquals(emptyList<Int?>(), recording.pointed)
    }

    @Test
    fun `a link that closes leaves the recorder pointed at none, even after the watch`() {
        val r = opened()
        r.until(1_500L)
        assertEquals(listOf<Int?>(2), recording.pointed)
        r.until(12_000L)
        audio.link.on = { false }
        r.until(12_500L)
        assertEquals(listOf<Int?>(2, null), recording.pointed)
        assertEquals(1, said("the link is shut, the recorder is no longer pointed"))
    }

    @Test
    fun `closed while the mode is being taken, it is given back and nothing else starts`() {
        val inside = CountDownLatch(1)
        val go = CountDownLatch(1)
        audio.audioMode = 7
        audio.link.on = { false }
        audio.onTake = {
            inside.countDown()
            go.await(2, TimeUnit.SECONDS)
        }
        val r = opened()
        closeDuring(r, inside, go) {
            assertEquals(0, audio.link.closes)
            assertEquals(0, released)
        }
        assertEquals(1, audio.takes)
        assertEquals(1, audio.leaves)
        assertEquals("nothing is asked for after the close", 1, audio.requests)
        assertEquals(7, audio.audioMode)
        assertEquals(1, audio.link.closes)
        assertEquals(1, released)
    }

    @Test
    fun `closed while the headset is asked for as the owner of the mode, a request accepted late is let go`() {
        val inside = CountDownLatch(1)
        val go = CountDownLatch(1)
        audio.audioMode = 7
        audio.link.on = { false }
        audio.answers += { true }
        audio.answers += {
            inside.countDown()
            go.await(2, TimeUnit.SECONDS)
            true
        }
        val r = opened()
        closeDuring(r, inside, go) {
            assertEquals("the mode is given back at the close", 1, audio.leaves)
            assertFalse(audio.asked)
        }
        assertEquals(2, audio.requests)
        assertFalse("nothing else would let it go, and the headset would stay on a call", audio.asked)
        assertEquals(0, holds.get())
        assertEquals(1, audio.leaves)
        assertEquals(7, audio.audioMode)
    }

    @Test
    fun `closed while voice recognition is being started, it is stopped and only then the profile let go`() {
        val inside = CountDownLatch(1)
        val go = CountDownLatch(1)
        audio.link.onStart = {
            inside.countDown()
            go.await(2, TimeUnit.SECONDS)
        }
        val r = favoured()
        r.until(2_400L)
        closeDuring(r, inside, go) {
            assertEquals("not under the start's feet", 0, audio.link.closes)
            assertEquals(0, released)
        }
        assertEquals(1, audio.link.stops)
        assertEquals(1, audio.link.closes)
        assertEquals(1, released)
    }

    @Test
    fun `closed with a look under way, what is held is given back at once`() {
        val inside = CountDownLatch(1)
        val go = CountDownLatch(1)
        val r = opened()
        assistantTakesTheMode(r)
        r.until(2_100L)
        recording.on = {
            inside.countDown()
            go.await(2, TimeUnit.SECONDS)
            own
        }
        closeDuring(r, inside, go) {
            assertEquals(1, audio.leaves)
            assertEquals(0, audio.link.closes)
        }
        assertEquals("nothing is taken or started after the close", 1, audio.takes)
        assertEquals(0, audio.link.starts)
        assertEquals(1, audio.leaves)
        assertEquals(1, audio.link.closes)
    }

    @Test
    fun `a recorder that never started lets the profile go`() {
        val r = route()
        r.ask()
        r.close(null) {}
        assertEquals(1, audio.link.closes)
        assertEquals(0, audio.link.stops + audio.takes)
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
        assertEquals(emptyList<Int?>(), recording.pointed)
    }

    @Test
    fun `below Android 12 the link is asked for once and let go only at the close`() {
        val legacy = FakeAudio(legacy = true)
        legacy.there = Headset(sco, null)
        val r = opened(legacy)
        legacy.audioMode = 7
        r.until(20_000L)
        assertEquals("no profile below Android 12", 0, legacy.link.starts + legacy.link.closes)
        assertEquals(1, legacy.requests)
        assertEquals(0, legacy.releases)
        assertEquals("the recorder is never pointed below Android 12", emptyList<Int?>(), recording.pointed)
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
        legacy.outsideCalls = false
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
    fun `the voice never stops the recorder before the close, gives back the mode it takes and names no device`() {
        val sources = listOf("PhoneVoice", "HeadsetRoute", "VoiceLinkWatch", "AndroidHeadsetAudio", "AndroidVoiceLink").associateWith { File("src/main/java/com/reau/app/phone/$it.kt").readText() }
        val voice = sources.getValue("PhoneVoice").replace(Regex("\\s+"), " ")
        assertEquals("one stop, in the close", 1, Regex("record\\.stop\\(\\)").findAll(voice).count())
        assertTrue("was.route.close(was) { runCatching { was.record.stop() } was.record.release() }" in voice)
        assertTrue("val n = now.record.read(into, 0, into.size) if (n >= 0) now.route.look(now)" in voice)
        assertTrue("record.setPreferredDevice(input?.device as AudioDeviceInfo?)" in voice)
        val profile = sources.getValue("AndroidVoiceLink").replace(Regex("\\s+"), " ")
        assertTrue("no permission is asked for", "requestPermissions" !in profile && "if (allowed) runCatching { adapter?.getProfileProxy(" in profile)
        assertTrue("only the name of no device", "device.name" !in profile && ".alias" !in profile)
        assertTrue("if (closed) letGo(service) else proxy = service as BluetoothHeadset" in profile)
        assertTrue("all.any { up.isAudioConnected(it) } -> LinkStart.IN_USE !begin(up, device) -> LinkStart.REFUSED" in profile)
        sources.forEach { (name, text) ->
            assertTrue(name, "productName" !in text)
            assertTrue("$name sets no audio mode", name == "AndroidHeadsetAudio" || ("setMode(" !in text && "audio.mode = " !in text))
        }
        val android = sources.getValue("AndroidHeadsetAudio")
        assertTrue("audio.mode = AudioManager.MODE_IN_COMMUNICATION" in android && "audio.mode = AudioManager.MODE_NORMAL" in android)
        assertTrue("USAGE_VOICE_COMMUNICATION" in android && "track.release()" in android)
    }

    /** What only a phone with a headset could show, held by the code that says it. */
    @Test
    fun `the voice waits a second for a slow look, points a BLE headset before it records, and knows Android 17`() {
        fun flat(name: String) = File("src/main/java/com/reau/app/phone/$name.kt").readText().replace(Regex("\\s+"), " ")
        val voice = flat("PhoneVoice")
        assertTrue("fifty chunks of 20 ms", "const val MIN_CHUNKS = 50" in voice && "maxOf(min, AaMicrophone.CHUNK_SAMPLES * 2 * MIN_CHUNKS)" in voice)
        assertTrue("new.route.pointAtStart(new) runCatching { new.record.startRecording() }" in voice)
        assertTrue("of the process, not of one connection", "private companion object {" in voice.substringBefore("val memory = LinkMemory(SystemClock::elapsedRealtime)"))
        assertTrue("HeadsetRoute(headsets, holds, memory, clockMs, log)" in voice)
        val android = flat("AndroidHeadsetAudio")
        assertTrue("override val assistantShutsLink: Boolean get() = Build.VERSION.SDK_INT >= 37 " in android)
        assertTrue("SDK_INT >= Build.VERSION_CODES.S && audio.communicationDevice?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO" in android)
        assertTrue("two listenings share the mode", "override fun takeMode() = ownMode.hold() override fun leaveMode() = ownMode.letGo()" in android)
        assertTrue("and one track", "if (silence == null) silence = runCatching { silentTrack() }.getOrNull()" in android)
        assertTrue("a track that would not play is let go", "}.onFailure { track.release() }.getOrThrow()" in android)
    }

    @Test
    fun `a voice recognition is noted before it starts, and the next process ends one left on`() {
        val profile = File("src/main/java/com/reau/app/phone/AndroidVoiceLink.kt").readText().replace(Regex("\\s+"), " ")
        assertTrue("note.edit { putBoolean(ON, true) } return up.startVoiceRecognition(device).also { if (!it) note.edit { remove(ON) } }" in profile)
        assertTrue("runCatching { up.stopVoiceRecognition(device) } note.edit { remove(ON) }" in profile)
        assertTrue("if (!note.contains(ON) || !permitted(context)) return" in profile)
        assertTrue("forEach { (service as BluetoothHeadset).stopVoiceRecognition(it) } } note.edit { remove(ON) } runCatching { adapter.closeProfileProxy(profile, service) }" in profile)
        val voice = File("src/main/java/com/reau/app/phone/PhoneVoice.kt").readText()
        assertTrue("once in a process, before it has any of its own", "if (first.compareAndSet(true, false)) runCatching { AndroidVoiceLink.endLeftover(context) }" in voice)
        assertTrue(
            "and when the app opens, with no projection",
            "runCatching { com.reau.app.phone.AndroidVoiceLink.endLeftover(this) }" in java.io.File("src/main/java/com/reau/app/REauApp.kt").readText(),
        )
    }
}
