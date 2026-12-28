package com.reau.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.TimeZone

/** The phone's counter of the FPS test card (debug build): what the video publishes, when nothing is, the times of the frames, and how it is wired. */
class FpsCardMirrorTest {
    private var wall = 0L
    private val mirror = FpsCardMirror(debugBuild = true)
    private val times = FpsCardTimes(debugBuild = true, wallMs = { wall })

    @Test
    fun `the number published is the frame's, with its pace`() {
        mirror.open()
        mirror.publish(0, 6)
        assertEquals(0L to 6, FpsCardMirror.frameOf(mirror.shown) to FpsCardMirror.rateOf(mirror.shown))
        mirror.publish(123_456, 4)
        assertEquals(123_456L to 4, FpsCardMirror.frameOf(mirror.shown) to FpsCardMirror.rateOf(mirror.shown))
    }

    @Test
    fun `with no counter open nothing is published, and closing the last one takes the number away`() {
        mirror.publish(7, 6)
        assertEquals(FpsCardMirror.NONE, mirror.shown)
        mirror.open()
        mirror.open()
        mirror.publish(8, 6)
        mirror.close()
        assertEquals("one counter still open", 8L, FpsCardMirror.frameOf(mirror.shown))
        mirror.close()
        assertEquals(FpsCardMirror.NONE, mirror.shown)
        mirror.publish(9, 6)
        assertEquals(FpsCardMirror.NONE, mirror.shown)
        mirror.close()
        mirror.open()
        mirror.publish(10, 6)
        assertEquals("a close too many is not owed by the next one", 10L, FpsCardMirror.frameOf(mirror.shown))
    }

    @Test
    fun `the end of the card takes the number away`() {
        mirror.open()
        mirror.publish(3, 6)
        mirror.clear()
        assertEquals(FpsCardMirror.NONE, mirror.shown)
    }

    @Test
    fun `a release publishes nothing, says no trial and times nothing`() {
        val release = FpsCardMirror(debugBuild = false)
        val releaseTimes = FpsCardTimes(debugBuild = false, wallMs = { wall })
        release.open()
        release.publish(1, 6)
        release.videoStarted(this, sooner = true)
        repeat(FpsCardTimes.TIMES_BATCH) {
            releaseTimes.handing(it.toLong(), it.toLong())
            assertNull(releaseTimes.sent(it.toLong()))
        }
        assertEquals(FpsCardMirror.NONE, release.shown)
        assertNull(release.pictureSooner)
        assertNull(releaseTimes.restartTimes())
    }

    @Test
    fun `the trial is the running video's, and an older video stopping late does not take it away`() {
        val old = Any()
        val new = Any()
        assertNull(mirror.pictureSooner)
        mirror.videoStarted(old, sooner = true)
        assertEquals(true, mirror.pictureSooner)
        mirror.videoStarted(new, sooner = false)
        mirror.videoStopped(old)
        assertEquals(false, mirror.pictureSooner)
        mirror.videoStopped(new)
        assertNull(mirror.pictureSooner)
    }

    @Test
    fun `a number that stops changing is not shown as if it were running`() {
        val watch = FpsCardMirror.Watch()
        val five = FpsCardMirror.packed(5, 6)
        assertEquals(five, watch.look(five, 1_000))
        assertEquals(five, watch.look(five, 1_000 + FpsCardMirror.STALE_MS))
        assertEquals(FpsCardMirror.NONE, watch.look(five, 1_001 + FpsCardMirror.STALE_MS))
        val six = FpsCardMirror.packed(6, 6)
        assertEquals(six, watch.look(six, 9_000))
        assertEquals(FpsCardMirror.NONE, watch.look(FpsCardMirror.NONE, 9_001))
    }

    private fun frame(n: Long, afterMs: Long): String? {
        times.handing(n, stampMs = n * 100)
        wall += afterMs
        return times.sent(n * 100)
    }

    @Test
    fun `the times go to the log a batch at a time, each frame matched by its stamp`() {
        val zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            wall = 1_000
            val lines = (0L until FpsCardTimes.TIMES_BATCH).map { frame(it, afterMs = 40) }
            assertTrue("no line before the batch is full: $lines", lines.dropLast(1).all { it == null })
            val line = checkNotNull(lines.last())
            assertTrue(line, line.startsWith("fps test card times (frame@handed to the encoder+ms to its last packet sent): 0@00:00:01.000+40, 1@00:00:01.040+40, "))
            assertTrue(line, line.endsWith("19@00:00:01.760+40"))
            assertNull("a stamp that was never handed", times.sent(123_456))
            assertNull(frame(20, afterMs = 5))
            assertNull("sent twice is timed once", times.sent(2_000))
            assertTrue("what is left goes out when the card goes off", checkNotNull(times.restartTimes()).endsWith(": 20@00:00:01.800+5"))
            assertNull(times.restartTimes())
        } finally {
            TimeZone.setDefault(zone)
        }
    }

    @Test
    fun `no more than the limit is timed until the card goes on again`() {
        val lines = (0L until FpsCardTimes.TIMES_LIMIT + 100).mapNotNull { frame(it, afterMs = 1) }
        assertEquals(FpsCardTimes.TIMES_LIMIT / FpsCardTimes.TIMES_BATCH, lines.size)
        assertTrue(lines.last(), lines.last().endsWith("(limit of ${FpsCardTimes.TIMES_LIMIT} frames: no more until the card goes on again)"))
        times.restartTimes()
        val again = (0L until FpsCardTimes.TIMES_BATCH).mapNotNull { frame(it, afterMs = 1) }
        assertEquals(1, again.size)
    }

    @Test
    fun `a picture is told as sent after its last packet, with its stamp, and never a parameter-sets buffer`() {
        var packets = 0
        val told = mutableListOf<Pair<Long, Int>>()
        val encoder = Any()
        val output = com.reau.app.stream.RtpOutput(closePictures = true, onPictureSent = { told += it to packets }, sendRtp = { packets++ })
        output.switchTo(encoder)
        val config = byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0x00, 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22)
        val idr = byteArrayOf(0, 0, 0, 1, 0x65) + ByteArray(3_000) { 0x33 }
        output.onEncoded(encoder, config, isKey = false, ptsMs = 1)
        assertEquals(emptyList<Pair<Long, Int>>(), told)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 166)
        assertEquals("after every packet of the picture and the one that closes it", listOf(166L to packets), told)
        assertTrue(packets > 2)
    }

    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the compositor publishes the number drawn on the frame, only when the encoder took it, and drops it with the card or the output`() {
        val compositor = source("video/DashCompositor.kt")
        val draw = compositor.substringAfter("private fun drawAndPost(").substringBefore("if (gl.hasPreview && hasImage) drawPreview()")
        assertTrue(draw, draw.contains("val testFrame = testDelivered\n"))
        assertTrue("the number on the card is the one published", draw.contains("FpsTestCard.cells(testFrame, testRate)"))
        assertTrue(
            draw,
            draw.contains("if (testRate > 0 && posted) {\n            mirror.publish(testFrame, testRate)\n            countTestFrame(testRate)\n        }"),
        )
        assertEquals("published from there only", 1, Regex("""mirror\.publish\(""").findAll(compositor).count())
        assertTrue("timed from before it is handed", draw.indexOf("cardTimes.handing(testFrame, stampMs)") in 0 until draw.indexOf("gl.post(stampMs)"))
        val apply = compositor.substringAfter("private fun applyTestRate(").substringBefore("if (rate > 0) {")
        assertTrue(apply, apply.contains("mirror.clear()") && apply.contains("cardTimes.restartTimes()?.let(log)"))
        val leave = compositor.substringAfter("fun clearOutput(").substringBefore("\n    }\n")
        assertTrue(leave, leave.contains("if (!turns.leaves(turn)) return@runCatching") && leave.contains("mirror.clear()"))
    }

    @Test
    fun `the loop says the trial as its video took it, and tells the pictures that went`() {
        val loop = source("stream/VideoLoop.kt")
        assertTrue(loop.contains("closePictures = trials.pictureSooner,"))
        assertTrue(loop.contains("FpsCardMirror.shared.videoStarted(this, trials.pictureSooner)"))
        assertTrue(loop.substringAfter("fun stop()").substringBefore("private fun poll").contains("FpsCardMirror.shared.videoStopped(this)"))
        assertTrue(loop.contains("onPictureSent = { stampMs -> FpsCardTimes.shared.sent(stampMs)?.let(log) },"))
    }

    @Test
    fun `the screen stays on and the video publishes only while the counter is on a window`() {
        val counter = File("src/debug/java/com/reau/app/devtools/FpsCounter.kt").readText()
        val on = counter.substringAfter("override fun onAttachedToWindow()").substringBefore("override fun")
        val off = counter.substringAfter("override fun onDetachedFromWindow()").substringBefore("override fun")
        assertTrue(on, on.contains("keepScreenOn = true") && on.contains("mirror.open()"))
        assertTrue(off, off.contains("keepScreenOn = false") && off.contains("mirror.close()") && off.contains("removeCallbacks(look)"))
        assertEquals(1, Regex("""keepScreenOn = true""").findAll(counter).count())
        assertEquals(1, Regex("""mirror\.open\(\)""").findAll(counter).count())
        assertTrue("the same drawing as the dash's", counter.contains("ink.draw(cells, w, h)") && counter.contains("FpsTestCardInk()"))
        assertTrue(counter.contains("Modifier.fillMaxSize().countsAsTouch()"))
    }

    @Test
    fun `the counter is opened from the test card's section with the card on, and a release has an empty one`() {
        val panel = source("ui/FitPanel.kt")
        val section = panel.substringAfter("private fun FpsTestCardSection(").substringBefore("\n}\n")
        assertTrue(section.substringAfter("if (s.fpsTestCard) {").contains("FpsCounterRow(LocalFpsCounter.current)"))
        assertTrue(source("ui/AndroidAutoScreen.kt").contains("if (counter && fit?.settings?.fpsTestCard == true) FpsCounterDialog(onClose = { counter = false })"))
        val release = File("src/release/java/com/reau/app/devtools/FpsCounter.kt").readText()
        assertTrue(release.contains("fun FpsCounterRow(onOpen: () -> Unit) = Unit") && release.contains("fun FpsCounterDialog(onClose: () -> Unit) = Unit"))
        assertTrue(listOf("FpsCardMirror", "View", "keepScreenOn").none { release.substringAfter("package").contains("import com.reau.app.video.$it") || release.contains("$it(") })
    }
}
