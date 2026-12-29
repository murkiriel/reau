package com.reau.app.settings

import com.reau.app.dash.DashConfig

/**
 * The numbers of the video's two profiles in force (R86): A's pace and bitrate and B's. The pace (the frames a second of each) is always the one of the rider's [VideoPace] (REau's 6 and 4, the Original's 4 and 2), and the
 * bitrates are fixed, in every build and in either pace: A at [DashConfig.STRONG_FULL_BPS] bps and B at [DashConfig.STRONG_REDUCED_BPS] bps (512 and 256 kbps; they were a switch, "Vídeo mais forte", until 26/12/2026).
 * The 528x304 picture, the 1 s keyframe and the cap of a keyframe ([com.reau.app.dash.video.KeyframeCap.CAP_BYTES]) are the same in both.
 */
data class VideoProfiles(val fullFps: Int, val fullBps: Int, val reducedFps: Int, val reducedBps: Int) {
    companion object {
        /** The profiles for the rider's [pace]; [top] is what A runs at in REau's ([REauSettings.topFps]). */
        fun of(pace: VideoPace, top: Int = DashConfig.PROFILE_FULL_FPS): VideoProfiles = VideoProfiles(
            if (pace == VideoPace.REAU) top else pace.fullFps, DashConfig.STRONG_FULL_BPS,
            pace.reducedFps, DashConfig.STRONG_REDUCED_BPS,
        )
    }
}
