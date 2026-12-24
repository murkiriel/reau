package com.reau.app.ui

/** What the weather screen draws in each mode ([PodLook.podSide]): the dash mode as it always was; the pod mode a reading with no switch and no line of what the dash was sent. */
internal object WeatherLook {
    /** Whether the forecast is drawn (and fetched when the screen shows): the switch says so in the dash mode; the pod mode has no switch, so the reading is always on. */
    fun reading(enabled: Boolean, pod: Boolean): Boolean = enabled || pod

    /** The switch "Clima no painel": the dash's. */
    fun switchShown(pod: Boolean): Boolean = !pod

    /** The line of what was sent to the dash: the dash's. */
    fun sentShown(pod: Boolean): Boolean = !pod
}
