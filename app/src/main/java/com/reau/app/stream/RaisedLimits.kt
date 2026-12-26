package com.reau.app.stream

/**
 * The raised limits of the video to the dash, for a wallpaper with a moving picture marked and for nothing else; its pace comes from the movement ([com.reau.app.card.MotionStreamPace], at most
 * [com.reau.app.card.motion.MotionLimits.FPS]). Test values (25/12/2026): they are being tried on the dash and may come down together.
 */
object RaisedLimits {
    /** The bitrate, in bits a second: the most the app ever asks ([com.reau.app.dash.DashConfig.MAX_STREAM_BITRATE_BPS]). */
    const val STREAM_BPS = 1_024_000

    /** The keyframe's cap, in bytes ([com.reau.app.dash.video.KeyframeCap]). */
    const val KEYFRAME_CAP_BYTES = 32_000
}
