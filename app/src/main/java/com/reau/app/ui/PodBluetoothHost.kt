package com.reau.app.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.PodBluetooth
import com.reau.app.pod.PodBluetoothWatch
import com.reau.app.pod.PodPermissions
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import com.reau.app.settings.PanelChoice
import kotlinx.coroutines.launch

/**
 * What the activity holds for the phone's Bluetooth in the Tripper Pod mode (a debug build's only: a release does nothing here). [off] says the Bluetooth is off, read and followed while the screen is
 * started, for the card and the line of the main screen. Ligar's part: when a run of the pod mode begins with REau on the screen, Android's own window to turn the Bluetooth on opens, whatever the rider
 * answers (the projection starts all the same, and the Pod waits for the Bluetooth); the dash mode never gets it. [turnOn] is the card's button. Made with the activity, as a result launcher is
 * registered before it starts.
 */
internal class PodBluetoothHost(private val activity: ComponentActivity) {
    /** The Bluetooth is known to be off (and the phone has one). */
    var off by mutableStateOf(false)
        private set

    private val watch = PodBluetoothWatch(activity, Handler(Looper.getMainLooper())) { off = !it }

    // The connect permission of Android 12 and later, asked by the card's button when it is missing; granted, the window opens.
    private val connectAnswer = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openWindow() else permissionRefused()
    }

    init {
        if (PanelChoice.enabled()) {
            activity.lifecycleScope.launch {
                activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    read()
                    watch.start()
                    try {
                        followStarts()
                    } finally {
                        watch.stop()
                    }
                }
            }
        }
    }

    /** The Bluetooth as Android says it now (the quick settings do not pause the screen, and a frozen app may miss the broadcast). */
    private fun read() {
        off = PodBluetooth.isOff(PodBluetooth.enabledNow(activity))
    }

    /**
     * Follows the projection while the screen is started: a run of the pod mode that begins now (it was stopped when the screen came, or a moment ago) asks the window when the Bluetooth is off. A run that
     * was already going when the screen came is not asked for (the card says it).
     */
    private suspend fun followStarts() {
        var before = ProjectionService.projection.value.phase
        ProjectionService.projection.collect { p ->
            val begins = before == Phase.STOPPED && p.phase != Phase.STOPPED
            before = p.phase
            if (!begins) return@collect
            val enabled = PodBluetooth.enabledNow(activity)
            if (PodBluetooth.askWanted(p.podMode, enabled != null, enabled == true)) openWindow()
        }
    }

    /** The card's button "Ligar o Bluetooth": the window, after the permission of Android 12 and later when it is missing. */
    fun turnOn() {
        if (PodBluetooth.windowAllowed(Build.VERSION.SDK_INT, connectGranted())) openWindow() else connectAnswer.launch(PodPermissions.CONNECT)
    }

    /**
     * The nearby devices permission was refused from the card's button: the window cannot open without it. While Android would still ask (it wants a reason shown, the first refusal), nothing more is
     * done: the next tap asks again. Once Android will not ask any more (refused twice: no reason wanted after a refusal), the app's own page in Android opens (where it can be allowed), as the
     * permissions page does for what Android will not ask again.
     */
    private fun permissionRefused() {
        if (activity.shouldShowRequestPermissionRationale(PodPermissions.CONNECT)) {
            RideDiagnostics.log("pod", "Bluetooth is off, the nearby devices permission was refused once: Android will ask again on the next tap")
            return
        }
        RideDiagnostics.log("pod", "Bluetooth is off, the nearby devices permission was refused: the app's page in Android opened")
        val page = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))
        runCatching { activity.startActivity(page) }
    }

    private fun connectGranted() = activity.checkSelfPermission(PodPermissions.CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun openWindow() {
        if (!PodBluetooth.windowAllowed(Build.VERSION.SDK_INT, connectGranted())) {
            RideDiagnostics.log("pod", "Bluetooth is off, the nearby devices permission is missing: the window was not asked")
            return
        }
        RideDiagnostics.log("pod", "Bluetooth is off, asked to turn it on")
        runCatching { activity.startActivity(PodBluetooth.requestIntent()) }
            .onFailure { RideDiagnostics.log("pod", "the window to turn Bluetooth on did not open: ${com.reau.app.util.FailureText.of(it)}") }
    }
}
