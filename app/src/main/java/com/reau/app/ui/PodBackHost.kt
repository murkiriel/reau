package com.reau.app.ui

import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.AndroidPodCompanion
import com.reau.app.pod.PodBackAsk
import com.reau.app.pod.PodBackPrefs
import com.reau.app.settings.SettingsStore

/**
 * What the activity holds for the association with the Pod ([PodBackAsk]): the system's window is an IntentSender that only an activity starts, and its end comes back to the activity's
 * result. Made with the activity (a result launcher is registered before it starts); the association itself ([ask]) is made only when the rider's tap needs it.
 */
internal class PodBackHost(activity: ComponentActivity) {
    private val companion: AndroidPodCompanion by lazy {
        AndroidPodCompanion(activity) { launcher.launch(IntentSenderRequest.Builder(it).build()) }
    }

    private val launcher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { companion.chooserAnswered(it.resultCode) }

    val ask: PodBackAsk by lazy { PodBackAsk(companion, PodBackPrefs.open(activity)) { RideDiagnostics.log("ui", it) } }

    private val settings by lazy { SettingsStore.open(activity) }

    /** The rider's tap on "Permitir" of Dados da moto: the system's window, only when the pod is the panel in use (the dash mode has no such row and never gets here). */
    fun allow() {
        ask.ask(settings.load().tripperPodInUse())
    }
}
