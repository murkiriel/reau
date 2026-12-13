package com.reau.app.ui

/**
 * Which panel a line of the settings, a question of the help or a button of the debug tools is for (the owner's decision of 11/12/2026): [BOTH] panels, only the round Tripper Dash
 * ([DASH], what the code calls "the dash") or only the small Tripper Pod ([POD]). The screens ask [shownIn] with the answer of [PodLook.podSide]: in the dash mode a [POD] line is not
 * there and in the pod mode a [DASH] line is not there (or, for the experimental ones, is there and dimmed). The dash mode shows exactly what it always showed: a line is [BOTH] unless
 * it was written for one panel, and a new line for the pod is [POD].
 */
enum class Serves {
    BOTH, DASH, POD,

    /** Not drawn in any mode yet: a line for the pod whose function is not wired (it would be a switch that does nothing); it is declared so the stage that wires it has only to say [POD]. */
    LATER;

    /** Whether something that serves this panel is for the mode where the pod side is [pod]. */
    fun shownIn(pod: Boolean): Boolean = this != LATER && (this == BOTH || (this == POD) == pod)
}

/** A line of the settings with the tag it is known by (its row's own), the panel it is for ([serves]) and what draws it. */
internal class ModeRow(val tag: String, val serves: Serves, val content: @androidx.compose.runtime.Composable () -> Unit)

/** The lines of [pod]'s mode, in the order they were declared. */
internal fun List<ModeRow>.forMode(pod: Boolean): List<ModeRow> = filter { it.serves.shownIn(pod) }

/**
 * The groups of the settings, in the order the screen draws them, each with the panel it is for. In the dash mode the list is the one the screen always had; in the pod mode the groups
 * only the dash has are not there ("Compatibilidade do celular", Joystick, the video's profiles, the wallpaper). The voice's group ([VOICE]) is declared in the place the joystick's was
 * but drawn in no mode until the stage of the pod's sound and microphone wires it (the pod's session passes no voice to Android Auto yet: the switch would do nothing). A group that is there may still have only the lines that serve its panel ([ModeRow]).
 */
internal enum class SettingsSection(val serves: Serves) {
    NOW_STRIP(Serves.BOTH),
    PANEL_TYPE(Serves.BOTH),
    EXPERIMENTAL(Serves.BOTH),
    SCREEN_KEEP(Serves.DASH),
    LANGUAGE(Serves.BOTH),
    MAP(Serves.BOTH),
    ON_DASH(Serves.BOTH),
    JOYSTICK(Serves.DASH),
    VOICE(Serves.LATER),
    VIDEO_PROFILES(Serves.DASH),
    CARD(Serves.DASH),
    ANDROID_AUTO(Serves.BOTH),
    DEBUG(Serves.BOTH),
    UPDATE(Serves.BOTH);

    companion object {
        /** The groups the settings draw in the mode where the pod side is [pod], in order. */
        fun of(pod: Boolean): List<SettingsSection> = entries.filter { it.serves.shownIn(pod) }
    }
}
