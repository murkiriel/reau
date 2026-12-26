package com.reau.app.ui

/**
 * When the donation sheet ([DonateSheet]) opens by itself (the owner's decision of 26/12/2026): at the [OPENINGS]th opening of the app since it last did, and with at least [GAP_MS]
 * between one such time and the next (the first one has none to wait for). Openings that come before the days are over leave it owed: it opens at the first one after them. There is no
 * way to turn it off and no setting. An opening is the main screen coming to the front with the app closed before, or after [AWAY_MS] or more away from it ([isOpening]).
 * No Android here: tested on the JVM. What is kept, and the screen's side of it, are [DonateAutoOpen]'s.
 */
internal object DonatePrompt {
    const val OPENINGS = 30
    const val GAP_MS = 15L * 24 * 60 * 60 * 1000
    const val AWAY_MS = 30L * 60 * 1000

    /** The openings counted since the sheet last opened by itself, and when it did (the phone's clock, 0: never). */
    data class State(val openings: Int = 0, val shownAtMs: Long = 0L)

    /**
     * Whether the main screen coming to the front is an opening: with the app closed before ([appWasClosed]: the activity made anew, with no saved state), or [AWAY_MS] after it left the
     * front ([leftAtMs], 0 when none was kept). A turn of the phone, a recreation or a short visit to another app are none. A clock that went back makes the time away negative: not an opening,
     * and the next leaving keeps a time of the new clock.
     */
    fun isOpening(appWasClosed: Boolean, leftAtMs: Long, nowMs: Long): Boolean = appWasClosed || (leftAtMs > 0L && nowMs - leftAtMs >= AWAY_MS)

    /**
     * [state] with one more opening. A time of showing that is ahead of [nowMs] (the phone's clock went back) is taken as now: the sheet waits the days once from here, neither for as long
     * as the clock was wrong nor not at all.
     */
    fun opened(state: State, nowMs: Long): State = State(minOf(state.openings + 1, OPENINGS), minOf(state.shownAtMs, nowMs))

    fun due(state: State, nowMs: Long): Boolean = state.openings >= OPENINGS && (state.shownAtMs == 0L || nowMs - state.shownAtMs >= GAP_MS)

    /** What is kept once the sheet opened by itself: the count at zero and the time. */
    fun shown(nowMs: Long): State = State(0, nowMs)

    /** What is on the phone's screen at the look of an opening ([free]). [starting]: a Ligar is on its way; [locked]: the phone or REau's lock mode has the screen. */
    data class Screen(
        val resumed: Boolean, val mainScreen: Boolean, val panelAsking: Boolean, val lockNotice: Boolean, val overlayOpen: Boolean,
        val projectionStopped: Boolean, val starting: Boolean, val locked: Boolean,
    )

    /**
     * Whether the main screen is at rest and in sight, with nothing on it or on its way: REau in front, the main screen on show (never under the terms or another screen), no question of the
     * panel, notice of the lock mode, dialog or sheet (as [PodAutoOpen.free]), the projection off and not being switched on or off, the phone unlocked and no screen of the lock mode up.
     */
    fun free(screen: Screen): Boolean = with(screen) {
        PodAutoOpen.free(mainScreen, panelAsking, lockNotice, overlayOpen, resumed) && projectionStopped && !starting && !locked
    }
}
