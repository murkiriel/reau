package com.reau.app.settings

import com.reau.app.dash.DashConfig
import com.reau.app.stream.RaisedLimits

/**
 * The numbers of the video's two profiles in force (R86): A's pace and bitrate and B's. The pace (the frames a second of each) is always the one of the rider's [VideoPace] (REau's 6 and 4, the Original's 4 and 2), and the
 * bitrates are [DashConfig.PROFILE_FULL_BPS] and [DashConfig.PROFILE_REDUCED_LIGHT_BPS] (400 and 200 kbps), except with "Vídeo mais forte" on ([stronger], the default of every build): A at [DashConfig.STRONG_FULL_BPS] bps and B at
 * [DashConfig.STRONG_REDUCED_BPS] bps, in either pace (the owner's decision of 16/12/2026: the key is a bitrate alone, it no longer changes the frames a second; a log of a ride with it on and a log with it off differ in
 * one thing only). The 528x304 picture, the 1 s keyframe and the cap of a keyframe ([com.reau.app.dash.video.KeyframeCap.CAP_BYTES]) are the same in both.
 */
data class VideoProfiles(val fullFps: Int, val fullBps: Int, val reducedFps: Int, val reducedBps: Int, val stronger: Boolean, val raised: Boolean = false) {
    companion object {
        /** The profiles for the rider's [pace] and the key ([stronger], already the build's answer: [REauSettings.strongerVideoInUse]). */
        fun of(pace: VideoPace, stronger: Boolean, raised: Boolean = false): VideoProfiles = if (raised) RAISED else VideoProfiles(
            pace.fullFps, if (stronger) DashConfig.STRONG_FULL_BPS else DashConfig.PROFILE_FULL_BPS,
            pace.reducedFps, if (stronger) DashConfig.STRONG_REDUCED_BPS else DashConfig.PROFILE_REDUCED_LIGHT_BPS,
            stronger,
        )

        /** The one profile with the dash's limits raised ([REauSettings.raisedLimitsInUse]): A and B are the same, whatever the pace and "Vídeo mais forte". */
        private val RAISED =
            VideoProfiles(RaisedLimits.FPS, RaisedLimits.STREAM_BPS, RaisedLimits.FPS, RaisedLimits.STREAM_BPS, stronger = false, raised = true)
    }
}
