package com.reau.app.dash.video

/**
 * The debug build's test "Lighter video: 200/100 kbps" (the owner's decision of 02/12/2026; [com.reau.app.settings.REauSettings.lightVideo], off from the factory, a release
 * never takes it): the bitrate asked of the encoder is [FULL_BPS] in profile A and [REDUCED_BPS] in profile B, in place of the 400 and 200 kbps of the app. It is a test of the
 * owner's, so it wins over the floor of bits a frame ([com.reau.app.stream.DashLogic.effectiveActiveBitrate]) and works with either encoder; the keyframe's regulator
 * ([KeyframeCap]) multiplies on top, as always. Nothing changes the video with the switch off.
 */
object LightVideo {
    /** Profile A's bitrate with the switch on. */
    const val FULL_BPS = com.reau.app.dash.DashConfig.LIGHT_TEST_FULL_BPS

    /** Profile B's bitrate with the switch on. */
    const val REDUCED_BPS = com.reau.app.dash.DashConfig.LIGHT_TEST_REDUCED_BPS

    /** What the `encoder:` line and the `video loop start` line say when it is on. */
    const val TEXT = "light video 200/100 kbps (debug switch)"

    /** The line of the rate asked again by `setParameters` right after the codec starts ([bps]: what the codec was configured with, the keyframe regulator's factor included). */
    fun reaskLine(bps: Int): String = "encoder rate asked again after start: ${bps / 1000} kbps ($TEXT)"

    /** [TEXT] with the comma and the space the lines put it behind, or nothing with the switch off. */
    fun suffix(on: Boolean): String = if (on) ", $TEXT" else ""
}
