package com.reau.app.ui

import android.app.Activity
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.Build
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.PodAreaStore
import com.reau.app.video.PodAreaCheck
import com.reau.app.video.PodImmersion
import com.reau.app.video.PodOrientation
import com.reau.app.video.PodVideoNow
import kotlinx.coroutines.delay

/**
 * The dialog's own window: drawn into the cutout of a short edge, with the system bars hidden (a swipe from the edge shows them for a moment). It dies with the dialog, so the activity's window is never touched.
 */
@Composable
internal fun PodDialogWindow() {
    val view = LocalView.current
    val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
    val hideBars = remember(view, window) {
        {
            if (window != null) WindowCompat.getInsetsController(window, view).hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(view) {
        // The bars asked out as soon as the window exists, and again at each gain of its focus: the system may show them again when the window gets focus (the very first time it opens, or back from another
        // activity), and a request made before it could be heard is lost. The window may have no focus at all for a while (Android Auto's own screen holds the top resumed activity of another display): the
        // bars are then asked out, shown all the same, and the picture must not lie under a colour of theirs, so the window's bars are drawn clear ([clearBarColors]).
        val onFocus = android.view.ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            RideDiagnostics.log("pod", "pod screen: the window ${if (focused) "got" else "lost"} the focus (${barsReading(view)})")
            if (focused) hideBars()
        }
        if (window != null) {
            window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
            WindowCompat.getInsetsController(window, view).systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            clearBarColors(window)
            hideBars()
        }
        RideDiagnostics.log("pod", "pod screen: opened (${barsReading(view)})")
        view.viewTreeObserver.addOnWindowFocusChangeListener(onFocus)
        onDispose {
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(onFocus)
            RideDiagnostics.log("pod", "pod screen: closed")
        }
    }
    // The opening's request made again a few times while the window settles ([PodImmersion]); after that only the rider's swipe brings a bar. The log says what the window had at each look.
    LaunchedEffect(view) {
        for (wait in PodImmersion.gaps()) {
            delay(wait)
            hideBars()
        }
        RideDiagnostics.log("pod", "pod screen: after the window settled (${barsReading(view)})")
    }
}

/**
 * The window's bars drawn clear: no colour of the status bar or the navigation bar, and no contrast scrim the system adds behind them, so a bar that is up (the window may not have the focus that hides it) lets
 * the picture show through and Android Auto's row of icons at the bottom is never covered by a flat grey of the bar (seen on a phone: the row came back after the keyboard, when the window got its focus).
 */
@Suppress("DEPRECATION") // the bar colours: the only way before Android 15, and harmless after it
private fun clearBarColors(window: android.view.Window) {
    window.statusBarColor = android.graphics.Color.TRANSPARENT
    window.navigationBarColor = android.graphics.Color.TRANSPARENT
    window.isStatusBarContrastEnforced = false
    window.isNavigationBarContrastEnforced = false
}

/** What the log says of the window's bars: its focus, and the room the system's bars take and the part of it that can be tapped (bottom and top, in pixels). */
internal fun barsReading(view: android.view.View): String {
    val insets = androidx.core.view.ViewCompat.getRootWindowInsets(view)
    val bars = insets?.getInsets(WindowInsetsCompat.Type.systemBars())
    val tappable = insets?.getInsets(WindowInsetsCompat.Type.tappableElement())
    val navShown = insets?.isVisible(WindowInsetsCompat.Type.navigationBars())
    return "focus ${view.hasWindowFocus()}, system bars top ${bars?.top} bottom ${bars?.bottom}, " +
        "tappable top ${tappable?.top} bottom ${tappable?.bottom}, navigation bar shown $navShown, view ${view.width}x${view.height}"
}

/**
 * The edge of the bar from the position asked, through the display's rotation, to the real one ([PodOrientation.barEdgeNow]): the asked edge at first, the display's own once its rotation has stood still on
 * another one than asked. The display service says each change of the rotation (a turn of 0 to 180 degrees changes no configuration, so nothing else would say it).
 */
@Composable
internal fun rememberBarEdge(orientation: PodOrientation, view: android.view.View): PodOrientation.BarEdge {
    val requestedAt = remember(orientation) { SystemClock.elapsedRealtime() }
    var rotation by remember(orientation) { mutableStateOf(readRotation(view)) }
    var changedAt by remember(orientation) { mutableStateOf<Long?>(null) }
    var tick by remember(orientation) { mutableStateOf(0) }
    // The rotation as the display has it now, said by the display service or read again: a change is noted with its time. A view of a dialog has no display until its window is up, so the first read of all
    // may be nothing; every later one is the display's own (the context's, when the view's is not there yet).
    val refresh = {
        readRotation(view)?.let { now ->
            if (now != rotation) {
                rotation = now
                changedAt = SystemClock.elapsedRealtime()
            }
        }
    }
    DisposableEffect(view, orientation) {
        val displays = view.context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                // Only the display this window is on: another one (Android Auto's virtual screens) turning is none of the bar's business.
                if (displayId != displayIdOf(view)) return
                refresh()
            }
        }
        displays?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        // A change between the read in `remember` and the registration would be missed: read again once registered.
        refresh()
        onDispose { displays?.unregisterDisplayListener(listener) }
    }
    // Read with its own rotation at each composition: a foldable's other display may be naturally on its side.
    val natural = readNaturalLandscape(view)
    val seen = PodOrientation.phoneRotation(rotation, natural)
    val now = SystemClock.elapsedRealtime()
    val sinceChange = changedAt?.let { now - it }
    // The answer may change with no event: when the wait is over (a maker that ignores a position says nothing). [tick] makes it asked again then, after the display is read once more.
    LaunchedEffect(orientation, seen, changedAt) {
        PodOrientation.barEdgeWaitMs(orientation, seen, SystemClock.elapsedRealtime() - requestedAt, changedAt?.let { SystemClock.elapsedRealtime() - it })
            ?.let {
                delay(it)
                refresh()
                tick++
            }
    }
    return remember(orientation, seen, tick, changedAt) { PodOrientation.barEdgeNow(orientation, seen, now - requestedAt, sinceChange) }
}

/** The display the view's window is on (the default one before its window is up). */
internal fun displayIdOf(view: android.view.View): Int = view.display?.displayId ?: android.view.Display.DEFAULT_DISPLAY

/**
 * The rotation the display REALLY has, from the display service through the application's own context (no adjustment of an activity applies to it: an activity may be told another rotation than the display's,
 * as when the system lays it out for the position it asked), or, where that gives nothing, the view's own display and then its context's (a dialog's view has no display until its window is up). Null when none says.
 */
@Suppress("DEPRECATION") // the window service's default display, the only way before Android 11
internal fun readRotation(view: android.view.View): Int? = runCatching {
    view.context.applicationContext.getSystemService(DisplayManager::class.java)?.getDisplay(displayIdOf(view))?.rotation
}.getOrNull() ?: view.display?.rotation ?: runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        view.context.display?.rotation
    } else {
        view.context.getSystemService(WindowManager::class.java)?.defaultDisplay?.rotation
    }
}.getOrNull()

/**
 * The activity while the screen is open: held in the chosen position and given back as it was on the way in when the screen closes ([PodOrientationRestorer]; the other screens are as they always were). The system may ignore a
 * position (some makers do with the upside-down ones): the display's rotation is looked at and the ride log says it.
 */
@Composable
internal fun PodWindowWhile(orientation: PodOrientation, onDisobeyed: (Boolean) -> Unit = {}) {
    val view = LocalView.current
    val activity = generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
    // The activity's own window may not draw under the display's cutout when the phone is on its side (its default mode): the system then puts a letterbox over the cutout's side, an input window that covers the
    // bar and eats its touches (seen on a phone). While the screen is open the activity draws into the cutout of a short edge, like the screen's own window; the mode it had on the way in is what it gets back
    // when it closes (the window's attributes are not kept by the system across a process that died, so this is never a mode this screen set; nothing else in the app sets one, a test holds that). The
    // orientation, which the system does keep, goes back by [PodOrientationRestorer] (what it asked, and the display's rotation it had). Only the cutout mode: the window's insets and decor are not touched.
    // Only while REau is in front: another screen over it (Android Auto's own keyboard of the phone, which is upright, opens over REau at the very touch of a search) is not to be fought with a lock. The lock
    // is let go as REau goes behind and put again as it comes back, straight from the lifecycle's events (a composition that is not drawn while REau is behind would not run it); the screen's own window stays
    // as it is, so the surface is never made again. Everything the screen puts on the activity goes back the same way: the cutout mode it had and, by [PodOrientationRestorer], what it asked and the rotation it had.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // The position may change with the screen open: the hold lives as long as the activity does and takes the new lock ([PodScreenHold.relock]); it is never made again for it, or what the activity had on the way
    // in would be read again (behind another screen, on its side) and the home screen would stay on its side.
    val orientationNow by rememberUpdatedState(orientation)
    val hold = remember(activity) {
        activity?.let { PodScreenHold(ActivityHost(it), PodOrientationRestorer.engine, orientation.activityOrientation) }
    }
    DisposableEffect(hold, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && hold?.held == true) {
                hold.pause()
                RideDiagnostics.log(
                    "pod",
                    "pod screen: another screen came in front of REau, the position ${orientationNow.degrees} is let go " +
                        "and the activity's own request is back (${barsReading(view)})",
                )
            } else if (event == Lifecycle.Event.ON_RESUME && hold?.held == false) {
                hold.engage()
                RideDiagnostics.log("pod", "pod screen: REau is in front, the position ${orientationNow.degrees} is asked")
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            hold?.end()
        }
    }
    LaunchedEffect(hold, orientation) { hold?.relock(orientation.activityOrientation) }
    PodRotationWatch(orientation, hold, activity, view, onDisobeyed)
}

/**
 * The position asked against the display's real rotation while the screen is open ([PodRotationGuard]): the lock asked again when the system does not follow, the ride log says it, and [onDisobeyed] is told
 * so that the screen tells the rider.
 */
@Composable
private fun PodRotationWatch(orientation: PodOrientation, hold: PodScreenHold?, activity: Activity?, view: android.view.View, onDisobeyed: (Boolean) -> Unit) {
    val tell by rememberUpdatedState(onDisobeyed)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val watcher = remember(orientation) { PodRotationWatcher(SystemClock::elapsedRealtime) }
    LaunchedEffect(orientation, hold, lifecycle) {
        var said: PodRotationGuard.Verdict? = null
        // Only with REau in front; each return to it is a lock put again, with the display's time to turn.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            watcher.locked()
            while (true) {
                delay(PodRotationWatcher.LOOK_MS)
                val shared = activity?.isInMultiWindowMode == true
                val verdict = hold?.takeIf { it.held }?.let { watcher.look(orientation, readLandscape(view), shared) } ?: continue
                val rotation = readRotation(view)
                if (said == null) {
                    // The position asked and what the display says of it, once, in the log (and the line of a rotation that is not the one asked).
                    RideDiagnostics.log(
                        "pod",
                        "pod screen: position ${orientation.degrees} degrees asked (display rotation ${orientation.displayRotation}), " +
                            "the display service says rotation $rotation, the activity's view says ${view.display?.rotation}",
                    )
                    PodRotationCheck.line(orientation, rotation)?.let { RideDiagnostics.log("pod", it) }
                }
                if (verdict == PodRotationGuard.Verdict.ASK_AGAIN) hold?.reask()
                if (verdict != (said ?: PodRotationGuard.Verdict.OBEYED) || verdict == PodRotationGuard.Verdict.ASK_AGAIN) {
                    RideDiagnostics.log(
                        "pod",
                        "pod screen: position ${orientation.degrees} degrees, rotation $rotation, shared screen $shared: " +
                            "${verdict.name.lowercase()} (asked again ${watcher.asks} of ${PodRotationGuard.MAX_ASKS})",
                    )
                }
                said = verdict
                tell(verdict != PodRotationGuard.Verdict.OBEYED)
            }
        }
    }
}

/** Whether the display the view's window is on is shown on its side now, from its real size (the whole display, whatever share of it the window has); null when none says. */
@Suppress("DEPRECATION") // the display's real size, the one way on every Android version REau runs on
internal fun readLandscape(view: android.view.View): Boolean? = runCatching {
    val size = android.graphics.Point()
    view.context.applicationContext.getSystemService(DisplayManager::class.java)?.getDisplay(displayIdOf(view))?.getRealSize(size)
    PodRotationGuard.landscapeOf(size.x, size.y)
}.getOrNull()

/**
 * When the real surface is not the area the margin was made for, the real one is kept for the next Ligar and the log says so ([PodAreaCheck]). The surface is the window less the bar's own thickness, whatever
 * system bar shows (they lie over the picture), so any size it has is the real area the window gave.
 */
@Composable
internal fun PodAreaWatch(surface: Pair<Int, Int>) {
    val context = LocalContext.current
    val plan by PodVideoNow.video.collectAsStateWithLifecycle()
    LaunchedEffect(surface, plan) {
        val current = plan ?: return@LaunchedEffect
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
