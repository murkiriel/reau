package com.reau.app.service

import android.content.Context
import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.PodForget
import com.reau.app.pod.PodReadings
import com.reau.app.pod.PodStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Esquecer o Pod" after the rider's confirmation: with the projection on it is switched off first and waited for (as for the dash, up to [STOP_WAIT_MS]), then the pod kept and what it said go ([PodForget]),
 * off the main thread (the Keystore's store is opened). The app's own scope, not the screen's: turning the phone in the middle of the wait must not cancel the forgetting. The dash's pairing is not touched.
 */
internal object PodForgetAction {
    private const val STOP_WAIT_MS = 5_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun run(context: Context) {
        val app = context.applicationContext
        if (ProjectionService.projection.value.phase != Phase.STOPPED) ProjectionService.stop(context)
        scope.launch {
            withTimeoutOrNull(STOP_WAIT_MS) { ProjectionService.projection.first { it.phase == Phase.STOPPED } }
            PodForget.forget(PodStore.open(app), PodReadings.shared) { RideDiagnostics.log("ui", it) }
        }
    }
}
