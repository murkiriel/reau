package com.reau.app.video

import com.reau.app.aa.AaVideoSize
import kotlin.math.roundToInt

/**
 * How large Android Auto's own controls are in the Tripper Pod's full screen (the owner's decision of 14/12/2026): the density announced to Android Auto. The [density] below is the one of a landscape frame
 * ([PodOrientation.landscape]). Upright (the owner's decision of 18/12/2026, measured on his phone) only [LARGE] (16 % over, the app bar whole with its 4 apps) and [LARGER] (20 % over, fewer apps in the bar) count, and only with
 * the 1080 frame: [uprightLarge]; [NORMAL] and every other case keep the worked out density. A larger size means larger keys and buttons, and Android Auto's side bar shows fewer apps (measured on a 1080x2400 phone:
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

        /** Large upright asks for 16 % over the worked out density (220 for the 190 of a 1080 frame) and keeps the usable width at 655 dp, where the app bar still shows its 4 apps (measured: 4 apps at 657 dp, 3 at 634). */
        private const val UPRIGHT_LARGE_FACTOR = 1.16
        private const val UPRIGHT_LARGE_MIN_DP = 655

        /** Larger upright asks for 20 % over (228 for 190), with the app bar's 3 apps (the others in the grid) and a floor of 600 dp of usable width (the bar was cut at 502 dp, whole at 634). */
        private const val UPRIGHT_LARGER_FACTOR = 1.2
        private const val UPRIGHT_LARGER_MIN_DP = 600

        /** What the size option does for an upright frame: the [density] (null: none, the worked out one stays) and the words for the log. */
        data class UprightLarge(val density: Int?, val reason: String)

        /**
         * The size [option] ([LARGE] or [LARGER]) of the rider with the phone upright, only for the 1080 frame: the worked out density ([worked]) raised by 16 % (Large) or 20 % (Larger), but never so high that
         * Android Auto's usable width ([usableWidthPx]) is less than 655 dp (Large: the app bar keeps its 4 apps) or 600 dp (Larger: the bar is not cut, with fewer apps): `usableWidthPx * 160 / dp`.
         * With the 720 frame (a smaller picture, [usableWidthPx] of about 576) the room is already used up by the worked out density and the size does nothing. Never lower than [worked]. The words say what decided,
         * with the numbers, or why there is no change.
         */
        fun uprightLarge(size: AaVideoSize, worked: Int, usableWidthPx: Int, option: PodLandscapeSize): UprightLarge {
            val name = option.name.lowercase()
            if (size != AaVideoSize.PORTRAIT_1080X1920) {
                return UprightLarge(null, "size $name not applied upright: the picture is ${size.label}, only the 1080 frame has room for it")
            }
            val larger = option == LARGER
            val factor = if (larger) UPRIGHT_LARGER_FACTOR else UPRIGHT_LARGE_FACTOR
            val minDp = if (larger) UPRIGHT_LARGER_MIN_DP else UPRIGHT_LARGE_MIN_DP
            val wanted = (worked * factor).roundToInt()
            val most = usableWidthPx * PodVideoPlan.DP_BASE / minDp
            val density = minOf(wanted, most)
            return if (density <= worked) {
                UprightLarge(null, "size $name not applied upright: the usable $usableWidthPx px keep $minDp dp only up to $most, no room above $worked")
            } else {
                val wide = usableWidthPx * PodVideoPlan.DP_BASE / density
                val keep = "the usable $usableWidthPx px keep $minDp dp up to $most"
                UprightLarge(density, "chosen: size $name upright ($density, from $worked: wanted $wanted, $keep; $wide dp wide)")
            }
        }
    }
}
