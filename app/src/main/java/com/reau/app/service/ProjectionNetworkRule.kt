package com.reau.app.service

import com.reau.app.aa.AaLinkState

/**
 * The network server rule, as the machine applies it: with that server (the browser's, "Ver no navegador") on, REau
 * does not look for the dash, since the point is to run Android Auto on something that is not the dash. Switched on while the
 * projection runs, the video and the dash go (and what the let-go session still reports is not heard, [ProjectionMachine]'s
 * dashChanged); switched off, the dash is looked for again.
 */
internal object ProjectionNetworkRule {
    /**
     * The network server switched [on] or off. Off: the dash is looked for again. The card mode has no network server; while preparing, the choice is only kept.
     */
    fun switched(state: Projection, on: Boolean): Step = when {
        state.phase == Phase.STOPPED || state.card || state.podMode || on == state.networkServer -> Step(state, emptyList())
        state.phase == Phase.PREPARING -> Step(state.copy(networkServer = on), emptyList())
        on -> Step(
            DashReturns.over(state).copy(networkServer = true, dash = DashLink.OFF, dashRetries = 0, dashGoneAtMs = null),
            listOfNotNull(
                ProjectionEffect.StopVideo.takeIf { state.dash == DashLink.READY },
                ProjectionEffect.StopDash.takeIf { state.dash != DashLink.OFF },
            ),
        )
        // Off: the dash is looked for at once, whether Android Auto is up or not (it no longer waits for it).
        else -> Step(state.copy(networkServer = false, dash = DashLink.CONNECTING), listOf(ProjectionEffect.StartDash))
    }

    /** Android Auto's side changed to [aa]: its session up with the dash waiting for it starts the dash, unless the network server is on or the pod has the dash's place. */
    fun androidAutoChanged(state: Projection, aa: AaLinkState): Step = when {
        state.phase != Phase.RUNNING -> Step(state, emptyList())
        aa == AaLinkState.ACTIVE && state.dash == DashLink.OFF && !state.networkServer && !state.podMode ->
            Step(state.copy(androidAuto = aa, dash = DashLink.CONNECTING), listOf(ProjectionEffect.StartDash))
        else -> Step(state.copy(androidAuto = aa), emptyList())
    }
}
