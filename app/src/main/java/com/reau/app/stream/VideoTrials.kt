package com.reau.app.stream

import com.reau.app.dash.DashTrial
import com.reau.app.dash.DashTrials
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.dash.video.RtpContinuity
import java.util.concurrent.atomic.AtomicBoolean

/**
 * What of [DashTrials] a video stream does: read once when the stream starts, so a switch moved while it runs counts from the next stream (a reconnection, the dash back from its analog screen,
 * another pace, the navigation opened again) and no stream is left half one way. All off is the stream of always.
 */
internal data class VideoTrials(
    /** [DashTrial.VIDEO_NUMBERS]: the numbers go on from the stream before on the same link. */
    val videoNumbers: Boolean = false,
    /** [DashTrial.PICTURE_SOONER]: a small packet after each picture. */
    val pictureSooner: Boolean = false,
    /** [DashTrial.SECOND_KEYFRAME]: a second keyframe soon after a stream's first one. */
    val secondKeyframe: Boolean = false,
    /** [DashTrial.CLOSING_PICTURE]: the first repeat of a still screen at the next tick. */
    val closingPicture: Boolean = false,
) {
    /** The ride log's line at the start of each video: what is being tried in it and the numbers it starts from. */
    fun startLine(rtp: RtpContinuity.Start): String =
        "video trials: video_numbers=${onOff(videoNumbers)} " +
            "picture_sooner=${onOff(pictureSooner)} second_keyframe=${onOff(secondKeyframe)} closing_picture=${onOff(closingPicture)}; " +
            "rtp numbers ${if (rtp.continued) "continued" else "new"}, first sequence ${rtp.numbers.nextSeq}"

    private fun onOff(on: Boolean) = if (on) "on" else "off"

    companion object {
        fun now() = VideoTrials(
            videoNumbers = DashTrials.on(DashTrial.VIDEO_NUMBERS),
            pictureSooner = DashTrials.on(DashTrial.PICTURE_SOONER),
            secondKeyframe = DashTrials.on(DashTrial.SECOND_KEYFRAME),
            closingPicture = DashTrials.on(DashTrial.CLOSING_PICTURE),
        )
    }
}

/**
 * The full pictures that went to the dash, counted for the ride log to judge a try by, with the switch on or off: a line a minute while they come and one for the whole video. The sizes are
 * the encoder's, without the parameter sets that go with each (a few tens of bytes). Every method may be called from any thread.
 * It counts the pictures over the cap in use (16 kB, the big frames' ceiling too) and, as a second number, those over the 30 kB that was that ceiling until 26/12/2026, so a new log
 * is read beside the older ones.
 */
internal class FullPictureTally(private val capBytes: Int = KeyframeCap.CAP_BYTES, private val everyMs: Long = EVERY_MS) {
    private class Sizes(private val capBytes: Int) {
        var n = 0
        var sum = 0L
        var min = Int.MAX_VALUE
        var max = 0
        var overCap = 0
        var overOld = 0

        fun add(bytes: Int) {
            n++
            sum += bytes
            min = minOf(min, bytes)
            max = maxOf(max, bytes)
            if (bytes > capBytes) overCap++
            if (bytes > OLD_CEILING_BYTES) overOld++
        }

        fun text() = "n=$n bytes min=$min avg=${sum / n} max=$max" +
            ", over $capBytes B: $overCap, over $OLD_CEILING_BYTES B: $overOld"
    }

    private val whole = Sizes(capBytes)
    private var window = Sizes(capBytes)
    private var windowStartMs: Long? = null

    /** One full picture of [bytes]; the line of the minute that ends with it, else null. */
    @Synchronized
    fun add(bytes: Int, nowMs: Long): String? {
        val start = windowStartMs ?: nowMs.also { windowStartMs = it }
        whole.add(bytes)
        window.add(bytes)
        if (nowMs - start < everyMs) return null
        return "full pictures of the last ${(nowMs - start) / MS_PER_S} s: ${window.text()}".also {
            window = Sizes(capBytes)
            windowStartMs = nowMs
        }
    }

    /** The line of the whole video, or null when none went out. */
    @Synchronized
    fun total(): String? = if (whole.n == 0) null else "full pictures of the whole video: ${whole.text()}"

    private companion object {
        /** The big frames' ceiling until 26/12/2026, counted still for the comparison with the older logs. */
        const val OLD_CEILING_BYTES = 30_000
        const val EVERY_MS = 60_000L
        const val MS_PER_S = 1_000L
    }
}

/**
 * The second keyframe of a stream ([DashTrial.SECOND_KEYFRAME]): wanted once, when the first one has gone out; a packet lost from that first one then does not leave the dash waiting for
 * the next second's. [wanted] is false for good with the switch off. Told on the encoder's output thread and read by the loop's poll, so neither waits for the other.
 */
internal class SecondKeyframe(private val on: Boolean) {
    private val told = AtomicBoolean(false)
    private val wanted = AtomicBoolean(false)

    fun keyframeOut() {
        if (on && !told.getAndSet(true)) wanted.set(true)
    }

    /** True once, after the first keyframe went out: the caller asks the codec for one now. */
    fun take(): Boolean = wanted.getAndSet(false)
}
