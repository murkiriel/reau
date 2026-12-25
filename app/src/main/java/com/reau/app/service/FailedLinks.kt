package com.reau.app.service

import com.reau.app.dash.DashSession
import com.reau.app.dash.DashState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Tells [report] the dash session's links for the machine ([ProjectionMachine.dashLinks], listened to on [statesScope]) and, besides them, each failure by itself. A state flow keeps only its last
 * value: a try that fails at once (a socket Android refuses to bind takes a few milliseconds) goes from ERROR to CONNECTING and back before a busy phone runs the listener, which finds the ERROR it
 * already had and says nothing. The machine, which had just asked for the dash, stayed in "connecting" with nothing left to take it out: no other try and no stop by itself, until the rider turned
 * REau off (23/12/2026).
 *
 * Both ways may hear the same failure, and it is told once, by whichever comes first, known by the number of the session that failed ([DashSession.failedSession]). Told twice, the second could find
 * the machine already trying again (the bike's Wi-Fi back as another network is tried at once) and be counted as the drop of that try. Two sessions that fail one after the other are two drops.
 *
 * A failure is told by itself only while the session is still in ERROR: told later than that, with the next try already on its way, it would be taken for a drop of that one.
 *
 * Told from [scope] or [statesScope], and never on the thread that failed: the machine answers a drop by ending the video loop, which ends its own threads and then waits for the compositor's,
 * and the one that failed may be one of them (the watch over the video's way out, in a debug build). The stop it was carrying out was then cut in half, with the recording left open.
 */
internal fun DashSession.tellLinks(scope: CoroutineScope, statesScope: CoroutineScope = scope, report: (DashLink) -> Unit) {
    val links = ToldLinks({ failedSession }, { state.value == DashState.ERROR }, report)
    statesScope.launch { ProjectionMachine.dashLinks(state).collect(links::tell) }
    onError = { scope.launch { if (state.value == DashState.ERROR) links.tell(DashLink.DROPPED) } }
}

/** What of the two ways' words reaches [report], one at a time, so that they arrive in the order they were taken. */
internal class ToldLinks(private val failedSession: () -> Int, private val inError: () -> Boolean, private val report: (DashLink) -> Unit) {
    private var toldDrop = Int.MIN_VALUE

    @Synchronized
    fun tell(link: DashLink) {
        val failed = failedSession()
        if (link == DashLink.DROPPED) {
            if (toldDrop == failed) return
            toldDrop = failed
        } else if (toldDrop == failed && inError()) {
            // A state read before the failure and said only now: told after the drop, it would leave the machine waiting in "connecting", with the ERROR that follows already told.
            return
        }
        report(link)
    }
}
