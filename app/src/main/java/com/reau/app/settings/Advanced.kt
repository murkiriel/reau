package com.reau.app.settings

/**
 * The group "Avançado" of the settings (the owner's decision of 18/12/2026; it replaces the debug build's section "Experimental"): which of its keys a build shows and how they start.
 *
 * The Dev build (`debugBuild`) shows all six and starts all six ON: the Google head unit identity, "Vídeo mais forte", "Conter quadros grandes", "Retomar sozinho", "Reação ao painel mudo" and "Reagir à saída de
 * vídeo parada". A release shows only three, [RELEASE_SHOWN], and starts all three OFF, so a release that nobody touches is exactly what it was before the group; the other three are hidden there and
 * always off ([REauSettings.resumeAfterKillInUse], [REauSettings.quietReactionInUse], [REauSettings.stalledOutputReactionInUse]), whatever a file stored. Someone who already has a key stored keeps his choice:
 * the default is only what a missing key reads.
 */
object Advanced {
    /** The tag (and the name) of each key's row, in the order the group draws them. */
    const val GOOGLE_HEAD_UNIT = "present_as_google_head_unit"
    const val STRONGER_VIDEO = "stronger_video"
    const val CONTAIN_BIG_FRAMES = "contain_big_frames"
    const val RESUME_AFTER_KILL = "resume_after_kill"
    const val QUIET_REACTION = "quiet_reaction"
    const val REACT_STALLED_OUTPUT = "react_stalled_output"

    /** Every key of the group, as the Dev build shows them. */
    val ALL = listOf(GOOGLE_HEAD_UNIT, STRONGER_VIDEO, CONTAIN_BIG_FRAMES, RESUME_AFTER_KILL, QUIET_REACTION, REACT_STALLED_OUTPUT)

    /** The three keys a release shows; the other three are the Dev build's. */
    val RELEASE_SHOWN = listOf(GOOGLE_HEAD_UNIT, STRONGER_VIDEO, CONTAIN_BIG_FRAMES)

    /** The keys the group shows in a build. */
    fun shown(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): List<String> = if (debugBuild) ALL else RELEASE_SHOWN

    /** Whether every key of the group starts on: in the Dev build; never in a release. */
    fun onByDefault(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild
}
