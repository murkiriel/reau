package com.reau.app.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Where the watch over the video's way out ([OutputWatch]) is hooked in, read from the sources (the real wiring needs Android): the way out's buffers are marked around [RtpOutput.onEncoded] and never inside it,
 * the compositor's frames at their submission, the poll's start and end outside the loop's lock; the poll reads the counts without the sender's monitor; the watch looks from a thread of its own and only writes (a reaction, the
 * debug build's switch, is the business of OutputStallReactionIsWiredTest: nothing else is reopened, restarted or asked for).
 */
class OutputWatchIsWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private val loop = code(File(main, "stream/VideoLoop.kt").readText())
    private val rtp = code(File(main, "stream/RtpOutput.kt").readText())
    private val watch = code(File(main, "stream/OutputWatch.kt").readText())
    private val encoder = code(File(main, "dash/video/DashEncoder.kt").readText())
    private val socket = code(File(main, "dash/DashSocket.kt").readText())

    private fun code(text: String): String =
        text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("(?m)(^|\\s)//.*$"), "")

    @Test
    fun `the counts of the poll are not behind the sender's monitor`() {
        assertFalse("takeCounts is synchronized on the output", Regex("@Synchronized\\s+fun takeCounts").containsMatchIn(rtp))
        assertTrue(rtp, "fun takeCounts(): Counts = synchronized(countsLock) {" in rtp)
        // The only writers of the counts take the same small lock, and none of them sends while holding it.
        val writer = rtp.substringAfter("synchronized(countsLock) {").substringBefore("            if (key) {\n                onKeyframe")
        assertTrue(writer, "frames++" in writer && "sendRtp" !in writer && "packetizer" !in writer && "nalProcessor" !in writer)
    }

    @Test
    fun `the lines the stop reads of the output are texts kept by the writers, read without the sender's monitor`() {
        for (name in listOf("shapeLine", "bigFramesLine", "frameNumGaps")) {
            assertFalse("$name is synchronized on the output", Regex("@Synchronized\\s+fun $name").containsMatchIn(rtp))
        }
        assertTrue(rtp, "@Volatile private var shapeText: String?" in rtp && "@Volatile private var bigFramesText: String?" in rtp && "@Volatile private var gapsText: String?" in rtp)
        assertTrue(rtp, "fun bigFramesLine(): String? = bigFramesText" in rtp && "fun frameNumGaps(): String? = gapsText" in rtp)
        assertFalse("the stop must not reach the shape's own state", Regex("fun shapeLine\\(\\)[^\\n]*shape\\.line").containsMatchIn(rtp))
    }

    @Test
    fun `the buffers are marked around the hand-over, with the end in a finally`() {
        assertTrue(loop, "w?.emitStarted()\n            try {\n                out.onEncoded(created, data, isKey, ptsMs)\n            } finally {\n                w?.emitEnded()" in loop)
    }

    @Test
    fun `the compositor's frames and the recording's writes are marked, and the poll's start and end sit outside its lock`() {
        assertTrue(loop, "created.onSubmitted = w?.let { it::drawn }" in loop)
        assertEquals("both the start and the swap of the output give the encoder's own submission, which marks", 2, Regex("onFrameSubmitted = fresh::frameSubmitted").findAll(loop).count())
        assertTrue(encoder, "pending.submitted(ptsMs, System.nanoTime())\n        onSubmitted?.invoke()" in encoder)
        assertTrue(loop, "private fun poll() {\n        val w = watch\n        w?.pollStarted()\n        pollLocked()\n        w?.pollEnded()\n    }" in loop)
        assertTrue(loop, "w.noteRecord(System.nanoTime() - startNs)" in loop)
        assertTrue(loop, "r.write(nal, key, ptsMs)" in loop)
    }

    @Test
    fun `the socket's send is timed on its own, around the one call`() {
        assertTrue(
            socket,
            "val sendStartNs = System.nanoTime()\n            try {\n                rtpSocket.send(DatagramPacket(data, data.size, rtpDest.address, rtpDest.port))\n" +
                "            } finally {\n                RtpSendTime.note(System.nanoTime() - sendStartNs)\n            }" in socket,
        )
    }

    @Test
    fun `the watch looks from a thread of its own, a daemon, every half second, and its look cannot throw out of it`() {
        assertTrue(loop, "Thread(it, \"video-output-watch\").apply { isDaemon = true }" in loop)
        assertTrue(loop, "it.scheduleWithFixedDelay({ runCatching { w.tick() } }, OutputWatch.TICK_MS, OutputWatch.TICK_MS, TimeUnit.MILLISECONDS)" in loop)
        assertEquals(500L, OutputWatch.TICK_MS)
        assertTrue(loop, "watcher?.shutdownNow()" in loop && "watch?.close()" in loop)
    }

    @Test
    fun `the stop closes the watch before it reads the output, which waits for a send that is stuck`() {
        val stop = loop.substringAfter("fun stop() {")
        val close = stop.indexOf("watch?.close()")
        assertTrue(stop, close in 0 until stop.indexOf("output?.shapeLine()"))
        assertTrue(stop, stop.indexOf("watcher?.shutdownNow()") in 0 until close)
        assertTrue(stop, close < stop.indexOf("output?.heldBack") && close < stop.indexOf("output?.idrWithheld") && close < stop.indexOf("output?.bigFramesLine()"))
    }

    @Test
    fun `what the poll asks of the output is not behind the sender's monitor`() {
        assertFalse(rtp, Regex("@Synchronized\\s+fun takeKeyframeWanted").containsMatchIn(rtp))
        assertFalse(rtp, Regex("@Synchronized\\s+get\\(\\) = gate").containsMatchIn(rtp) || "@Synchronized get() = gate.dropped" in rtp || "@Synchronized get() = nalProcessor.withheldIdr" in rtp)
        assertTrue(rtp, "keyframeWanted.getAndSet(false)" in rtp)
    }

    @Test
    fun `the watch only writes and reacts to nothing`() {
        for (never in listOf("requestSyncFrame", "restartStream", "rebuild", "disconnect", "interrupt", "reopen", "holdUntilKeyframe", "suspend", "sendRtp", "Thread(", "synchronized(this)", "Socket")) {
            assertFalse("$never has no place in the watch", never in watch)
        }
    }
}
