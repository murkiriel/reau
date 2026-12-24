package com.reau.app.service

import com.reau.app.dash.DashSession
import com.reau.app.dash.DashState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Tells [report] each failure of the dash session by itself, besides the states [ProjectionMachine.dashLinks] follows. A state flow keeps only its last value: a try that fails at once (a socket
 * Android refuses to bind takes a few milliseconds) goes from ERROR to CONNECTING and back before a busy phone runs the listener, which finds the ERROR it already had and says nothing. The machine,
 * which had just asked for the dash, stayed in "connecting" with nothing left to take it out: no other try and no stop by itself, until the rider turned REau off (23/12/2026). A drop heard twice is
 * one drop for it.
 *
 * Only while the session is still in ERROR: told later than that, with the next try already on its way, it would be taken for a drop of that one.
 *
 * Told from [scope], as the states are, and never on the thread that failed: the machine answers a drop by ending the video loop, which ends its own threads and then waits for the compositor's,
 * and the one that failed may be one of them (the watch over the video's way out, in a debug build). The stop it was carrying out was then cut in half, with the recording left open.
 */
internal fun DashSession.tellFailures(scope: CoroutineScope, report: (DashLink) -> Unit) {
    onError = { scope.launch { if (state.value == DashState.ERROR) report(DashLink.DROPPED) } }
}
