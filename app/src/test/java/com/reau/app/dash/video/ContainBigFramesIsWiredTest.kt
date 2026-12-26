package com.reau.app.dash.video

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Conter quadros grandes" (R01, 11/12/2026) is fed and applied where the stream is (the codec is not on the JVM: these read the source, as the project does for its wiring). What the rules decide is
 * [BigFramesTest], [KeyframeCapOversizeTest] and [com.reau.app.stream.RtpOutputBigFramesTest]'s. Here: the switch reaches the encoder, the output and the opening, and the extra gap the pacer, nothing of it runs with the switch off, and the
 * ride log says whether it is on.
 */
class ContainBigFramesIsWiredTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()
    private val encoder = source("dash/video/DashEncoder.kt")
    private val loop = source("stream/VideoLoop.kt")
    private val output = source("stream/RtpOutput.kt")

    private fun String.between(from: String, to: String) = substringAfter(from).substringBefore(to)

    @Test
    fun `the encoder looks at a frame that is no regulated keyframe only with the switch on, after the frame has gone on`() {
        assertTrue("var containBigFrames = false" in encoder)
        val emit = encoder.between("private fun emitOutput(", "fun requestBitrate(")
        assertTrue(emit, "if (regulates(isFrame, info.flags, data)) regulateKeyframe(data) else if (containBigFrames && isFrame) regulateBigFrame(data.size)" in emit)
        assertTrue("the frame is handed on before the dip is asked", emit.indexOf("onFrame(data, isKeyFrame(info.flags), lastPtsMs)") in 0 until emit.indexOf("regulateBigFrame(data.size)"))
        val big = encoder.between("private fun regulateBigFrame(", "A transition begins on this running encoder")
        assertTrue(big, "keyframeCap.onOversizeFrame(size, BigFrames.CEILING_BYTES)" in big && "applyBitrate()" in big && "KeyframeCap.changeLine(change, bps)" in big)
        assertFalse("nothing in it touches the frame, the gate or the output", "onFrame" in big || "requestSyncFrame" in big || "release" in big)
    }

    @Test
    fun `the loop gives the switch to the encoder, the output and the opening, and says whether it is on at each start`() {
        assertTrue("created.containBigFrames = settings.containBigFrames" in loop)
        assertTrue("sendSpaced = spacedSender(g)," in loop)
        val start = loop.between("fun start(): Boolean {", "val status = thermalStatus()")
        assertTrue(start, "else if (settings.containBigFrames) rampTheOpening()" in start)
        assertTrue("the opening's ramp is the last choice, after the two that were there", start.indexOf("else if (settings.analogReturn) rampTheKeyframes()") in 0 until start.indexOf("rampTheOpening()"))
        assertTrue("log(containLine(settings.containBigFrames, g.fps))" in loop)
        val line = loop.between("private fun containLine(", "private fun startAtFullFrame")
        assertTrue(line, "\"big frames: containment on (" in line && "\"big frames: containment off\"" in line)
        val ramp = loop.between("private fun rampTheOpening() {", "fun holdVideo()")
        assertTrue("it counts for the next return of the picture, as the stream's other ramps do", "transitions.rampStarted(SystemClock.elapsedRealtime())" in ramp)
        assertTrue("its line is its own, not the restart's that the log reader counts", "stream opening (big frames contained): the keyframes start at" in ramp && "stream restart" !in ramp)
        assertTrue("the closing line", "output?.bigFramesLine()?.let(log)" in loop.between("fun stop() {", "poller?.shutdownNow()"))
    }

    @Test
    fun `the ramp of a reconnection and of the analog return are as they were`() {
        val ramp = loop.between("private fun rampTheKeyframes() {", "private fun rampTheOpening()")
        assertTrue(ramp, "keyframeCap.startRamp()?.let { log(\"stream restart: the keyframes start at" in ramp)
        val start = loop.between("fun start(): Boolean {", "val status = thermalStatus()")
        assertTrue(start, "if (settings.rampKeyframes) rampTheKeyframes()\n        else if (settings.analogReturn) rampTheKeyframes()" in start)
    }

    @Test
    fun `the extra gap goes into the pacer's slot, from the output through the loop, the session and the socket, and nowhere else`() {
        val send = output.between("private fun send(", "private fun logSps()")
        assertTrue(send, "val spaced = sendSpaced != null && !KeyframeGate.isParameterSetsOnly(annexB, key)" in send)
        assertTrue(send, "frameExtraGapNs = if (spaced) BigFrames.extraGapNs(annexB.size, BigFrames.maxSendNs(streamFps())) else 0L" in send)
        assertTrue(send, send.indexOf("frameExtraGapNs = if") in 0 until send.indexOf("nalProcessor.process(annexB)"))
        assertTrue(send, send.indexOf("nalProcessor.process(annexB)") in 0 until send.indexOf("frameExtraGapNs = 0L"))
        assertTrue("before the first packet of the frame there is nothing to be further apart from", "packetsMade > frameFirstPacket" in output)
        assertTrue(output, "if (further) checkNotNull(spaced)(packet, frameExtraGapNs) else sendRtp(packet)" in output)
        assertFalse("no wait of the output's own: a wait before the pacer's is eaten by it (review of 11/12/2026)", "extraWait" in output || "SendPacer" in output || "parkUntil" in output || "sleep" in output)
        assertTrue("sendSpaced = spacedSender(g)," in loop)
        val spacedSender = loop.between("private fun spacedSender(", "private fun packetOut(")
        assertTrue(spacedSender, "if (settings.containBigFrames) { packet, extraGapNs ->\n            dash.sendRtp(packet, extraGapNs)" in spacedSender)
        assertTrue("without the switch there is no such path", "} else null" in spacedSender)
        assertTrue("fun sendRtp(packet: ByteArray, extraGapNs: Long) = sendRtp(packet)" in loop)
        val live = source("service/LiveSides.kt")
        assertTrue(live, "override fun sendRtp(packet: ByteArray, extraGapNs: Long) = session.sendRtp(packet, extraGapNs)" in live)
        val session = source("dash/DashSession.kt")
        assertTrue(session, "socket?.sendRtp(packet, extraGapNs)" in session && "fun sendRtp(packet: ByteArray) = sendRtp(packet, 0L)" in session)
        val socket = source("dash/DashSocket.kt")
        assertTrue(socket, "fun sendRtp(data: ByteArray) = sendRtp(data, 0L)" in socket)
        assertEquals("only the video's send takes an extra", 1, Regex("""pacer\.pace\(if \(rtpSuppressed\) 0L else extraGapNs\)""").findAll(socket).count())
        assertEquals("the commands' pace is as it was", 1, Regex("""pacer\.pace\(\)""").findAll(socket).count())
        val pacer = source("dash/SendPacer.kt")
        assertTrue(pacer, "fun pace(extraGapNs: Long = 0L): Long {" in pacer && "reserve(now, extraGapNs)" in pacer && "val gap = gapNs + extraGapNs.coerceAtLeast(0L)" in pacer)
    }

    @Test
    fun `the packets are never dropped, merged or made by the contained frames' code`() {
        val big = File("src/main/java/com/reau/app/dash/video/BigFrames.kt").readText()
        assertFalse("pure rules: no codec, no socket, no clock", "MediaCodec" in big || "Socket" in big || "System." in big || "SystemClock" in big)
        assertFalse("the output never drops a frame because it is big", "droppedWhileSuspended++" in output.between("private fun noteBigFrame(", "fun bigFramesLine()"))
    }
}
