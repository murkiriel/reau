package com.reau.app.stream

import com.reau.app.dash.DashTrial
import com.reau.app.dash.DashTrials
import com.reau.app.dash.video.RtpContinuity

/**
 * What of [DashTrials] a video stream does: read once when the stream starts, so a switch moved while it runs counts from the next stream (a reconnection, the dash back from its analog screen,
 * another pace, the navigation opened again) and no stream is left half one way. All off is the stream of always.
 */
internal data class VideoTrials(
    /** [DashTrial.VIDEO_NUMBERS]: the numbers go on from the stream before on the same link. */
    val videoNumbers: Boolean = false,
) {
    /** The ride log's line at the start of each video: what is being tried in it and the numbers it starts from. */
    fun startLine(rtp: RtpContinuity.Start): String =
        "video trials: video_numbers=${onOff(videoNumbers)}; rtp numbers ${if (rtp.continued) "continued" else "new"}, first sequence ${rtp.numbers.nextSeq}"

    private fun onOff(on: Boolean) = if (on) "on" else "off"

    companion object {
        fun now() = VideoTrials(videoNumbers = DashTrials.on(DashTrial.VIDEO_NUMBERS))
    }
}
