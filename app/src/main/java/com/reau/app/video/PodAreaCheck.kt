package com.reau.app.video

import kotlin.math.abs

/**
 * Whether the surface the Tripper Pod's full screen really got is the area the margin was made for ([PodVideo.areaW]×[PodVideo.areaH]). A few pixels of difference (up to 4) are rounding; a surface of the other way round (the phone not yet turned to the chosen position, or turning) says nothing and is not kept.
 */
object PodAreaCheck {
    const val TOLERANCE_PX = 4

    sealed interface Verdict {
        /** The surface is the area asked for (or not yet in the position of the plan): nothing to keep. */
        data object Same : Verdict

        /** The surface is [width]×[height], not the area asked for: the next Ligar's margin is for it. */
        data class Different(val width: Int, val height: Int) : Verdict
    }

    fun check(plan: PodVideo, surfaceW: Int, surfaceH: Int): Verdict {
        if (minOf(surfaceW, surfaceH) <= 0) return Verdict.Same
        // The turn of the phone to the chosen position is not done yet: the surface is still the other way round.
        if ((surfaceW > surfaceH) != plan.orientation.landscape) return Verdict.Same
        val near = abs(surfaceW - plan.areaW) <= TOLERANCE_PX && abs(surfaceH - plan.areaH) <= TOLERANCE_PX
        return if (near) Verdict.Same else Verdict.Different(surfaceW, surfaceH)
    }
}
