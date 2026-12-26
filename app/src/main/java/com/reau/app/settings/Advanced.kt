package com.reau.app.settings

import com.reau.app.dash.DashTrial

/**
 * The group "Avançado" of the settings (the owner's decision of 18/12/2026; it replaces the debug build's section "Experimental"): which of its keys a build shows and how they start.
 *
 * The Dev build (`debugBuild`) shows these ten and, after them, the trials of the dash ([DashTrial] and the arrival with no time): they start OFF in every build, the Dev one
 * too, unlike the other experiments, and a release has neither their rows nor any of them on ([REauSettings.sanitized]). The ten are: the Google head unit identity, the kind of vehicle announced ("Moto" or "Carro", 25/12/2026), "Trocar o recorte automaticamente", "Reconhecer o mapa pela barra do Android Auto",
 * "Vídeo mais forte", "Conter quadros grandes", "Aumentar os limites do painel", "Retomar sozinho", "Reação ao painel mudo" and "Reagir à saída de vídeo parada". A release shows only six,
 * [RELEASE_SHOWN]. "Trocar o recorte automaticamente" (22/12/2026, moved here from the Android Auto screen) and the bar's are no experiments and start on in every
 * build ([REauSettings.autoCrop], [REauSettings.barMap]; the bar's acts only with Android Auto 18.3 or newer); the other six start ON in the Dev build and OFF in a
 * release ([onByDefault]). The last three are hidden in a release and always off ([REauSettings.resumeAfterKillInUse], [REauSettings.quietReactionInUse],
 * [REauSettings.stalledOutputReactionInUse]), whatever a file stored. Someone who already has a key stored keeps his choice: the default is only what a missing
 * key reads.
 */
object Advanced {
    /** The tag (and the name) of each key's row, in the order the group draws them. */
    const val GOOGLE_HEAD_UNIT = "present_as_google_head_unit"
    /** "Como o REau se apresenta ao Android Auto": a motorcycle or a car ([REauSettings.aaVehicle]), a motorcycle in every build. */
    const val VEHICLE = "android_auto_vehicle"
    /** The row's tag; its value is stored under "autoCrop", the name it had on the Android Auto screen. */
    const val AUTO_CROP = "auto_crop"
    /** "Reconhecer o mapa pela barra do Android Auto"; the row's tag, its value stored under "barMapOn". */
    const val BAR_MAP = "bar_map"
    const val STRONGER_VIDEO = "stronger_video"
    const val CONTAIN_BIG_FRAMES = "contain_big_frames"
    /** "Aumentar os limites do painel" ([REauSettings.raisedLimits]). */
    const val RAISED_LIMITS = "raised_dash_limits"
    const val RESUME_AFTER_KILL = "resume_after_kill"
    const val QUIET_REACTION = "quiet_reaction"
    const val REACT_STALLED_OUTPUT = "react_stalled_output"

    /** The arrival with no time ([com.reau.app.dash.NoTimeTrial]): the row's tag and the name its choice is stored under. The other trials' are their [DashTrial.key]. */
    const val NO_TIME = "trial_no_time"

    /** The rows of the dash's trials, after the others: the Dev build's alone. */
    val TRIALS = DashTrial.entries.map { it.key } + NO_TIME

    /** Every key of the group, as the Dev build shows them. */
    val ALL = listOf(
        GOOGLE_HEAD_UNIT, VEHICLE, AUTO_CROP, BAR_MAP, STRONGER_VIDEO, CONTAIN_BIG_FRAMES, RAISED_LIMITS,
        RESUME_AFTER_KILL, QUIET_REACTION, REACT_STALLED_OUTPUT,
    ) + TRIALS

    /** The six keys a release shows; the others are the Dev build's. */
    val RELEASE_SHOWN = listOf(GOOGLE_HEAD_UNIT, VEHICLE, AUTO_CROP, BAR_MAP, STRONGER_VIDEO, CONTAIN_BIG_FRAMES)

    /** The keys the group shows in a build. */
    fun shown(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): List<String> =
        if (debugBuild) ALL else RELEASE_SHOWN + listOfNotNull(RAISED_LIMITS.takeIf { raisedLimitsOffered(debugBuild = false) })

    /** The one decision on who has "Aumentar os limites do painel": the Dev build alone for now. True here gives a release its row (off as it comes) and lets it be turned on. */
    private const val RAISED_LIMITS_IN_RELEASE = false

    /** Whether a build offers [RAISED_LIMITS]: where it does not, the row is hidden and the switch is off whatever a file stored. */
    fun raisedLimitsOffered(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild || RAISED_LIMITS_IN_RELEASE

    /** Whether the five keys that depend on the build start on (all but [AUTO_CROP], [BAR_MAP] and [STRONGER_VIDEO], on in every build, and [VEHICLE], a motorcycle in every build): in the Dev build; never in a release. */
    fun onByDefault(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild
}

/** The dash's trials the rider turned on ([DashTrial]). Its text is one plain word, so the ride log's lines, read from the settings' own text, stay whole. */
data class TrialSet(val on: Set<DashTrial> = emptySet()) {
    fun with(trial: DashTrial, chosen: Boolean) = TrialSet(if (chosen) on + trial else on - trial)

    override fun toString() = DashTrial.entries.filter { it in on }.joinToString(".") { it.name }.ifEmpty { "none" }
}
