package com.reau.app.ui

import android.app.Activity
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.aa.PodTouch
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.PodAreaStore
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.theme.Grafite
import com.reau.app.video.PhonePreview
import com.reau.app.video.PodAreaCheck
import com.reau.app.video.PodOrientation
import com.reau.app.video.PodVideoNow
import com.reau.app.video.PodVideoPlan
import kotlinx.coroutines.delay

/**
 * The "Tela do Android Auto" of the Tripper Pod mode (the owner's decisions of 12/12/2026): Android Auto's picture fills the whole phone, to its edges and under the camera's cutout, with only one thin bar
 * (the back arrow and the "?") at the edge where the phone's top is. The system's bars are hidden (a swipe from the edge shows them for a moment), the screen stays lit while it is open, and the
 * window is held in the position the rider chose in the settings ([PodOrientation]) and let go when it closes. A finger goes to Android Auto as it is, every finger at once ([PodTouch]).
 *
 * The compositor owns the picture and the decoder ([com.reau.app.service.PodPicture]): this screen only gives it a surface to show the usable rectangle on, so opening, closing, the back stack, the phone's
 * screen going off and Android Auto's own keyboard covering it never stop the decoder or let go of the video focus; the dash is not part of this mode.
 */
@Composable
fun PodAndroidAutoScreen(onBack: () -> Unit, chosen: PodOrientation) {
    val plan by PodVideoNow.video.collectAsStateWithLifecycle()
    // The picture's own position while a session runs (the choice of the settings counts from the next Ligar); the settings' choice with none.
    val orientation = plan?.orientation ?: chosen
    val back = remember { PodScreenBack(onBack) }
    val view = LocalView.current
    BackHandler { back.systemBack() }
    PodWindowWhile(orientation)
    ImmersiveWhile(true)
    DisposableEffect(Unit) {
        onDispose {
            // A finger that was down when the screen went is taken back at once, and the preview is switched off (the decoder is not touched).
            PhonePreview.fingers(PodTouch(PodTouch.Action.CANCEL, 0, emptyList()))
            PhonePreview.hide()
        }
    }
    var surface by remember { mutableStateOf(0 to 0) }
    PodAreaWatch(surface)
    AppTheme {
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("pod_screen")) {
            val barDp = with(LocalDensity.current) { (plan?.barPx ?: 0).toDp() }.coerceAtLeast(PodVideoPlan.BAR_DP.dp)
            // The bar is where the position asked puts it until the system has had time to turn the window; then it goes where the phone's top really is (the display's rotation: a maker may have ignored
            // the position). The picture's view is one and moves with the bar, so a change of side does not make a new surface.
            val edge = PodOrientation.barEdgeNow(orientation, rememberSettled(orientation), rememberDisplayRotation(view).value)
            val picture = remember { movableContentOf<Modifier> { modifier -> PodSurface(modifier) { w, h -> surface = w to h } } }
            BarLayout(edge, bar = { PodBar(edge, barDp, back) }, picture = picture)
            if (back.asking) BackQuestion(back)
        }
    }
}

/** Whether [PodOrientation.SETTLE_MS] passed since [orientation] was asked: false again whenever the position changes. */
@Composable
private fun rememberSettled(orientation: PodOrientation): Boolean {
    var settled by remember(orientation) { mutableStateOf(false) }
    LaunchedEffect(orientation) {
        delay(PodOrientation.SETTLE_MS)
        settled = true
    }
    return settled
}

/** The display's rotation as it is now, followed through the display service (a turn of 0 to 180 degrees changes no configuration, so nothing else would say it). */
@Composable
private fun rememberDisplayRotation(view: android.view.View): androidx.compose.runtime.State<Int?> {
    val rotation = remember { mutableStateOf(view.display?.rotation) }
    DisposableEffect(view) {
        val displays = view.context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == view.display?.displayId) rotation.value = view.display?.rotation
            }
        }
        displays?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        rotation.value = view.display?.rotation
        onDispose { displays?.unregisterDisplayListener(listener) }
    }
    return rotation
}

/** The bar and the picture in the order of the bar's edge: the picture takes all that the bar does not. */
@Composable
private fun BarLayout(edge: PodOrientation.BarEdge, bar: @Composable () -> Unit, picture: @Composable (Modifier) -> Unit) {
    when (edge) {
        PodOrientation.BarEdge.TOP -> Column(Modifier.fillMaxSize()) { bar(); picture(Modifier.weight(1f).fillMaxWidth()) }
        PodOrientation.BarEdge.BOTTOM -> Column(Modifier.fillMaxSize()) { picture(Modifier.weight(1f).fillMaxWidth()); bar() }
        PodOrientation.BarEdge.LEFT -> Row(Modifier.fillMaxSize()) { bar(); picture(Modifier.weight(1f).fillMaxHeight()) }
        PodOrientation.BarEdge.RIGHT -> Row(Modifier.fillMaxSize()) { picture(Modifier.weight(1f).fillMaxHeight()); bar() }
    }
}

/** The thin bar: the back arrow and the "?", a row at the top or the bottom, a column at the side when the phone is on its side. */
@Composable
private fun PodBar(edge: PodOrientation.BarEdge, thickness: Dp, back: PodScreenBack) {
    var help by rememberSaveable { mutableStateOf(false) }
    val ink = Color(INK)
    val arrow = @Composable {
        BarButton(edge.vertical, thickness, "pod_screen_back", { back.barBack() }) {
            MsIcon(R.drawable.ic_ms_arrow_back, ICON, ink, description = stringResource(R.string.action_back))
        }
    }
    val question = @Composable {
        BarButton(edge.vertical, thickness, "pod_screen_help", { help = true }) {
            MsIcon(R.drawable.ic_ms_help, ICON, ink, description = stringResource(R.string.help_open))
        }
    }
    if (edge.vertical) {
        Column(
            Modifier.fillMaxHeight().width(thickness).background(Grafite).testTag("pod_screen_bar"),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween,
        ) { arrow(); question() }
    } else {
        Row(
            Modifier.fillMaxWidth().height(thickness).background(Grafite).testTag("pod_screen_bar"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
        ) { arrow(); question() }
    }
    if (help) HelpSheet(HelpScreenId.AA_SCREEN) { help = false }
}

/** A button of the bar: as thick as the bar and 48 dp along it. */
@Composable
private fun BarButton(vertical: Boolean, thickness: Dp, tag: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val size = if (vertical) Modifier.width(thickness).height(TOUCH) else Modifier.width(TOUCH).height(thickness)
    Box(size.clickable(role = Role.Button, onClick = onClick).testTag(tag), contentAlignment = Alignment.Center) { icon() }
}

/** "Back to REau?": the system's Back asks; "Stay" and Back on it keep the screen. */
@Composable
private fun BackQuestion(back: PodScreenBack) {
    AlertDialog(
        onDismissRequest = back::stay,
        title = { Text(stringResource(R.string.pod_screen_back_title)) },
        text = { Text(stringResource(R.string.pod_screen_back_text)) },
        confirmButton = { TextButton(back::confirm, Modifier.testTag("pod_screen_back_yes")) { Text(stringResource(R.string.pod_screen_back_yes)) } },
        dismissButton = { TextButton(back::stay, Modifier.testTag("pod_screen_back_no")) { Text(stringResource(R.string.pod_screen_back_no)) } },
        modifier = Modifier.countsAsTouch().testTag("pod_screen_back_question"),
    )
}

/** The picture's surface: it shows the compositor's picture, is held lit, and every finger on it goes to Android Auto. [onSize] is told its size as it changes. */
@Composable
private fun PodSurface(modifier: Modifier, onSize: (Int, Int) -> Unit) {
    AndroidView(
        factory = { context ->
            PodPictureView(context).apply {
                // Lit while the screen is open: the view's own flag is the screen's alone, apart from the lock mode's window flag.
                keepScreenOn = true
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) = Unit
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        PhonePreview.show(holder.surface, width, height)
                        onSize(width, height)
                    }
                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        PhonePreview.fingers(PodTouch(PodTouch.Action.CANCEL, 0, emptyList()))
                        PhonePreview.hide()
                    }
                })
                setOnTouchListener { view, event ->
                    PodTouchEvents.of(event)?.let(PhonePreview::fingers)
                    if (event.actionMasked == android.view.MotionEvent.ACTION_UP) view.performClick()
                    true
                }
            }
        },
        modifier = modifier.testTag("pod_screen_picture"),
    )
}

/** The picture's surface; it takes a click so a finger listener on it stays accessible (lint's ClickableViewAccessibility). */
private class PodPictureView(context: android.content.Context) : SurfaceView(context) {
    override fun performClick(): Boolean = super.performClick()
}

/**
 * The window while the screen is open: held in the chosen position, drawn into the cutout of a short edge and not fitted to the system bars; all of it given back when the screen closes (the
 * other screens are as they always were). The system may ignore a position (some makers do with the upside-down ones): the display's rotation is looked at and the ride log says it.
 */
@Composable
private fun PodWindowWhile(orientation: PodOrientation) {
    val view = LocalView.current
    val activity = generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
    DisposableEffect(activity) {
        val window = activity?.window
        val savedCutout = window?.attributes?.layoutInDisplayCutoutMode
        if (window != null) {
            window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
            WindowCompat.setDecorFitsSystemWindows(window, false)
        }
        onDispose {
            if (window != null) {
                if (savedCutout != null) window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = savedCutout }
                WindowCompat.setDecorFitsSystemWindows(window, true)
            }
            // Always the same fixed value, never what was read on the way in (see [PodOrientation.RESTORED]).
            activity?.requestedOrientation = PodOrientation.RESTORED
        }
    }
    // Only when the position changes (not at every recomposition).
    LaunchedEffect(activity, orientation) { activity?.requestedOrientation = orientation.activityOrientation }
    LaunchedEffect(orientation) {
        delay(PodOrientation.SETTLE_MS)
        PodRotationCheck.line(orientation, view.display?.rotation)?.let { RideDiagnostics.log("pod", it) }
    }
}

/** When the real surface is not the area the margin was made for, the real one is kept for the next Ligar and the log says so ([PodAreaCheck]). */
@Composable
private fun PodAreaWatch(surface: Pair<Int, Int>) {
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

private val ICON = 22.dp
private val TOUCH = 48.dp
private const val INK = 0xFFECE7DDL
private const val AREA_WAIT_MS = 800L
