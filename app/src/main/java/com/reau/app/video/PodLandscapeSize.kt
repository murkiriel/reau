package com.reau.app.video

import com.reau.app.aa.AaVideoSize
import kotlin.math.roundToInt

/**
 * How large Android Auto's own controls are in the Tripper Pod's full screen (the owner's decision of 14/12/2026): the density announced to Android Auto. The [density] below is the one of a landscape frame
 * ([PodOrientation.landscape]). Upright (the owner's decision of 18/12/2026) only [LARGE] and [LARGER] count, both as the same "large", and only with the 1080 frame, a little (about 20 %, as far as the app bar stays whole):
 * [PodVideoPlan.uprightLarge]; [NORMAL] and every other case keep the worked out density. A larger size means larger keys and buttons, and Android Auto's side bar shows fewer apps (measured on a 1080x2400 phone:
 * the distance between the keys of the keyboard was 123 px at 240, 144 px at 280, 166 px at 320; the side bar showed 4 apps at 240 and 3 from 280). It counts from the next Ligar, when Android Auto is told the density.
 */
enum class PodLandscapeSize(
    /** The density announced when the frame is landscape and the rider's own density ([com.reau.app.settings.REauSettings.podDensity]) is automatic; [NORMAL] is the worked out one (its ceiling). */
    val density: Int,
) {
    /** The automatic size of today: the worked out density, held to [PodVideoPlan.MAX_DENSITY_LANDSCAPE]. The default. */
    NORMAL(PodVideoPlan.MAX_DENSITY_LANDSCAPE),

    /** Keys 17 % larger. */
    LARGE(280),

    /** Keys 35 % larger, the whole keyboard still in view. */
    LARGER(320),
    ;

    /** Whether this is the worked out size (not an override of the density). */
    val automatic: Boolean get() = this == NORMAL

    companion object {
        val DEFAULT = NORMAL

        /**
         * Large (and Larger, which counts as Large upright) asks for this many times the worked out density: about 20 % larger keys (228 for the 190 of a 1080 frame), as far as [PodVideoPlan.MIN_USABLE_DP] allows
         * ([uprightLarge]), which on a 1080x2400 phone lets it go no higher than 195.
         */
        private const val UPRIGHT_LARGE_FACTOR = 1.2

        /** What the size option does for an upright frame: the [density] (null: none, the worked out one stays) and the words for the log. */
        data class UprightLarge(val density: Int?, val reason: String)

        /**
         * The size Large (or Larger) of the rider with the phone upright, only for the 1080 frame: the worked out density ([worked]) raised by [UPRIGHT_LARGE_FACTOR], but never so high
         * that Android Auto's usable width ([usableWidthPx]) is less than [PodVideoPlan.MIN_USABLE_DP] dp (the app bar's icons would be cut): `usableWidthPx * 160 / 730`. With the 720 frame (a smaller picture, [usableWidthPx] of
         * about 576) the room is already used up by the worked out density and the size does nothing. Never lower than [worked]. The words say what decided, or why there is no change.
         */
        fun uprightLarge(size: AaVideoSize, worked: Int, usableWidthPx: Int, name: String): UprightLarge {
            if (size != AaVideoSize.PORTRAIT_1080X1920) {
                return UprightLarge(null, "size $name not applied upright: the picture is ${size.label}, only the 1080 frame has room for it")
            }
            val wanted = (worked * UPRIGHT_LARGE_FACTOR).roundToInt()
            val most = usableWidthPx * PodVideoPlan.DP_BASE / PodVideoPlan.MIN_USABLE_DP
            val density = minOf(wanted, most)
            val minDp = PodVideoPlan.MIN_USABLE_DP
            return if (density <= worked) {
                UprightLarge(null, "size $name not applied upright: the usable $usableWidthPx px keep $minDp dp only up to $most, no room above $worked")
            } else {
                val limit = if (most < wanted) "the usable $usableWidthPx px keep $minDp dp only up to $most" else "room enough"
                val wide = usableWidthPx * PodVideoPlan.DP_BASE / density
                UprightLarge(density, "chosen: size $name upright ($density, from $worked: wanted $wanted, $limit; $wide dp wide)")
            }
        }
    }
}
