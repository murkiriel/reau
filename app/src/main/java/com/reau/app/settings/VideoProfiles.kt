package com.reau.app.settings

import com.reau.app.dash.DashConfig

/**
 * The numbers of the video's two profiles in force (R86): A's pace and bitrate and B's. Always the ones of the rider's [VideoPace] and of [DashConfig] (400 and 200 kbps), except with the debug build's
 * "Vídeo mais forte" on ([stronger]): A at [DashConfig.STRONG_FULL_FPS] fps / [DashConfig.STRONG_FULL_BPS] bps and B at [DashConfig.STRONG_REDUCED_FPS] fps / [DashConfig.STRONG_REDUCED_BPS] bps, whatever
 * the pace the rider picked (the owner's request of 06/12/2026, to compare the drops of the two configurations on the rides: the key says its own numbers, so a log of a ride with it on and a log
 * with it off differ in one thing only). The 528x304 picture, the 1 s keyframe and the cap of 50 kB of a keyframe are the same in both.
 */
data class VideoProfiles(val fullFps: Int, val fullBps: Int, val reducedFps: Int, val reducedBps: Int, val stronger: Boolean) {
    /** The ride log's words: `stronger video=on A 6 fps / 512 kbps, B 4 fps / 256 kbps`. */
    fun text(): String =
        "stronger video=${if (stronger) "on" else "off"} A $fullFps fps / ${fullBps / KBPS} kbps, B $reducedFps fps / ${reducedBps / KBPS} kbps"

    companion object {
        private const val KBPS = 1000

        /** The profiles for the rider's [pace] and the key ([stronger], already the build's answer: [REauSettings.strongerVideoInUse]). */
        fun of(pace: VideoPace, stronger: Boolean): VideoProfiles =
            if (stronger) {
                VideoProfiles(
                    DashConfig.STRONG_FULL_FPS, DashConfig.STRONG_FULL_BPS, DashConfig.STRONG_REDUCED_FPS, DashConfig.STRONG_REDUCED_BPS, stronger = true,
                )
            } else {
                VideoProfiles(pace.fullFps, DashConfig.PROFILE_FULL_BPS, pace.reducedFps, DashConfig.PROFILE_REDUCED_LIGHT_BPS, stronger = false)
            }
    }
}
