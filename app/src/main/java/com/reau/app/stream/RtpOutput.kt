package com.reau.app.stream

import com.reau.app.dash.video.BigFrames
import com.reau.app.dash.video.FrameCeiling
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.dash.video.FrameNumWatch
import com.reau.app.dash.video.NalProcessor
import com.reau.app.dash.video.RtpContinuity
import com.reau.app.dash.video.RtpNumbers
import com.reau.app.dash.video.RtpPacketizer
import com.reau.app.dash.video.SpsReport

/**
 * The way out of the encoder, for one stream to the dash:
 *
 *     encoder buffer ──▶ KeyframeGate ──▶ NalProcessor ──▶ RtpPacketizer ──▶ [sendRtp]
 *
 * One per stream: a new stream gets a new RTP sequence and source id (unless it is given those of the stream before, [rtp]), and starts with its gate closed. It hears one
 * encoder at a time ([switchTo]); what another one still hands over is ignored, so an encoder swap never mixes two
 * encoders' frames. No Android in here: it runs in a plain JVM test with hand-made buffers.
 *
 * [tap], if given, is handed every unit after it was sent, with whether it is a keyframe and its frame's time: that
 * is where the recording ([H264Recorder]) listens.
 *
 * Every method may be called from any thread; the encoders' output threads call [onEncoded].
 */
// Optional hooks with defaults, each one listener of the sent stream; a holder class would only move them (26/11/2026). One method each for the gate, the hold and the counts.
@Suppress("LongParameterList", "TooManyFunctions")
internal class RtpOutput(
    private val tap: ((ByteArray, Boolean, Long) -> Unit)? = null,
    /** Told after each keyframe went out: its bytes and how many RTP packets it took (for the line written when the dash goes quiet). */
    private val onKeyframe: ((bytes: Int, packets: Int) -> Unit)? = null,
    /** Told just before a keyframe's packets go out (the dash session keeps its routine sends away from the burst). */
    private val onKeyframeStart: (() -> Unit)? = null,
    /** Told after each frame (not parameter sets) went out: its bytes, RTP packets, whether it is a keyframe and the longest gap between two of its packets, in ns (the fine tail of the ride log). */
    private val onFrame: ((bytes: Int, packets: Int, key: Boolean, maxGapNs: Long) -> Unit)? = null,
    /** The clock of the gaps between packets, in ns; the tests give theirs. */
    private val nanoTime: () -> Long = System::nanoTime,
    /** The clock of the shape of the stream ([StreamShape]), in ms (a separate clock: the one above is read once per packet and the tests count its reads); the tests give theirs. */
    private val clockMs: () -> Long = { System.nanoTime() / NS_PER_MS },
    /** The ride log, for the line about the stream's SPS and the line about its shape (26/11/2026); none, nothing is written. */
    private val log: ((String) -> Unit)? = null,
    /** Whether the frame numbering is watched ([FrameNumWatch]): the debug build's diagnosis, none in a release. */
    watchFrameNums: Boolean = FrameNumWatch.IN_THIS_BUILD,
    /**
     * Big frames ([BigFrames]): a frame over the ceiling (a P frame as much as a keyframe) is sent with its packets further apart than the pacer's 2 ms, the same bytes in the same order a little
     * later. This is how a packet of such a frame, from its second on, is sent with the extra gap [BigFrames.extraGapNs] asked of the pacer, which puts it into its slot (so the gap between the two packets really is
     * the sum, with the network and the video suppression of the socket deciding whether any extra applies). None (the default): nothing waits more than before and nothing is said.
     */
    private val sendSpaced: ((ByteArray, Long) -> Unit)? = null,
    /** What the stream's packets are numbered from. */
    private val rtp: RtpContinuity.Start = RtpContinuity.Start(RtpNumbers(), continued = false),
    /** Asked for each picture that went out whether a small packet of its own follows it ([RtpPacketizer.closePicture]); not counted among the picture's packets, nor spaced. */
    private val closePictures: () -> Boolean = { false },
    /** The ceiling on the biggest frame sent ([FrameCeiling]); none (the default), every frame goes. */
    private val ceiling: FrameCeiling? = null,
    /** Told that a frame of that encoder was held back by [ceiling], with its bytes, before the new keyframe is asked for: the bitrate goes down first. */
    private val onHeld: ((from: Any, bytes: Int) -> Unit)? = null,
    // Told the time of each picture once its last packet was handed on (the debug build's test card times them).
    private val onPictureSent: ((ptsMs: Long) -> Unit)? = null,
    private val sendRtp: (ByteArray) -> Unit,
) {

    /**
     * Frames (not parameter sets) and their bytes that went on to the dash, and the keyframes among them (to
     * measure the burst a keyframe is): how many, and the biggest one's bytes and RTP packets.
     */
    data class Counts(val frames: Int, val bytes: Long, val keyframes: Int = 0, val keyBytesMax: Int = 0, val keyPacketsMax: Int = 0)

    private val gate = KeyframeGate()

    // RTP packets made: a keyframe's own count is the difference across its NALs.
    private var packetsMade = 0

    // The longest gap between two packets of the buffer being sent (observed only; nothing is paced here).
    private var lastPacketNs = NO_PACKET
    private var frameGapNs = 0L

    // The extra gap of the frame being sent, when it is a big one ([sendSpaced]): 0 for every other frame. Read by the packetizer's callback, which runs inside [send].
    private var frameExtraGapNs = 0L
    private var frameFirstPacket = 0
    private var frameFirstNs = NO_PACKET

    // The packet going out is the one after a picture: it goes as it is, outside the picture's counts and gaps.
    private var closing = false

    /** Packets sent after pictures so far ([closePictures]); read without the monitor. */
    @Volatile var picturesClosed = 0
        private set

    private val packetizer = RtpPacketizer(rtp.numbers, rtp.continued) { packet ->
        if (closing) {
            sendRtp(packet)
            return@RtpPacketizer
        }
        watchGap()
        val spaced = sendSpaced
        // Before the first packet of the frame there is nothing to be further apart from.
        val further = spaced != null && frameExtraGapNs > 0L && packetsMade > frameFirstPacket
        packetsMade++
        if (further) checkNotNull(spaced)(packet, frameExtraGapNs) else sendRtp(packet)
    }

    private fun watchGap() {
        val now = nanoTime()
        if (lastPacketNs != NO_PACKET && now - lastPacketNs > frameGapNs) frameGapNs = now - lastPacketNs
        if (lastPacketNs == NO_PACKET) frameFirstNs = now
        lastPacketNs = now
    }

    // All NALs of one frame share the time that frame was stamped with, however late the encoder hands it back.
    private var framePtsMs = 0L
    private val frameNums = if (watchFrameNums) FrameNumWatch(clockMs) { log?.invoke(it) } else null
    private val nalProcessor = NalProcessor(frameNums) { nal, isKey ->
        packetizer.packetize(nal, endOfAU = true, wallClockMs = framePtsMs)
        // Only what really went out: a send that throws never gets here.
        tap?.invoke(nal, isKey, framePtsMs)
    }

    // What the frames looked like (the keyframes, the slices, the worst second) and the SPS last written to the log, both for the lines of 26/11/2026.
    private val shape = StreamShape()
    private var loggedSps: ByteArray? = null

    // What the big frames made of the stream so far ([sendSpaced]), for the line that closes it; the limiter keeps their lines of the ride log to one a second.
    private val bigLines = BigFrames.LineLimiter()
    private var bigFrames = 0
    private var bigFrameMax = 0

    // What the stop reads at the end of the stream (the shape line, the big frames' line and the frame_num gaps) is a text kept apart: the writers, which hold this object's monitor, replace it, and the readers
    // read it without the monitor, so the stop of the video loop never waits for a send that is stuck (the 13 s of 14/12/2026). A String is immutable: a reader sees the text of some frame that went out whole,
    // at worst the previous one (a frame stuck in its send is not in it yet). The shape's and the numbering's own state are only touched under the monitor and never read outside it.
    @Volatile private var shapeText: String? = null
    @Volatile private var bigFramesText: String? = null
    @Volatile private var gapsText: String? = frameNums?.summary()
    private var gapsPublished = NO_GAPS

    private var encoder: Any? = null

    // When [ceiling] stopped the picture, for the ride log's line of how long it stood; [NOT_STOPPED] while it goes on.
    private var stoppedSinceMs = NOT_STOPPED

    // What the poll reads ([takeCounts]) lives under a lock of its own, held for a few additions and never across a send: the poll of the video loop must never wait for a frame that is
    // being sent (a send stuck for 13 s took the poll with it on 14/12/2026). The monitor of this object is the sender's.
    private val countsLock = Any()
    private var frames = 0
    private var bytes = 0L
    private var keyframes = 0
    private var keyBytesMax = 0
    private var keyPacketsMax = 0

    /** Frames held back before a keyframe, so far. */
    val heldBack: Int get() = gate.dropped

    /** Keyframes not sent because no SPS/PPS had come before them. */
    val idrWithheld: Int get() = nalProcessor.withheldIdr

    // Set when a keyframe was withheld: what follows it has nothing to refer to, and waiting for the encoder's next keyframe
    // would leave the dash without a picture for its whole interval. It is a flag read by the video loop's poll, not a callback,
    // so the encoder's output thread never takes the loop's lock while it holds this one.
    private val keyframeWanted = java.util.concurrent.atomic.AtomicBoolean(false)

    /** From now on only [encoder]'s buffers are heard, starting at its next keyframe. */
    @Synchronized
    fun switchTo(encoder: Any) {
        this.encoder = encoder
        ceiling?.reset()
        keyframeWanted.set(false)
        gate.close()
    }

    /** Whether a keyframe was withheld since the previous call, which asks for a new one; the answer starts again. An atomic: the poll never waits for the sender's monitor. */
    fun takeKeyframeWanted(): Boolean = keyframeWanted.getAndSet(false)

    /** Frames far over the ceiling held in a row ([FrameCeiling.hardHeld]), 0 with none or with no ceiling: no monitor. */
    val hardHeld: Int get() = ceiling?.hardHeld ?: 0

    /** The same for a keyframe wanted because a frame over the ceiling was dropped ([FrameCeiling.takeAsk], which also says when to ask again): no monitor either. */
    fun takeSmallerKeyframeWanted(): Boolean = ceiling?.takeAsk(clockMs) == true

    /** The dash is at the start of a stream again: nothing more goes out until a keyframe. */
    @Synchronized
    fun holdUntilKeyframe() {
        gate.close()
        ceiling?.reset()
    }

    // Set while the dash is quiet ([suspend]): not even a keyframe the encoder makes by itself opens the gate. Whole buffers are dropped, never a part of one.
    private var suspended = false

    /** Frames dropped while [suspended], since it began; told by [resume]. */
    private var droppedWhileSuspended = 0

    /**
     * The dash is quiet (measured in the dash's behaviour it takes badly the traffic it cannot answer): from the next buffer of the encoder nothing but parameter sets is heard,
     * no frame passes whatever keyframe comes by itself, and the gate is closed again by [resume]. Taken under this object's lock, so the buffer being sent when it is called goes out whole and the next one is the first
     * dropped: no part of a frame is ever left out, and no frame that refers to one the dash did not get goes out after it. [resume] ends it.
     */
    @Synchronized
    fun suspend() {
        suspended = true
        droppedWhileSuspended = 0
        ceiling?.reset()
        // The video is held for the dash from here on: that is not time the ceiling stopped the picture.
        stoppedSinceMs = NOT_STOPPED
    }

    /**
     * The dash spoke again: the output is heard again but the gate stays closed until a keyframe comes (the caller asks for one, small: [com.reau.app.dash.video.KeyframeCap.startRamp]).
     * Returns how many frames were dropped while suspended, for the ride log.
     */
    @Synchronized
    fun resume(): Int {
        suspended = false
        gate.close()
        ceiling?.reset()
        return droppedWhileSuspended
    }

    /**
     * One buffer of [from]'s output (Annex-B), with the time its frame was stamped with. [isKey] is the encoder's keyframe flag: it counts only for a buffer that holds an IDR
     * picture ([KeyframeGate.carriesIdr]), so a flagged parameter-sets buffer or a flagged slice is no keyframe here (it does not open the gate and is not counted as one).
     */
    @Synchronized
    fun onEncoded(from: Any, annexB: ByteArray, isKey: Boolean, ptsMs: Long) {
        if (from !== encoder) return
        send(annexB, key = isKey && KeyframeGate.carriesIdr(annexB), ptsMs)
    }

    /** The buffer of the encoder in use goes through the hold, the gate and the processor; [key] is a keyframe that holds an IDR picture, which is what the flag is worth here. */
    private fun send(annexB: ByteArray, key: Boolean, ptsMs: Long) {
        if (suspended && !KeyframeGate.isParameterSetsOnly(annexB, key)) {
            droppedWhileSuspended++
            return
        }
        if (!passes(annexB, key)) return
        framePtsMs = ptsMs
        val withheldBefore = nalProcessor.withheldIdr
        val packetsBefore = packetsMade
        lastPacketNs = NO_PACKET
        frameFirstNs = NO_PACKET
        frameGapNs = 0L
        if (key && !KeyframeGate.isParameterSetsOnly(annexB, key)) onKeyframeStart?.invoke()
        frameFirstPacket = packetsMade
        val spaced = sendSpaced != null && !KeyframeGate.isParameterSetsOnly(annexB, key)
        frameExtraGapNs = if (spaced) BigFrames.extraGapNs(annexB.size) else 0L
        val extraGapNs = frameExtraGapNs
        nalProcessor.process(annexB)
        frameExtraGapNs = 0L
        // After the whole picture, all its slices: only when something of it went out.
        closePicture(packetsBefore)
        publishGaps()
        logSps()
        if (nalProcessor.withheldIdr != withheldBefore) {
            // The keyframe stayed back, so what follows it has nothing to refer to: wait for the next one.
            gate.close()
            keyframeWanted.set(true)
            return
        }
        if (!KeyframeGate.isParameterSetsOnly(annexB, key)) {
            noteStopEnded()
            synchronized(countsLock) {
                frames++
                bytes += annexB.size
                if (key) {
                    keyframes++
                    keyBytesMax = maxOf(keyBytesMax, annexB.size)
                    keyPacketsMax = maxOf(keyPacketsMax, packetsMade - packetsBefore)
                }
            }
            if (key) {
                onKeyframe?.invoke(annexB.size, packetsMade - packetsBefore)
            }
            if (extraGapNs > 0L) noteBigFrame(annexB.size, key, packetsMade - packetsBefore, extraGapNs)
            onFrame?.invoke(annexB.size, packetsMade - packetsBefore, key, frameGapNs)
            onPictureSent?.invoke(ptsMs)
            val now = clockMs()
            shape.add(now, annexB.size, packetsMade - packetsBefore, key, nalProcessor.lastSlices)
            shapeText = shape.line()
            shape.periodicLine(now)?.let { log?.invoke(withGaps(it)) }
        }
    }

    /** Whether this buffer goes on: the gate first, then the ceiling on the biggest frame. */
    private fun passes(annexB: ByteArray, key: Boolean): Boolean =
        gate.admit(annexB, key) && (KeyframeGate.isParameterSetsOnly(annexB, key) || !heldByCeiling(annexB, key))

    /**
     * Whether [ceiling] drops this frame: then nothing of it reaches the processor, the gate closes until the next keyframe and the bitrate is lowered ([onHeld]) before the keyframe is
     * wanted.
     */
    private fun heldByCeiling(annexB: ByteArray, key: Boolean): Boolean {
        val guard = ceiling ?: return false
        val bytes = if (key) KeyframeCap.sentBytes(annexB, nalProcessor.parameterSetBytes) else annexB.size
        val now = clockMs()
        val verdict = guard.frame(bytes, now)
        guard.line(verdict, bytes, key, now)?.let { log?.invoke(it) }
        if (verdict != FrameCeiling.Verdict.HOLD) return false
        if (stoppedSinceMs == NOT_STOPPED) stoppedSinceMs = now
        gate.close()
        encoder?.let { onHeld?.invoke(it, bytes) }
        guard.wantKeyframe()
        return true
    }

    /** A picture went out: when [ceiling] had stopped it, the ride log says for how long. */
    private fun noteStopEnded() {
        if (stoppedSinceMs == NOT_STOPPED) return
        log?.invoke("frame ceiling: the picture was stopped for ${clockMs() - stoppedSinceMs} ms")
        stoppedSinceMs = NOT_STOPPED
    }

    /** The packet after a picture ([closePictures]), when something of it went out since there were [packetsBefore] packets. */
    private fun closePicture(packetsBefore: Int) {
        if (packetsMade <= packetsBefore || !closePictures()) return
        closing = true
        try {
            packetizer.closePicture()
            picturesClosed++
        } finally {
            closing = false
        }
    }

    /** A big frame went out with its packets spaced ([sendSpaced]): counted, and told to the ride log (at most one line a second, the others counted in the next). */
    private fun noteBigFrame(size: Int, key: Boolean, packets: Int, extraNs: Long) {
        bigFrames++
        bigFrameMax = maxOf(bigFrameMax, size)
        bigFramesText = "big frames contained: $bigFrames frames over the ${BigFrames.CEILING_BYTES} B ceiling " +
            "went with their packets spaced, the largest $bigFrameMax B"
        // What really happened, as the frame's own clock saw it: from its first packet to the moment its last one was sent, and the longest gap between two of its packets.
        val tookNs = if (frameFirstNs == NO_PACKET) 0L else nanoTime() - frameFirstNs
        bigLines.say(clockMs(), BigFrames.spacedLine(size, key, packets, extraNs, tookNs, frameGapNs))?.let { log?.invoke(it) }
    }

    /** What the big frames of the stream made of it so far, for the line that closes it; null when none was sent with spaced packets (or the spacing is off). */
    fun bigFramesLine(): String? = bigFramesText

    // The SPS the encoder made, written once for each encoder of the stream (a rebuilt one with the same SPS says nothing new).
    private fun logSps() {
        val original = nalProcessor.originalSps ?: return
        if (loggedSps?.contentEquals(original) == true) return
        loggedSps = original
        log?.invoke(SpsReport.line(original, nalProcessor.sentSps ?: original))
    }

    /** The line about the shape of the stream so far (keyframes, slices, the worst second), for the end of the stream; null before the first frame. */
    fun shapeLine(): String? = shapeText?.let { shape -> gapsText?.let { "$shape $it" } ?: shape }

    /** The gaps in the frame numbering so far, `frame_num gaps=K`, for the line that closes the stream; null in a release. */
    fun frameNumGaps(): String? = gapsText

    // The numbering's text is made again only when its counts changed.
    private fun publishGaps() {
        val watch = frameNums ?: return
        val now = watch.gaps.toLong() shl GAPS_SHIFT or watch.backwards.toLong()
        if (now == gapsPublished) return
        gapsPublished = now
        gapsText = watch.summary()
    }

    private fun withGaps(line: String) = frameNums?.let { "$line ${it.summary()}" } ?: line

    /** Totals since the previous call, then starts counting again. Never waits for a send: it takes only the counts' own lock ([countsLock]), so the poll of the video loop goes on while a frame is stuck in [onEncoded]. */
    fun takeCounts(): Counts = synchronized(countsLock) {
        Counts(frames, bytes, keyframes, keyBytesMax, keyPacketsMax).also {
            frames = 0
            bytes = 0L
            keyframes = 0
            keyBytesMax = 0
            keyPacketsMax = 0
        }
    }

    private companion object {
        const val NOT_STOPPED = Long.MIN_VALUE
        const val NO_PACKET = Long.MIN_VALUE
        const val NS_PER_MS = 1_000_000L
        const val NO_GAPS = -1L
        const val GAPS_SHIFT = 32
    }
}
