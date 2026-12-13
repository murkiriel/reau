package com.reau.app.ui

import android.app.Activity
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.PodAreaStore
import com.reau.app.video.PodAreaCheck
import com.reau.app.video.PodOrientation
import com.reau.app.video.PodVideoNow
import kotlinx.coroutines.delay

/**
 * The dialog's own window: drawn into the cutout of a short edge, with the system bars hidden (a swipe from the edge shows them for a moment). It dies with the dialog, so the activity's window is never touched.
 */
@Composable
internal fun PodDialogWindow() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        if (window != null) {
            window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }
}

/**
 * The edge of the bar from the position asked, through the display's rotation, to the real one ([PodOrientation.barEdgeNow]): the asked edge at first, the display's own once its rotation has stood still on
 * another one than asked. The display service says each change of the rotation (a turn of 0 to 180 degrees changes no configuration, so nothing else would say it).
 */
@Composable
internal fun rememberBarEdge(orientation: PodOrientation, view: android.view.View): PodOrientation.BarEdge {
    val requestedAt = remember(orientation) { SystemClock.elapsedRealtime() }
    var rotation by remember(orientation) { mutableStateOf(view.display?.rotation) }
    var changedAt by remember(orientation) { mutableStateOf<Long?>(null) }
    var tick by remember(orientation) { mutableStateOf(0) }
    DisposableEffect(view, orientation) {
        val displays = view.context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                val now = view.display?.takeIf { it.displayId == displayId }?.rotation ?: return
                if (now != rotation) {
                    rotation = now
                    changedAt = SystemClock.elapsedRealtime()
                }
            }
        }
        displays?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { displays?.unregisterDisplayListener(listener) }
    }
    val now = SystemClock.elapsedRealtime()
    val sinceChange = changedAt?.let { now - it }
    // The answer may change with no event: when the wait is over. [tick] makes it asked again then.
    LaunchedEffect(orientation, rotation, changedAt) {
        PodOrientation.barEdgeWaitMs(orientation, rotation, SystemClock.elapsedRealtime() - requestedAt, changedAt?.let { SystemClock.elapsedRealtime() - it })
            ?.let { delay(it); tick++ }
    }
    return remember(orientation, rotation, tick, changedAt) { PodOrientation.barEdgeNow(orientation, rotation, now - requestedAt, sinceChange) }
}

/**
 * The activity while the screen is open: held in the chosen position and given back as the fixed [PodOrientation.RESTORED] when the screen closes (the other screens are as they always were). The system may ignore a
 * position (some makers do with the upside-down ones): the display's rotation is looked at and the ride log says it.
 */
@Composable
internal fun PodWindowWhile(orientation: PodOrientation) {
    val view = LocalView.current
    val activity = generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
    // Always the same fixed value when it closes, never what was read on the way in (see [PodOrientation.RESTORED]).
    DisposableEffect(activity) { onDispose { activity?.requestedOrientation = PodOrientation.RESTORED } }
    // Only when the position changes (not at every recomposition).
    LaunchedEffect(activity, orientation) { activity?.requestedOrientation = orientation.activityOrientation }
    LaunchedEffect(orientation) {
        delay(PodOrientation.SETTLE_MS)
        PodRotationCheck.line(orientation, view.display?.rotation)?.let { RideDiagnostics.log("pod", it) }
    }
}

/** When the real surface is not the area the margin was made for, the real one is kept for the next Ligar and the log says so ([PodAreaCheck]). */
@Composable
internal fun PodAreaWatch(surface: Pair<Int, Int>, barsHidden: Boolean) {
    val context = LocalContext.current
    val plan by PodVideoNow.video.collectAsStateWithLifecycle()
    LaunchedEffect(surface, plan, barsHidden) {
        // With a system bar showing over the window the surface is smaller than the area the margin was made for: that is not the screen's area.
        val current = plan?.takeIf { barsHidden } ?: return@LaunchedEffect
        delay(AREA_WAIT_MS)
        val verdict = PodAreaCheck.check(current, surface.first, surface.second)
        if (verdict is PodAreaCheck.Verdict.Different) {
            PodAreaStore.open(context).put(current.orientation.landscape, verdict.width, verdict.height)
            RideDiagnostics.log(
                "pod",
                "the full screen's surface is ${verdict.width}x${verdict.height}, not the ${current.areaW}x${current.areaH} the margin was made for: " +
                    "the picture is shown as big as it fits and the margin of the next Ligar is for the real one " +
                    "(Android Auto is told the margin once, when a session begins)",
            )
        }
    }
}

private const val AREA_WAIT_MS = 800L
