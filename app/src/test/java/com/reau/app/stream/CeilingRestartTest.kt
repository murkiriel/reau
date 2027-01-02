package com.reau.app.stream

import com.reau.app.dash.video.FrameCeiling
import com.reau.app.dash.video.KeyframeCap
import java.io.File
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The software encoder built anew for frames far over the ceiling ([CeilingRestart]), with the real way out ([RtpOutput], its [FrameCeiling]) and the real
 * regulator of the bitrate; the encoders and the compositor are made by hand here. The real ones are DashCompositorTest's and VideoLoopTest's, on a device.
 */
class CeilingRestartTest {
    private var now = 0L
    private val lines = mutableListOf<String>()
    private val packets = mutableListOf<ByteArray>()
    private val cap = KeyframeCap()
    private val output: RtpOutput = RtpOutput(
        clockMs = { now },
        log = { lines += it },
        ceiling = FrameCeiling(),
        onHeld = { from, bytes -> (from as Encoder).held(bytes) },
        sendRtp = { packets += it },
    )

    /** An encoder as the loop sees it: what it hands to the way out, what it was asked for and how many times it was let go. */
    private inner class Encoder(val name: String) {
        var bps = cap.effective(WANTED_BPS)
        var syncs = 0
        var releases = 0

        /** Every keyframe it makes is far over the ceiling. */
        var stuck = false
        private var wasHeld = false

        fun config() = output.onEncoded(this, CONFIG, false, now)

        fun p() = hand(P_FRAME, 3_000)

        fun key(bytes: Int = if (stuck) GIANT else SMALL) = hand(IDR, bytes)

        /** As the encoder of the app does: a keyframe that went out is told to the regulator, and its codec is asked for what that says. */
        private fun hand(header: Int, bytes: Int) {
            wasHeld = false
            output.onEncoded(this, byteArrayOf(0, 0, 0, 1, header.toByte()) + ByteArray(bytes - 5) { 0x11 }, header == IDR, now)
            if (header == IDR && !wasHeld) cap.onKeyframe(bytes)?.let { bps = cap.effective(WANTED_BPS) }
        }

        fun held(bytes: Int) {
            wasHeld = true
            cap.onOversizeFrame(bytes, FrameCeiling.LIMIT_BYTES, held = true)?.let { bps = cap.effective(WANTED_BPS) }
        }
    }

    private var running = Encoder(SOFTWARE).also {
        output.switchTo(it)
        it.config()
        it.key()
    }

    /** What the compositor draws on. */
    private var drawnOn = running
    private val opened = mutableListOf<Encoder>()
    private val triedAt = mutableListOf<Long>()
    private var opens = true
    private var accepts = true

    /** What the old encoder still makes while it is being replaced: as the new one opens, and again before it is let go. */
    private var lastOfTheOld = {}

    /** What the new encoder makes of the first picture the compositor draws on it. */
    private var firstPicture = { fresh: Encoder ->
        fresh.config()
        fresh.key()
    }

    private val steps: CeilingRestart.Steps<Encoder> = object : CeilingRestart.Steps<Encoder> {
        override fun open(name: String): Encoder? {
            triedAt += now
            if (!opens) return null
            return Encoder(name).also {
                opened += it
                lastOfTheOld()
            }
        }

        override fun offer(fresh: Encoder): Boolean {
            if (!accepts) fresh.releases++
            return accepts
        }

        override fun swap(fresh: Encoder) {
            lastOfTheOld()
            running.releases++
            running = fresh
            drawnOn = fresh
            firstPicture(fresh)
        }

        override fun askBitrate(fresh: Encoder) {
            fresh.bps = cap.effective(WANTED_BPS)
        }
    }
    private val restart = CeilingRestart { lines += it }

    /** A poll of the loop: the restart, or else the smaller keyframe asked of the encoder that runs. */
    private fun poll(name: String? = running.name, software: Boolean = true): Boolean {
        if (restart.poll(output, name, software, now) { steps }) return true
        if (output.takeSmallerKeyframeWanted()) running.syncs++
        return false
    }

    /** Two keyframes far over the ceiling in a row, the loop's poll after the first. */
    private fun twoGiants() {
        now += 1_000
        running.key(GIANT)
        assertFalse("one is not enough", poll())
        now += 500
        running.key(GIANT)
        assertEquals(2, output.hardHeld)
    }

    /** The stream for [ms]: a keyframe every half second, and the loop's poll every quarter. */
    private fun ride(ms: Long) {
        val until = now + ms
        while (now < until) {
            now += 250
            if (now % 500 == 0L) running.key()
            poll()
        }
    }

    /** How long each stop of the picture lasted, as the ride log says it. */
    private fun stops() = lines.mapNotNull { Regex("""stopped for (\d+) ms""").find(it)?.groupValues?.get(1)?.toLong() }

    private fun restarts() = lines.count { "restarting the software encoder $SOFTWARE" in it }

    @Test
    fun `two giants in a row build the same codec anew, and the picture goes on from it with no hole in the numbering`() {
        val old = running
        twoGiants()
        val sent = packets.size
        val asked = old.syncs
        assertTrue(poll())
        assertEquals("the same codec, opened once", listOf(SOFTWARE), opened.map { it.name })
        assertSame(opened.single(), running)
        assertSame(running, drawnOn)
        assertTrue("what it made of the first picture drawn on it was heard", packets.size > sent)
        assertEquals("the stop ends with it", listOf(500L), stops())
        assertEquals("the old one is let go once", 1, old.releases)
        assertEquals(0, running.releases)
        assertEquals("nothing more is asked of the old one", asked, old.syncs)
        val before = packets.size
        old.key(SMALL)
        assertEquals("nor is it heard", before, packets.size)
        running.p()
        val numbers = packets.map { ((it[2].toInt() and 0xFF) shl 8) or (it[3].toInt() and 0xFF) }
        assertEquals("no hole and no start over", setOf(1), numbers.zipWithNext { a, b -> (b - a) and 0xFFFF }.toSet())
        assertEquals(1, restarts())
    }

    @Test
    fun `a codec that does not open leaves the one that runs as it was`() {
        opens = false
        assertAFailedTryCostsNothing()
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `a surface that is refused lets the new encoder go and leaves the one that runs as it was`() {
        accepts = false
        assertAFailedTryCostsNothing()
        assertEquals("let go once", 1, opened.single().releases)
    }

    private fun assertAFailedTryCostsNothing() {
        val old = running
        twoGiants()
        val sent = packets.size
        val asked = old.syncs
        assertFalse(poll())
        assertEquals("it was tried", 1, triedAt.size)
        assertSame(old, running)
        assertSame(old, drawnOn)
        assertEquals(0, old.releases)
        assertEquals("the smaller keyframe is asked of it in this same poll", asked + 1, old.syncs)
        assertTrue("$lines", lines.any { "was not restarted" in it })
        now += 300
        opened.forEach {
            it.config()
            it.key(SMALL)
        }
        assertEquals("the new one is not heard", sent, packets.size)
        old.key(SMALL)
        assertTrue("the old one still is, and brings the picture back", packets.size > sent)
        assertEquals(listOf(800L), stops())
    }

    @Test
    fun `the chip's encoder is never built anew, nor one with no name, and neither counts as a try`() {
        twoGiants()
        assertFalse(poll(software = false))
        assertFalse(poll(name = null))
        assertEquals(emptyList<Long>(), triedAt)
        assertTrue(poll())
    }

    @Test
    fun `it is tried every twenty seconds at most, whatever came of the last try`() {
        opens = false
        running.stuck = true
        ride(45_000)
        assertEquals(listOf(1_000L, 21_000L, 41_000L), triedAt)
    }

    @Test
    fun `big frames that come back twenty seconds later are cut short too, not left to the way out of five seconds`() {
        ride(1_000)
        running.stuck = true
        ride(20_000)
        running.stuck = true
        ride(10_000)
        assertEquals(2, restarts())
        assertEquals(listOf(500L, 500L), stops())
    }

    @Test
    fun `a new encoder that makes them too is held like the old one, is not built again at once, and has the same way out`() {
        firstPicture = { fresh ->
            fresh.stuck = true
            fresh.config()
            fresh.key()
        }
        running.stuck = true
        ride(5_750)
        assertEquals(listOf(1_000L), triedAt)
        assertEquals("nothing of them went out", emptyList<Long>(), stops())
        ride(250)
        assertEquals("the first one five seconds after the new encoder's first goes as it is", listOf(5_500L), stops())
        assertEquals(1, restarts())
    }

    @Test
    fun `the new encoder ends with the bitrate in force, though the old one changed it while the new one was being made`() {
        val old = running
        twoGiants()
        assertEquals("at the floor after them", 204_800, cap.effective(WANTED_BPS))
        // Its last two keyframes fit: the bitrate climbs with each, and only the codec that made them is told.
        lastOfTheOld = { old.key(SMALL) }
        firstPicture = {}
        assertTrue(poll())
        assertEquals(409_600, cap.effective(WANTED_BPS))
        assertEquals(409_600, running.bps)
    }

    @Test
    fun `whatever comes, one encoder is heard and drawn on, and each of the others was let go once`() {
        val first = running
        val random = Random(1)
        repeat(10_000) {
            now += 1L + random.nextInt(600)
            opens = random.nextInt(4) > 0
            accepts = random.nextInt(4) > 0
            running.stuck = random.nextInt(5) > 0
            if (random.nextBoolean()) running.key() else running.p()
            poll()
            packets.clear()
            // One that was let go, or never had its place, may still have something to hand over.
            (listOf(first) + opened.takeLast(2)).filter { it !== running }.forEach { it.key(SMALL) }
            assertEquals(0, packets.size)
            if (random.nextInt(20) == 0) {
                running.key(SMALL)
                assertTrue("a keyframe that fits always goes out", packets.isNotEmpty())
            }
            assertSame(running, drawnOn)
            assertEquals(0, running.releases)
        }
        assertTrue("${opened.size} opened in ${restarts()} tries", opened.size > 40 && opened.size < restarts())
        assertEquals(setOf(1), (listOf(first) + opened).filter { it !== running }.map { it.releases }.toSet())
    }

    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    private fun String.between(from: String, to: String) = substringAfter(from).substringBefore(to)

    /** The codec and the compositor are not on the JVM: what hands them to the steps is read from the source, as the project does for its wiring. */
    @Test
    fun `the loop gives the steps its codec and its compositor, and its stop waits for a restart that is on`() {
        val loop = source("stream/VideoLoop.kt")
        val ask = loop.between("private fun askForSmallerKeyframe(", "\n    }\n")
        assertTrue(ask, ask.indexOf("if (restartForBigFrames(out, g, nowMs)) return\n") in 0 until ask.indexOf("out.takeSmallerKeyframeWanted()"))
        val due = loop.between("private fun restartForBigFrames(", "\n    }\n")
        assertTrue(due, "ceilingRestart.poll(out, running.openedName, running.softwareInUse, nowMs) { ceilingSteps(out, g.rebuildAction()) }\n" in due)
        assertTrue(due, "        if (done) g.syncRequested(\"ceiling\", nowMs)\n        return done" in due)
        val given = loop.between("private fun ceilingSteps(", "\n        }\n")
        assertTrue(given, "buildEncoder(out, wanted.fps, wanted.bitrateBps, wanted.encoderKeyframeSec, only = name)\n" in given)
        assertTrue("        created.onlyCodec = only\n" in loop)
        assertTrue(given, "compositor.offerOutput(checkNotNull(fresh.inputSurface)) { fresh.release() }\n" in given)
        val heard = given.indexOf("fresh.tookOver()\n")
        assertTrue("the guard hears of it before a frame is drawn on it", heard in 0 until given.indexOf("swapTo(fresh, wanted)\n"))
        assertTrue(given, "override fun askBitrate(fresh: DashEncoder) = fresh.requestBitrate(wanted.bitrateBps)" in given)
        val swap = loop.between("private fun swapTo(", "\n    }\n")
        assertTrue("the loop goes on with the new one: $swap", "        val old = encoder\n        encoder = fresh\n" in swap)
        // The stop takes the lock the poll has for the whole of a restart, and then lets go of the encoder in use; the poll is interrupted only there.
        assertTrue("    @Synchronized\n    fun stop() {\n" in loop)
        assertTrue("    private fun pollLocked() = synchronized(this) {\n" in loop)
        assertEquals(1, Regex("""poller\?\.shutdown""").findAll(loop).count())
        assertTrue("poller?.shutdownNow()\n" in loop.between("    fun stop() {\n", "\n    }\n"))
    }

    @Test
    fun `an output that was refused counts as a failed poll, so a new encoder is built as for a codec that failed`() {
        val poll = source("stream/VideoLoop.kt").between("private fun pollLocked()", "val timed = encoded.getOrNull()")
        assertTrue(poll, "failedPolls = failedPollsAfter(failedPolls, encoded.isFailure || compositor.outputRefused)\n" in poll)
        assertTrue("one build for each two seconds of it: $poll", "            if (rebuildDue(failedPolls)) {\n                failedPolls = 0\n" in poll)
        assertTrue(poll, "rebuild(g.rebuildAction())" in poll.substringAfter("if (rebuildDue(failedPolls)) {"))
    }

    private companion object {
        const val SOFTWARE = "software"
        const val WANTED_BPS = 512_000
        const val GIANT = 70_000
        const val SMALL = 9_000
        const val IDR = 0x65
        const val P_FRAME = 0x41

        /** The SPS and the PPS, as the encoder hands them over before its first frame. */
        val CONFIG = byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0xC0.toByte(), 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22)
    }
}
