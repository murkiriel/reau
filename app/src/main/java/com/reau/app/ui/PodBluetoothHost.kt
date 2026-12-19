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
import androidx.compose.runtime.snapshotFlow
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
import com.reau.app.settings.PodNearbyAsk
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * What the activity holds for the phone's Bluetooth in the Tripper Pod mode (only while the Pod is the chosen panel, [podChosen]: with the Dash it does nothing here). [off] says the Bluetooth is off, read and followed while the screen is
 * started, for the card and the line of the main screen. Ligar's part: when a run of the pod mode begins with REau on the screen, Android's own window to turn the Bluetooth on opens, whatever the rider
 * answers (the projection starts all the same, and the Pod waits for the Bluetooth); the dash mode never gets it. [turnOn] is the card's button. Made with the activity, as a result launcher is
 * registered before it starts.
 */
internal class PodBluetoothHost(private val activity: ComponentActivity) {
    /** The Bluetooth is known to be off (and the phone has one). */
    var off by mutableStateOf(false)
        private set

    /** The nearby devices permission of the pod mode is not given ([PodNearbyAsk.cardWanted]), read with the Bluetooth and after each answer; the card and the headline's line say it. */
    var permissionMissing by mutableStateOf(false)
        private set

    private val watch = PodBluetoothWatch(activity, Handler(Looper.getMainLooper())) { off = !it }

    // The connect permission of Android 12 and later, asked by the card's button when it is missing; granted, the window opens.
    private val connectAnswer = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openWindow() else permissionRefused()
    }

    // The card's button "Liberar": the two permissions of Android 12 and later (the fine location before), asked together.
    private val nearbyAnswer = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers -> nearbyAnswered(answers) }

    /**
     * Whether the Tripper Pod is the panel the rider chose ([com.reau.app.settings.REauSettings.tripperPodInUse]), set by the activity from the settings it holds, so a change of type in the Settings reaches it
     * while the screen is started. A rider with the Tripper Dash gets nothing from this host: no read of the adapter, no receiver of the Bluetooth's state, no follower of the projection.
     */
    var podChosen by mutableStateOf(false)

    init {
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Re-read at each start of the screen and at each change of the type: the Pod chosen starts the watch, the Dash chosen stops it and clears what the card said.
                snapshotFlow { podChosen }.collectLatest { chosen ->
                    if (!chosen) {
                        off = false
                        permissionMissing = false
                        return@collectLatest
                    }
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

    /** The Bluetooth as Android says it now (the quick settings do not pause the screen, and a frozen app may miss the broadcast), and the permission as it stands. */
    private fun read() {
        off = PodBluetooth.isOff(PodBluetooth.enabledNow(activity))
        permissionMissing = PodNearbyAsk.cardWanted(Build.VERSION.SDK_INT, ::granted)
    }

    /** Ligar's window answered ([answers]): the answer is told in the log, and the permission read again (the screen is not stopped by the window, so nothing else would read it). */
    fun startAnswered(answers: Map<String, Boolean>) {
        if (!PanelChoice.enabled()) return
        PodNearbyAsk.answeredAtStart(answers)
        read()
    }

    private fun granted(permission: String) = activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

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
        if (PodBluetooth.windowAllowed(Build.VERSION.SDK_INT, granted(PodPermissions.CONNECT))) openWindow() else connectAnswer.launch(PodPermissions.CONNECT)
    }

    /** The card's button "Liberar": Android's window for the permission; once Android will not ask any more, the app's page, where the rider can give it ([nearbyAnswered]). */
    fun allowNearby() {
        RideDiagnostics.log("pod", "the nearby devices permission is missing: the rider tapped the card, Android's window asked")
        askedAtMs = com.reau.app.util.MonotonicClock.nowMs()
        refusedBefore = PodNearbyAsk.cardAsks(Build.VERSION.SDK_INT).any { !granted(it) && activity.shouldShowRequestPermissionRationale(it) }
        nearbyAnswer.launch(PodNearbyAsk.cardAsks(Build.VERSION.SDK_INT).toTypedArray())
    }

    /** When the card's question was asked, to tell a window the rider answered from one Android never showed ([PodNearbyAsk.afterAnswer]). */
    private var askedAtMs = 0L

    /** Android wanted a reason shown when the card's question was asked: the rider had refused once, so a refusal now is the second and the last ([PodNearbyAsk.afterAnswer]). */
    private var refusedBefore = false

    private fun nearbyAnswered(answers: Map<String, Boolean>) {
        read()
        // A window closed with no answer (the screen left, or the request was cancelled) refused nothing.
        if (answers.isEmpty()) return
        when (PodNearbyAsk.afterAnswer(permissionMissing, com.reau.app.util.MonotonicClock.nowMs() - askedAtMs, refusedBefore)) {
            PodNearbyAsk.AfterAnswer.DONE -> RideDiagnostics.log("pod", "the nearby devices permission was given at the card")
            PodNearbyAsk.AfterAnswer.ASK_AGAIN ->
                RideDiagnostics.log("pod", "the nearby devices permission was refused at the card, or the window closed: Android asks again at the next tap")
            PodNearbyAsk.AfterAnswer.OPEN_APP_PAGE -> {
                RideDiagnostics.log("pod", "the nearby devices permission was refused at the card and Android asks no more: the app's page in Android opened")
                openAppPage()
            }
        }
    }

    private fun openAppPage() {
        val page = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))
        runCatching { activity.startActivity(page) }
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
        openAppPage()
    }

    private fun openWindow() {
        if (!PodBluetooth.windowAllowed(Build.VERSION.SDK_INT, granted(PodPermissions.CONNECT))) {
            RideDiagnostics.log("pod", "Bluetooth is off, the nearby devices permission is missing: the window was not asked")
            return
        }
        RideDiagnostics.log("pod", "Bluetooth is off, asked to turn it on")
        runCatching { activity.startActivity(PodBluetooth.requestIntent()) }
            .onFailure { RideDiagnostics.log("pod", "the window to turn Bluetooth on did not open: ${com.reau.app.util.FailureText.of(it)}") }
    }
}
