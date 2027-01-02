package com.reau.app.settings

import com.reau.app.dash.DashTrial

/**
 * The group "Avançado" of the settings (the owner's decision of 18/12/2026; it replaces the debug build's section "Experimental"): which of its keys a build shows and how they start.
 *
 * The Dev build (`debugBuild`) shows these five and, after them, the trials of the dash ([DashTrial] and the arrival with no time): they start OFF in every build, the Dev one
 * too, and a release has neither their rows nor any of them on ([REauSettings.sanitized]). The five are: the Google head unit identity, the kind of vehicle announced ("Moto" or "Carro", 25/12/2026), "Sempre recortar o mapa" (02/01/2027),
 * "Retomar sozinho" and "Reação ao painel mudo". A release shows only three of them ([RELEASE_SHOWN]). The identity and "Retomar sozinho" start ON in the Dev build and OFF in a
 * release ([onByDefault]); "Reação ao painel mudo" starts OFF in both. Resume and reaction are hidden in a release and always off ([REauSettings.resumeAfterKillInUse], [REauSettings.quietReactionInUse]),
 * whatever a file stored. Someone who already has a key stored keeps his choice: the default is only what a missing
 * key reads (the reaction's key is a new one since 30/12/2026, so everyone started off once).
 */
object Advanced {
    /** The tag (and the name) of each key's row, in the order the group draws them. */
    const val GOOGLE_HEAD_UNIT = "present_as_google_head_unit"
    /** "Como o REau se apresenta ao Android Auto": a motorcycle or a car ([REauSettings.aaVehicle]), a motorcycle in every build. */
    const val VEHICLE = "android_auto_vehicle"
    /** "Sempre recortar o mapa" ([REauSettings.mapCropAlways]), off in every build. A new key: what the old switch of the automatic crop stored is never read. */
    const val MAP_CROP = "map_crop_always"
    const val RESUME_AFTER_KILL = "resume_after_kill"
    const val QUIET_REACTION = "quiet_reaction"

    /** The arrival with no time ([com.reau.app.dash.NoTimeTrial]): the row's tag and the name its choice is stored under. The other trials' are their [DashTrial.key]. */
    const val NO_TIME = "trial_no_time"

    /** The rows of the dash's trials, after the others: the Dev build's. */
    val TRIALS = DashTrial.entries.map { it.key } + NO_TIME

    /** Every key of the group, as the Dev build shows them. */
    val ALL = listOf(
        GOOGLE_HEAD_UNIT, VEHICLE, MAP_CROP,
        RESUME_AFTER_KILL, QUIET_REACTION,
    ) + TRIALS

    /** The keys a release shows; the others are the Dev build's. */
    val RELEASE_SHOWN = listOf(GOOGLE_HEAD_UNIT, VEHICLE, MAP_CROP)

    /** The keys the group shows in a build. */
    fun shown(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): List<String> =
        if (debugBuild) ALL else RELEASE_SHOWN

    /** Whether the two keys that depend on the build start on ([GOOGLE_HEAD_UNIT] and [RESUME_AFTER_KILL]): in the Dev build; never in a release. */
    fun onByDefault(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild
}

/** The dash's trials the rider turned on ([DashTrial]). Its text is one plain word, so the ride log's lines, read from the settings' own text, stay whole. */
data class TrialSet(val on: Set<DashTrial> = emptySet()) {
    fun with(trial: DashTrial, chosen: Boolean) = TrialSet(if (chosen) on + trial else on - trial)

    override fun toString() = DashTrial.entries.filter { it in on }.joinToString(".") { it.name }.ifEmpty { "none" }
}
