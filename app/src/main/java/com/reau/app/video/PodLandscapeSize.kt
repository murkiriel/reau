package com.reau.app.video

/**
 * How large Android Auto's own controls are with the phone on its side in the Tripper Pod's full screen (the owner's decision of 14/12/2026): the density announced to Android Auto, which only counts for a
 * landscape frame ([PodOrientation.landscape]); upright the density stays the worked out one. A larger size means larger keys and buttons, and Android Auto's side bar shows fewer apps (measured on a 1080x2400 phone:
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
    }
}
