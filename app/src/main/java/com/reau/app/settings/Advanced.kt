package com.reau.app.settings

import com.reau.app.dash.DashTrial

/**
 * The group "Avançado" of the settings (the owner's decision of 18/12/2026; it replaces the debug build's section "Experimental"): which of its keys a build shows and how they start.
 *
 * The Dev build (`debugBuild`) shows these five and, after them, the trials of the dash ([DashTrial] and the arrival with no time): they start OFF in every build, the Dev one
 * too, and a release has neither their rows nor any of them on ([REauSettings.sanitized]); the [DashTrial.standard] ones start ON and are in every build. The five are: the Google head unit identity, the kind of vehicle announced ("Moto" or "Carro", 25/12/2026),
 * "Retomar sozinho", "Reação ao painel mudo" and "Insistir quando o painel não responde ao ligar" ([KEY_INSIST]). A release shows only two of them,
 * and the standard trials ([RELEASE_SHOWN]). The identity and "Retomar sozinho" start ON in the Dev build and OFF in a
 * release ([onByDefault]); "Reação ao painel mudo" starts OFF in both; the insisting starts ON and a release, with no row, always insists ([REauSettings.keyInsistInUse]). Resume and reaction are hidden in a release and always off ([REauSettings.resumeAfterKillInUse], [REauSettings.quietReactionInUse]),
 * whatever a file stored. Someone who already has a key stored keeps his choice: the default is only what a missing
 * key reads (the reaction's key is a new one since 30/12/2026, so everyone started off once).
 */
object Advanced {
    /** The tag (and the name) of each key's row, in the order the group draws them. */
    const val GOOGLE_HEAD_UNIT = "present_as_google_head_unit"
    /** "Como o REau se apresenta ao Android Auto": a motorcycle or a car ([REauSettings.aaVehicle]), a motorcycle in every build. */
    const val VEHICLE = "android_auto_vehicle"
    const val RESUME_AFTER_KILL = "resume_after_kill"
    const val QUIET_REACTION = "quiet_reaction"
    /** "Insistir quando o painel não responde ao ligar" ([REauSettings.keyInsist]): the Dev build's, on as it comes; a release has no row and always does it. */
    const val KEY_INSIST = "key_insist"

    /** The arrival with no time ([com.reau.app.dash.NoTimeTrial]): the row's tag and the name its choice is stored under. The other trials' are their [DashTrial.key]. */
    const val NO_TIME = "trial_no_time"

    /** The rows of the dash's trials, after the others: the Dev build's, and in a release only the standard ones. */
    val TRIALS = DashTrial.entries.map { it.key } + NO_TIME

    /** Every key of the group, as the Dev build shows them. */
    val ALL = listOf(
        GOOGLE_HEAD_UNIT, VEHICLE,
        RESUME_AFTER_KILL, QUIET_REACTION, KEY_INSIST,
    ) + TRIALS

    /** The keys a release shows; the others are the Dev build's. */
    val RELEASE_SHOWN = listOf(GOOGLE_HEAD_UNIT, VEHICLE) + DashTrial.entries.filter { it.standard }.map { it.key }

    /** The keys the group shows in a build. */
    fun shown(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): List<String> =
        if (debugBuild) ALL else RELEASE_SHOWN

    /** Whether the two keys that depend on the build start on ([GOOGLE_HEAD_UNIT] and [RESUME_AFTER_KILL]): in the Dev build; never in a release. */
    fun onByDefault(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild
}

/** The dash's trials the rider turned on ([DashTrial]). Its text is one plain word, so the ride log's lines, read from the settings' own text, stay whole. */
data class TrialSet(val on: Set<DashTrial> = emptySet()) {
    fun with(trial: DashTrial, chosen: Boolean) = TrialSet(if (chosen) on + trial else on - trial)

    /** What a release keeps of the choice. */
    fun standardOnly() = TrialSet(on.filter { it.standard }.toSet())

    override fun toString() = DashTrial.entries.filter { it in on }.joinToString(".") { it.name }.ifEmpty { "none" }

    companion object {
        /** As a build comes: the standard trials on. */
        val AS_IT_COMES = TrialSet(DashTrial.entries.filter { it.standard }.toSet())
    }
}
