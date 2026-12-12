package com.reau.app.settings

/**
 * The "First steps" card of the home screen (06/12/2026): the four steps of the first connection and the button to the video, for whoever has never connected. The decisions are
 * here, with no Android in them: [next] says what the card's state becomes, [shown] whether it is drawn.
 *
 * The state is kept ([HomeCardsStore]): [State.UNKNOWN] until the home screen first looks, then [State.PENDING] (a rider who has not connected yet: the card shows) or
 * [State.DONE] (it never comes back). It is DONE
 *  - the first time Android Auto is active and the dash ready (the first steps worked), or, in the Tripper Pod mode (which has no dash), the pod ready ([podReady]), or
 *  - when the rider taps "Dismiss", or
 *  - at the first look, for a rider who has connected before. The sign of that is that the phone has joined the dash's Wi-Fi from REau
 *    ([com.reau.app.dash.DashPairing.joinedSsid], written when Android's own question was answered): it is the most reliable record the app has of a connection, it is written by
 *    the first real join and survives an update of the app. (A paired name alone is not: it can be typed in or learned from the Wi-Fi list with nothing connected.)
 *    A rider who updates from a version where he connected never sees the card; a new install does, until the first ride works.
 * The look at the start decides once: a rider who is half way through the first steps (the Wi-Fi joined, the rest not ready yet) keeps the card, since he was already PENDING.
 */
object FirstSteps {
    enum class State { UNKNOWN, PENDING, DONE }

    /** The state that [name] stands for in the kept file; anything unknown or absent is [State.UNKNOWN]. */
    fun fromStored(name: String?): State = State.entries.firstOrNull { it.name == name } ?: State.UNKNOWN

    /**
     * What the state becomes: DONE stays DONE; a dismissal, or Android Auto active with the dash ready, makes it DONE; the first look ([State.UNKNOWN]) makes it DONE for a
     * rider who [joinedBefore] and PENDING for one who did not. [podReady]: the projection runs in the pod mode and the pod is ready, which is what "worked" means where there is no dash.
     */
    @Suppress("LongParameterList") // the state and the facts of the projection that decide it, each a plain yes or no
    fun next(
        state: State, joinedBefore: Boolean, androidAutoActive: Boolean, dashReady: Boolean, dismissed: Boolean, podReady: Boolean = false,
    ): State = when {
        state == State.DONE -> State.DONE
        dismissed || androidAutoActive && (dashReady || podReady) -> State.DONE
        state == State.PENDING -> State.PENDING
        joinedBefore -> State.DONE
        else -> State.PENDING
    }

    /** Whether the card is drawn: for a PENDING state, and for the one look before the state is kept (UNKNOWN) of a rider who has not [joinedBefore]. */
    fun shown(state: State, joinedBefore: Boolean): Boolean = when (state) {
        State.PENDING -> true
        State.UNKNOWN -> !joinedBefore
        State.DONE -> false
    }
}
