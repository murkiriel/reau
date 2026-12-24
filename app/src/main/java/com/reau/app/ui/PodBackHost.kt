package com.reau.app.ui

import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.AndroidPodCompanion
import com.reau.app.pod.PodBackAsk
import com.reau.app.pod.PodBackPrefs
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import com.reau.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * What the activity holds for the association with the Pod ([PodBackAsk]): the system's window is an IntentSender that only an activity starts, and its end comes back to the activity's
 * result. Made with the activity (a result launcher is registered before it starts); the association itself ([ask]) is made only when the rider's tap needs it.
 */
internal class PodBackHost(activity: ComponentActivity) {
    private val scope: CoroutineScope = activity.lifecycleScope

    private val companion: AndroidPodCompanion by lazy {
        AndroidPodCompanion(activity) { launcher.launch(IntentSenderRequest.Builder(it).build()) }
    }

    private val launcher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { answered(it.resultCode) }

    val ask: PodBackAsk by lazy {
        val later: (Long, () -> Unit) -> () -> Unit = { ms, step ->
            val run = Runnable(step)
            handler.postDelayed(run, ms)
            val drop: () -> Unit = { handler.removeCallbacks(run) }
            drop
        }
        val offMain: (() -> Unit) -> Unit = { step -> scope.launch(Dispatchers.IO) { runCatching { step() } } }
        PodBackAsk(companion, PodBackPrefs.open(activity), { RideDiagnostics.log("ui", it) }, later, offMain)
    }

    private val settings by lazy { SettingsStore.open(activity) }

    /** The phone's Bluetooth in the pod mode, made with the activity as this is ([PodBluetoothHost]). */
    val bluetooth = PodBluetoothHost(activity)

    private val handler = Handler(Looper.getMainLooper())

    init {
        // The watch of a search that is still waiting goes with the activity: nothing is left on the handler.
        activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) = handler.removeCallbacksAndMessages(null)
            },
        )
    }

    // The result of the window. When no search was waiting for it (the app was recreated meanwhile) nothing was heard: what the system holds is read again, off the main thread.
    private fun answered(resultCode: Int) {
        if (!companion.chooserAnswered(resultCode)) scope.launch(Dispatchers.IO) { runCatching { ask.refresh() } }
    }

    /**
     * The rider's tap on "Permitir" of Dados da moto: the system's window, with the same reading of the mode as the row ([PodLook.podSide]: the mode of the run that goes on, else the
     * chosen one); the dash mode has no such row and never gets here.
     */
    fun allow() {
        val projection = ProjectionService.projection.value
        ask.ask(PodLook.podSide(projection, settings.load().tripperPodInUse()), running = projection.phase != Phase.STOPPED)
    }
}
