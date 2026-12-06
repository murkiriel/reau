package com.reau.app.dash

import com.reau.app.dash.PanelRecovery.Outcome
import com.reau.app.stream.RtpOutput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * "Recover the dash's picture" ([PanelRecovery]): the exact order of what goes to the dash and of the waits between, with and without the navigation, the keyframe
 * before any P-frame, a press during the sequence, a second press as "not returned", the question and its answers, and the release without any of it. The clock, the
 * waiting and the dash are the test's, so no second is spent and nothing sleeps.
 */
class PanelRecoveryTest {
    private var now = 1_000_000L
    private val events = mutableListOf<String>()
    private val lines = mutableListOf<String>()
    private var navigating = true
    private var ready = true
    private var exitHeld = false
    private var exitComes = false // the joystick's exit arrives at this step of the sequence: from then on the dash is held by it
    private var exitHeldNow = false
    private var failAt: String? = null

    private fun event(what: String) {
        events += "t=${now - START} $what"
    }

    private inner class FakeIo : PanelRecovery.Io {
        private fun go(name: String): Boolean {
            event(name)
            if (failAt == name) throw IllegalStateException("$name failed")
            return true
        }
        override fun ready() = ready
        override fun releaseExit(): Boolean {
            if (exitHeld) event("release exit")
            return exitHeld.also { exitHeld = false }
        }
        override fun navigating() = navigating
        override fun videoState() = "profile B, 2.0 fps, 190 kbps over the last 10 s, last keyframes 11200/9800/12100 B"
        override fun wallClock() = "14:23:05"
        override fun pauseVideo() { go("pause video") }
        override fun exitHolds() = exitHeldNow
        override fun projectionOff() = if (exitHeldNow) false.also { event("05 56=AA NOT SENT") } else go("05 56=AA")
        override fun navigationOff(): Boolean {
            if (exitComes) exitHeldNow = true // the exit came a moment before this step: the hold is on and the step is refused
            return if (exitHeldNow) false.also { event("06 05=AA NOT SENT") } else go("06 05=AA")
        }
        override fun projectionOn() = if (exitHeldNow) false.also { event("05 56=55 NOT SENT") } else go("05 56=55")
        override fun navigationOn() = if (exitHeldNow) false.also { event("06 05=55 NOT SENT") } else go("06 05=55")
        override fun routeCard() = if (exitHeldNow) false.also { event("route card NOT SENT") } else go("route card")
        override fun resumeVideo() { go("resume video") }
        override fun release() { go("release") }
        override fun ask() { go("ask") }
        override fun dismissQuestion() { go("dismiss question") }
    }

    private var onWait: suspend (Long) -> Unit = {}

    private fun recovery(debugBuild: Boolean = true, io: PanelRecovery.Io = FakeIo()) = PanelRecovery(
        io, { ms -> event("wait $ms"); now += ms; onWait(ms) }, { now }, debugBuild, { lines += it },
    )

    private fun press(r: PanelRecovery = recovery()): Outcome = runBlocking { r.press() }

    @Test
    fun `with the navigation on, the video held, 05 56 AA, 06 05 AA, 2 s, 05 56 55, 06 05 55, the route card, 150 ms, the video again, in this order and at these times`() {
        assertEquals(Outcome.DONE, press())
        assertEquals(
            listOf(
                "t=0 pause video",
                "t=0 06 05=AA",
                "t=0 05 56=AA",
                "t=0 wait 2000",
                "t=2000 05 56=55",
                "t=2000 06 05=55",
                "t=2000 route card",
                "t=2000 wait 150",
                "t=2150 resume video",
                "t=2150 release",
                "t=2150 ask",
            ),
            events,
        )
    }

    @Test
    fun `with no navigation the latch still goes back after the 06 05 AA, and only the route card is left out`() {
        navigating = false
        assertEquals(Outcome.DONE, press())
        assertEquals(
            listOf(
                "t=0 pause video", "t=0 06 05=AA", "t=0 05 56=AA", "t=0 wait 2000", "t=2000 05 56=55", "t=2000 06 05=55", "t=2000 wait 150",
                "t=2150 resume video", "t=2150 release", "t=2150 ask",
            ),
            events,
        )
        assertTrue(lines.single().contains("06 05=55 sent, no navigation: no route card"))
    }

    @Test
    fun `the 06 05 AA always comes before the wait and the 06 05 55 always after it, with or without the navigation`() {
        for (nav in listOf(true, false)) {
            events.clear()
            navigating = nav
            press()
            val names = events.map { it.substringAfter(' ') }
            val off = names.indexOf("06 05=AA")
            val wait = names.indexOf("wait 2000")
            val on = names.indexOf("06 05=55")
            val video = names.indexOf("resume video")
            assertTrue("navigation $nav: $names", off in 0 until wait && wait < on && on < video && off < names.indexOf("05 56=AA") && names.indexOf("05 56=AA") < wait && wait < names.indexOf("05 56=55"))
            assertEquals("the 06 05 AA goes first, as in the exit, and once", 1, names.count { it == "06 05=AA" })
        }
    }

    @Test
    fun `the exit of the joystick that comes before the first step leaves the dash alone, the video comes back as before and the rider is not asked`() {
        exitComes = true
        assertEquals(Outcome.DONE, press())
        assertEquals(
            listOf("t=0 pause video", "t=0 06 05=AA NOT SENT", "t=0 resume video", "t=0 release"),
            events.filter { it != "t=0 ask" },
        )
        assertFalse("no question about a picture that was not touched", events.any { it.endsWith("ask") })
        assertEquals(0, events.count { it.contains("wait") })
        assertTrue(lines.single(), lines.single().contains("steps: video held, 06 05=AA NOT SENT, exit held: dash left alone, video resumed as the exit allows"))
        for (never in listOf("05 56=55", "06 05=55", "route card", "05 56=AA")) assertFalse(never, events.any { it.contains(never) })
    }

    @Test
    fun `the exit that comes during the 2 s wait stops the way back, no 05 56 55, no 06 05 55 and no card`() {
        onWait = { ms -> if (ms == PanelRecovery.OFF_WAIT_MS) exitHeldNow = true }
        assertEquals(Outcome.DONE, press())
        val names = events.map { it.substringAfter(' ') }
        assertEquals(listOf("pause video", "06 05=AA", "05 56=AA", "wait 2000", "resume video", "release"), names)
        assertTrue(lines.single(), lines.single().contains("wait 2000 ms, exit held: dash left alone, video resumed as the exit allows"))
    }

    @Test
    fun `the wait after the projection off is 2 s and the one before the keyframe is between 100 and 200 ms`() {
        assertEquals(2_000L, PanelRecovery.OFF_WAIT_MS)
        assertTrue(PanelRecovery.KEYFRAME_WAIT_MS in 100L..200L)
    }

    @Test
    fun `each press writes one line with the time, the video's state before and the steps`() {
        press()
        val line = lines.single()
        assertEquals(
            "picture recovery at 14:23:05: video before: profile B, 2.0 fps, 190 kbps over the last 10 s, last keyframes 11200/9800/12100 B; " +
                "steps: video held, 06 05=AA sent, 05 56=AA sent, wait 2000 ms, 05 56=55 sent, 06 05=55 sent, route card sent, wait 150 ms, video restarted (SPS, PPS and keyframe first, then the frames)",
            line,
        )
    }

    @Test
    fun `the 06 05 AA that was not sent says so in the line and the sequence goes on`() {
        val io = object : PanelRecovery.Io by FakeIo() {
            override fun navigationOff() = false
        }
        assertEquals(Outcome.DONE, press(recovery(io = io)))
        assertTrue(lines.single(), lines.single().contains("video held, 06 05=AA NOT SENT, 05 56=AA sent, wait 2000 ms"))
    }

    @Test
    fun `a step that was not sent says so in the line`() {
        val io = object : PanelRecovery.Io by FakeIo() {
            override fun navigationOn() = false
        }
        press(recovery(io = io))
        assertTrue(lines.single(), lines.single().contains("06 05=55 NOT SENT, route card sent"))
    }

    /** What the dash would see of the video: the encoder offers frames all the time; a stopped stream takes none, a new one lets nothing out before a keyframe. */
    private class ScriptedVideo {
        val sent = mutableListOf<String>()
        var live = true
        private val encoder = Any()
        private var output = RtpOutput { sent += header(it) }.also { it.switchTo(encoder) }
        private val config = bytes(0, 0, 0, 1, 0x67, 0x42, 0xC0, 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22)
        private val idr = bytes(0, 0, 0, 1, 0x65, 0x33, 0x34)
        private val pFrame = bytes(0, 0, 0, 1, 0x41, 0x01)

        fun stop() { live = false }

        fun restart() {
            sent += "-- new stream --"
            output = RtpOutput { sent += header(it) }.also { it.switchTo(encoder) }
            live = true
        }

        /** The encoder's next frames: a P-frame, the parameter sets, a P-frame, the keyframe, a P-frame. */
        fun encoderTick(atMs: Long) {
            if (!live) return
            output.onEncoded(encoder, pFrame, isKey = false, ptsMs = atMs)
            output.onEncoded(encoder, config, isKey = false, ptsMs = atMs)
            output.onEncoded(encoder, pFrame, isKey = false, ptsMs = atMs + 1)
            output.onEncoded(encoder, idr, isKey = true, ptsMs = atMs + 2)
            output.onEncoded(encoder, pFrame, isKey = false, ptsMs = atMs + 3)
        }

        private fun header(packet: ByteArray) = "NAL 0x%02X".format(packet[12].toInt() and 0xFF)
        private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    }

    @Test
    fun `no P-frame reaches the dash between the projection off and the new stream, and the new stream opens with its parameter sets and keyframe in one unit`() {
        val video = ScriptedVideo()
        video.encoderTick(0)
        val before = video.sent.toList()
        assertEquals("the stream was going: the keyframe unit (SPS, PPS, IDR) and then a P-frame", listOf("NAL 0x67", "NAL 0x41"), before)
        val io = object : PanelRecovery.Io by FakeIo() {
            override fun pauseVideo() { video.stop(); event("pause video") }
            override fun resumeVideo() { video.restart(); event("resume video") }
        }
        // While the sequence waits, the encoder (a frame thread of its own) keeps offering frames: a stopped stream takes none.
        onWait = { ms -> video.encoderTick(now); assertTrue("the wait of $ms ms is spent with no video", video.sent == before) }
        press(recovery(io = io))
        assertEquals("nothing went out while the video was held", before, video.sent.take(before.size))
        assertEquals("-- new stream --", video.sent[before.size])
        // After the restart the encoder's first offer is a P-frame, then the sets, a P-frame and the keyframe: the dash still sees the keyframe unit first.
        video.encoderTick(5_000)
        assertEquals(listOf("-- new stream --", "NAL 0x67", "NAL 0x41"), video.sent.drop(before.size))
    }

    @Test
    fun `a press during the sequence does nothing`() {
        val r = recovery()
        var inner: Outcome? = null
        onWait = { ms -> if (ms == PanelRecovery.OFF_WAIT_MS) inner = r.press() }
        assertEquals(Outcome.DONE, runBlocking { r.press() })
        assertEquals(Outcome.BUSY, inner)
        assertEquals("one sequence only", 1, events.count { it.endsWith("05 56=AA") })
        assertEquals("and no line for the press that did nothing", 1, lines.size)
    }

    @Test
    fun `after the sequence a new press runs again`() {
        press(); events.clear()
        now += 5_000
        assertEquals(Outcome.DONE, press())
        assertEquals(1, events.count { it.endsWith("05 56=AA") })
    }

    @Test
    fun `a second press within a minute counts as not returned for the first, and the old question goes`() {
        val r = recovery()
        press(r)
        lines.clear(); events.clear()
        now += 30_000
        press(r)
        assertTrue(events.first(), events.first().endsWith("dismiss question"))
        assertEquals("picture recovery of 14:23:05: result=not returned (pressed again within 60 s)", lines.first())
        assertEquals(2, lines.size)
    }

    /** A press, and another [gapMs] after the first one's press began (the sequence itself takes its two waits). */
    private fun twoPresses(gapMs: Long): List<String> {
        val r = recovery()
        press(r)
        lines.clear()
        now += gapMs - PanelRecovery.OFF_WAIT_MS - PanelRecovery.KEYFRAME_WAIT_MS
        press(r)
        return lines.toList()
    }

    @Test
    fun `the minute is counted from the press, at 60 s it is still not returned, a millisecond past it nobody answered`() {
        assertTrue(twoPresses(60_000).first().contains("result=not returned (pressed again within 60 s)"))
        lines.clear()
        assertTrue(twoPresses(60_001).first().contains("result=no answer (never answered)"))
    }

    @Test
    fun `the rider's yes and no go to the log, and take the question away`() {
        val r = recovery()
        press(r); lines.clear(); events.clear()
        r.answer(returned = true)
        assertEquals(listOf("picture recovery of 14:23:05: result=returned (answered)"), lines)
        assertEquals(listOf("t=2150 dismiss question"), events)
        press(r); lines.clear()
        r.answer(returned = false)
        assertEquals(listOf("picture recovery of 14:23:05: result=not returned (answered)"), lines)
    }

    @Test
    fun `an answer with no question pending writes nothing and a question is answered once`() {
        val r = recovery()
        r.answer(true)
        assertTrue(lines.isEmpty())
        press(r); lines.clear()
        r.answer(true); r.answer(false)
        assertEquals(1, lines.size)
    }

    @Test
    fun `the end of the projection with the question open is no answer`() {
        val r = recovery()
        press(r); lines.clear()
        r.projectionEnded()
        assertEquals(listOf("picture recovery of 14:23:05: result=no answer (the projection ended)"), lines)
        r.projectionEnded()
        assertEquals(1, lines.size)
    }

    @Test
    fun `with the dash not receiving nothing is touched and the line says why`() {
        ready = false
        assertEquals(Outcome.NOT_READY, press())
        assertTrue(events.isEmpty())
        assertTrue(lines.single(), lines.single().startsWith("picture recovery at 14:23:05: not run, the dash is not receiving"))
    }

    @Test
    fun `with the rider's exit holding the projection the press ends the hold, asks the question, and runs no off and on sequence`() {
        exitHeld = true
        val r = recovery()
        assertEquals(Outcome.DONE, press(r))
        assertEquals("the exit's release, the question; no 05 56=AA, no waits, no video touched", listOf("t=0 release exit", "t=0 ask"), events)
        assertTrue(lines.single(), lines.single().startsWith("picture recovery at 14:23:05: the rider's exit held the projection; released"))
        // The next press is the normal sequence (nothing is held any more), and being within a minute of the last it closes that one as "not returned".
        events.clear(); lines.clear()
        now += 10_000
        assertEquals(Outcome.DONE, press(r))
        assertTrue(lines.first(), lines.first().contains("result=not returned (pressed again within 60 s)"))
        assertTrue(events.toString(), events.any { it.endsWith("pause video") })
    }

    @Test
    fun `two presses that each end the rider's exit close the question of the first as not returned`() {
        val r = recovery()
        exitHeld = true
        press(r)
        lines.clear(); events.clear()
        now += 10_000
        exitHeld = true
        assertEquals(Outcome.DONE, press(r))
        assertTrue(lines.toString(), lines.first().contains("result=not returned (pressed again within 60 s)"))
        assertEquals(listOf("t=10000 release exit", "t=10000 dismiss question", "t=10000 ask"), events)
    }

    @Test
    fun `with the rider's exit holding the projection and the dash not ready the press releases nothing and answers as it does with no exit`() {
        exitHeld = true
        ready = false
        assertEquals(Outcome.NOT_READY, press())
        assertTrue("the exit stays held, no question is asked", exitHeld)
        assertTrue(events.toString(), events.isEmpty())
        assertTrue(lines.single(), lines.single().startsWith("picture recovery at 14:23:05: not run, the dash is not receiving"))
        // The dash ready again: the same press ends the hold.
        ready = true
        lines.clear()
        assertEquals(Outcome.DONE, press())
        assertEquals(listOf("t=0 release exit", "t=0 ask"), events)
    }

    @Test
    fun `in a release the press touches nothing, not even the rider's exit`() {
        exitHeld = true
        assertEquals(Outcome.UNAVAILABLE, runBlocking { recovery(debugBuild = false).press() })
        assertTrue(events.isEmpty())
        assertTrue(exitHeld)
    }

    @Test
    fun `a step that throws leaves the video running again and nothing held`() {
        failAt = "05 56=AA"
        try {
            press()
            fail("the failure should reach the caller")
        } catch (e: IllegalStateException) {
            assertEquals("05 56=AA failed", e.message)
        }
        assertEquals(listOf("pause video", "06 05=AA", "05 56=AA", "release", "resume video"), events.map { it.substringAfter(' ') })
        assertTrue(lines.single(), lines.single().endsWith("INTERRUPTED, video restarted"))
        assertEquals("the button works again", Outcome.DONE, run { failAt = null; events.clear(); press() })
    }

    @Test
    fun `a sequence cancelled while it waits restarts the video`() {
        onWait = { throw kotlinx.coroutines.CancellationException("cancelled") }
        try {
            press()
            fail("the cancellation should reach the caller")
        } catch (e: kotlinx.coroutines.CancellationException) {
            assertEquals("cancelled", e.message)
        }
        assertTrue(events.map { it.substringAfter(' ') }.takeLast(2) == listOf("release", "resume video"))
    }

    @Test
    fun `a release does nothing at all, no press, no step, no question and no line`() {
        val untouchable = object : PanelRecovery.Io {
            private fun no(): Nothing = throw AssertionError("a release touched the dash")
            override fun ready() = no()
            override fun releaseExit() = no()
            override fun navigating() = no()
            override fun videoState() = no()
            override fun wallClock() = no()
            override fun pauseVideo() = no()
            override fun exitHolds() = no()
            override fun projectionOff() = no()
            override fun navigationOff() = no()
            override fun projectionOn() = no()
            override fun navigationOn() = no()
            override fun routeCard() = no()
            override fun resumeVideo() = no()
            override fun release() = no()
            override fun ask() = no()
            override fun dismissQuestion() = no()
        }
        val r = recovery(debugBuild = false, io = untouchable)
        assertEquals(Outcome.UNAVAILABLE, press(r))
        assertTrue(lines.isEmpty())
        // The answers and the end of the projection find nothing pending in a release either.
        r.answer(true); r.projectionEnded()
        assertTrue(lines.isEmpty())
        assertNull("no tool is built for a release", PanelRecovery.forBuild(untouchable, {}, { 0L }, debugBuild = false))
        assertFalse(PanelRecovery.forBuild(FakeIo(), {}, { 0L }, debugBuild = true) == null)
    }

    private companion object {
        const val START = 1_000_000L
    }
}
