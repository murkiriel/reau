package com.reau.app.dash

/**
 * What [DashWifiSuggestions.hold] does when the state of the hold is asked to change: the decision, apart from Android (the hold itself is only a flag and a call to WifiManager).
 */
internal object SuggestionHold {
    /** Nothing, only keep the state, or act (sync and say it in the ride log). */
    enum class Step { NOTHING, STATE_ONLY, ACT }

    /**
     * The same state again does nothing. With no suggestion in effect or to come (the switch "join the bike's Wi-Fi by itself" off, or the dash's name not known) there is nothing to take away
     * or put back: the state is kept (a switch turned on during the wait must not bring the suggestion back before it ends) but nothing is applied and no line is written.
     */
    fun of(held: Boolean, on: Boolean, suggested: Boolean): Step = when {
        held == on -> Step.NOTHING
        !suggested -> Step.STATE_ONLY
        else -> Step.ACT
    }
}
