package com.reau.app.service

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.reau.app.R
import com.reau.app.bikes.forgets
import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.PodForget
import com.reau.app.pod.PodReadings
import com.reau.app.pod.PodStore
import com.reau.app.settings.PanelType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Esquecer o Pod" after the rider's confirmation: with the projection on it is switched off first and waited for, up to [STOP_WAIT_MS]; when it stopped, the pod kept and what it said go
 * ([PodForget]), off the main thread (the Keystore's store is opened). When it did not stop in time nothing is forgotten (the link may still be using the pod) and the rider is told to try
 * again. The app's own scope, not the screen's: turning the phone in the middle of the wait must not cancel the forgetting. The dash's pairing is not touched.
 */
internal object PodForgetAction {
    private const val STOP_WAIT_MS = 5_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Whether [phases] says [Phase.STOPPED] within [timeoutMs]. */
    internal suspend fun stoppedIn(phases: Flow<Phase>, timeoutMs: Long): Boolean =
        withTimeoutOrNull(timeoutMs) { phases.first { it == Phase.STOPPED } } != null

    fun run(context: Context) {
        val app = context.applicationContext
        val pairings = com.reau.app.bikes.BikeLinks.of(app)
        // Another motorcycle chosen with the projection on does not take the place before the Pod forgotten is this one.
        pairings.holdForForget()
        if (ProjectionService.projection.value.phase != Phase.STOPPED) ProjectionService.stop(context)
        scope.launch {
            if (stoppedIn(ProjectionService.projection.map { it.phase }, STOP_WAIT_MS)) {
                val store = PodStore.open(app)
                // Read before they go: by them the book knows which motorcycle's Pod it was.
                val address = store.address
                val serial = PodReadings.shared.state.value.serial
                pairings.forgets(PanelType.POD)
                PodForget.forget(store, PodReadings.shared) { RideDiagnostics.log("ui", it) }
                com.reau.app.bikes.BikeWatch.forgetPod(app, address, serial)
            } else {
                RideDiagnostics.log("ui", "the pod was not forgotten: the projection did not stop in time")
                pairings.forgotten(null)
                Handler(Looper.getMainLooper()).post { Toast.makeText(app, R.string.pod_forget_not_stopped, Toast.LENGTH_LONG).show() }
            }
        }
    }
}
