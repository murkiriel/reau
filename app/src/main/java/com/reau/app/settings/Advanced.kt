package com.reau.app.settings

/**
 * The group "Avançado" of the settings (the owner's decision of 18/12/2026; it replaces the debug build's section "Experimental"): which of its keys a build shows and how they start.
 *
 * The Dev build (`debugBuild`) shows all eight and starts on, but "Reconhecer o mapa pela barra do Android Auto": the Google head unit identity, "Trocar o recorte automaticamente", "Reconhecer o mapa pela
 * barra do Android Auto", "Vídeo mais forte", "Conter quadros grandes", "Retomar sozinho", "Reação ao painel mudo" and "Reagir à saída de vídeo parada". A
 * release shows only four, [RELEASE_SHOWN]. Six of the eight start ON in the Dev build and OFF in a release ([onByDefault]); the bar's starts OFF in every build ([REauSettings.barMap]); "Trocar o recorte
 * automaticamente" (22/12/2026, moved here from the Android Auto screen) is no experiment and starts on in every build ([REauSettings.autoCrop]). The other
 * four are hidden in a release and always off ([REauSettings.barMapInUse], [REauSettings.resumeAfterKillInUse], [REauSettings.quietReactionInUse],
 * [REauSettings.stalledOutputReactionInUse]), whatever a file stored. Someone who
 * already has a key stored keeps his choice: the default is only what a missing key reads.
 */
object Advanced {
    /** The tag (and the name) of each key's row, in the order the group draws them. */
    const val GOOGLE_HEAD_UNIT = "present_as_google_head_unit"
    /** The row's tag; its value is stored under "autoCrop", the name it had on the Android Auto screen. */
    const val AUTO_CROP = "auto_crop"
    /** "Reconhecer o mapa pela barra do Android Auto"; its value is stored under "bar_map". */
    const val BAR_MAP = "bar_map"
    const val STRONGER_VIDEO = "stronger_video"
    const val CONTAIN_BIG_FRAMES = "contain_big_frames"
    const val RESUME_AFTER_KILL = "resume_after_kill"
    const val QUIET_REACTION = "quiet_reaction"
    const val REACT_STALLED_OUTPUT = "react_stalled_output"

    /** Every key of the group, as the Dev build shows them. */
    val ALL = listOf(
        GOOGLE_HEAD_UNIT, AUTO_CROP, BAR_MAP, STRONGER_VIDEO, CONTAIN_BIG_FRAMES, RESUME_AFTER_KILL, QUIET_REACTION, REACT_STALLED_OUTPUT,
    )

    /** The four keys a release shows; the other four are the Dev build's. */
    val RELEASE_SHOWN = listOf(GOOGLE_HEAD_UNIT, AUTO_CROP, STRONGER_VIDEO, CONTAIN_BIG_FRAMES)

    /** The keys the group shows in a build. */
    fun shown(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): List<String> = if (debugBuild) ALL else RELEASE_SHOWN

    /** Whether the six keys that depend on the build start on (all but [AUTO_CROP], on in every build, and [BAR_MAP], off in every build): in the Dev build; never in a release. */
    fun onByDefault(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild
}
