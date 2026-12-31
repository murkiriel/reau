package com.reau.app.ui

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.aa.PodTouch
import com.reau.app.service.PodAway
import com.reau.app.service.PodRiderSigns
import com.reau.app.service.PodScreenProbe
import com.reau.app.service.ProjectionService
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.goldWord
import com.reau.app.ui.theme.Grafite
import com.reau.app.util.MonotonicClock
import com.reau.app.video.PhonePreview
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
fun PodAndroidAutoScreen(onBack: () -> Unit, chosen: PodOrientation, noDashStopMinutes: Int = REauSettings().noDashStopMinutes) {
    val holdsScreen = rememberPodScreenHold(noDashStopMinutes)
    val plan by PodVideoNow.video.collectAsStateWithLifecycle()
    // The picture's own position while a session runs (the choice of the settings counts from the next Ligar); the settings' choice with none.
    val orientation = plan?.orientation ?: chosen
    val back = remember { PodScreenBack(onBack) }
    var disobeyed by remember { mutableStateOf(false) }
    PodWindowWhile(orientation) { disobeyed = it }
    DisposableEffect(Unit) {
        onDispose {
            // A finger that was down when the screen went is taken back at once, and the preview is switched off (the decoder is not touched).
            PhonePreview.fingers(PodTouch(PodTouch.Action.CANCEL, 0, emptyList()))
            PhonePreview.hide()
        }
    }
    var surface by remember { mutableStateOf(0 to 0) }
    // The bar has its final thickness from the first frame, before there is a plan: the screen is read as the plan reads it, the camera's cutout included ([podBarPx]).
    val context = LocalContext.current.applicationContext
    val phone = remember(context) { PodScreenProbe.read(context) }
    // The picture's area is the window less the bar's own thickness, whatever the system's bars do (they lie over it when they show), so the surface is always the area the margin was made for.
    PodAreaWatch(surface)
    // A window of its own, edge to edge and immersive: nothing of the activity's window (its insets, its decor, its bars) is touched, so there is nothing to give back when it closes. The system's Back
    // asks "Back to REau?" ([PodScreenBack]); the window is taken away only when the composition leaves it.
    Dialog(onDismissRequest = back::systemBack, properties = PodDialogProperties) {
        PodDialogWindow()
        AppTheme {
            Box(Modifier.fillMaxSize().background(Color.Black).countsAsTouch().testTag("pod_screen")) {
                val view = LocalView.current
                val barDp = with(LocalDensity.current) { podBarPx(plan, phone).toDp() }.coerceAtLeast(PodVideoPlan.BAR_DP.dp)
                val pads = rememberBarPads(WindowInsets.systemBars)
                // The bar is where the position asked puts it until the display's rotation has stood still on another one (a maker may have ignored the position); the picture's view stays where it is in
                // the tree, whatever the edge, so a change of side only moves the room left for the bar and never makes a new surface.
                val edge = rememberBarEdge(orientation, view)
                BarLayout(
                    edge, barDp, pads,
                    bar = { modifier -> PodBar(modifier, edge, pads, back) },
                    picture = { modifier -> PodSurface(modifier, holdsScreen) { w, h -> surface = w to h } },
                )
                val notice = rememberPodNotice(disobeyed)
                PodScreenNotices(edge, barDp, pads, notice)
                // The tip of the first openings: a small card of its own size beside the bar, nothing over the picture otherwise. It waits while a notice is up.
                PodKeyboardHint(edge, barDp, pads, waits = notice != null)
                if (back.asking) BackQuestion(back)
            }
        }
    }
}

/** The system bars' room at each edge of the window, as the bar's buttons need it. The picture never reads it. */
internal data class BarPads(val top: Dp, val bottom: Dp, val left: Dp, val right: Dp) {
    /** The room of the system bar at [edge]: what the bar's own box grows by, so that its buttons stay out from under that system bar. */
    fun at(edge: PodOrientation.BarEdge): Dp = when (edge) {
        PodOrientation.BarEdge.TOP -> top
        PodOrientation.BarEdge.BOTTOM -> bottom
        PodOrientation.BarEdge.LEFT -> left
        PodOrientation.BarEdge.RIGHT -> right
    }
}

/** The room of the system's bars in the window [insets] are read from (the dialog's own), as [BarPads]. */
@Composable
internal fun rememberBarPads(insets: WindowInsets): BarPads {
    val density = LocalDensity.current
    return with(density) {
        BarPads(
            insets.getTop(density).toDp(), insets.getBottom(density).toDp(),
            insets.getLeft(density, LayoutDirection.Ltr).toDp(), insets.getRight(density, LayoutDirection.Ltr).toDp(),
        )
    }
}

/**
 * The bar and the picture: the picture fills the window less the bar's [thickness] at the bar's edge ([pictureGap]), and the system's bars, when they show, lie over it. The bar sits at its edge, in a box
 * that grows by the system bar's room there ([barRoom]) with its buttons kept out from under the system's bars ([pads]); that growth lies over the picture only where a system bar is over it anyway. One
 * tree whatever the edge, so the picture's view is never moved, detached or made again by a change of side, and its size changes only with the window's (a rotation), never with a system bar.
 */
@Composable
internal fun BarLayout(
    edge: PodOrientation.BarEdge, thickness: Dp, pads: BarPads,
    bar: @Composable (Modifier) -> Unit, picture: @Composable (Modifier) -> Unit,
) {
    val room = barRoom(edge, thickness, pads)
    Box(Modifier.fillMaxSize()) {
        picture(Modifier.fillMaxSize().padding(pictureGap(edge, thickness)))
        val place = when (edge) {
            PodOrientation.BarEdge.TOP -> Modifier.align(Alignment.TopStart).fillMaxWidth().height(room)
            PodOrientation.BarEdge.BOTTOM -> Modifier.align(Alignment.BottomStart).fillMaxWidth().height(room)
            PodOrientation.BarEdge.LEFT -> Modifier.align(Alignment.TopStart).fillMaxHeight().width(room)
            PodOrientation.BarEdge.RIGHT -> Modifier.align(Alignment.TopEnd).fillMaxHeight().width(room)
        }
        bar(place)
    }
}

/**
 * Makes the face a touch target that takes none of the touch from the buttons inside it: with a pointer input of its own the face is what a finger on it hits, so the picture under it (the face lies over its
 * last rows where a system bar shows) gets nothing and Android Auto is not touched. It consumes nothing: a consumption, in whichever pass, is seen by the buttons' tap (which gives up when a move or the
 * up is consumed) and a real finger's small moves would cancel their click.
 */
private fun Modifier.blocksTouchBelow(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent() }
}

/** The thin bar: the back arrow and the "?", a row at the top or the bottom, a column at the side when the phone is on its side. [pads] keeps the buttons out from under the system's bars. */
@Composable
internal fun PodBar(modifier: Modifier, edge: PodOrientation.BarEdge, pads: BarPads, back: PodScreenBack) {
    var help by rememberSaveable { mutableStateOf(false) }
    val ink = Color(INK)
    val arrow = @Composable {
        BarButton("pod_screen_back", { back.barBack() }) {
            MsIcon(R.drawable.ic_ms_arrow_back, ICON, ink, description = stringResource(R.string.action_back))
        }
    }
    val question = @Composable {
        BarButton("pod_screen_help", { help = true }) {
            MsIcon(R.drawable.ic_ms_help, ICON, ink, description = stringResource(R.string.help_open))
        }
    }
    val inner = barInner(edge, pads)
    // The bar's own face is a touch target, so a finger on the part of it that lies over the picture (under a system bar that shows) never goes down to the picture and to Android Auto.
    val face = modifier.background(Grafite).blocksTouchBelow().padding(inner).testTag("pod_screen_bar")
    if (edge.vertical) {
        Column(face, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) { arrow(); question() }
    } else {
        Row(face, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) { arrow(); question() }
    }
    // The pod mode's help: the search is typed on the phone's keyboard, which the key of Android Auto's own keyboard opens (the question that replaces the dash's "Search does not work").
    if (help) HelpSheet(HelpScreenId.AA_SCREEN, pod = true) { help = false }
}

/** A button of the bar: 48 dp square (the bar's thickness is its own, and the icon is centred in the room it has). */
@Composable
private fun BarButton(tag: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Box(Modifier.size(TOUCH).clickable(role = Role.Button, onClick = onClick).testTag(tag), contentAlignment = Alignment.Center) { icon() }
}

/** "Back to REau?": the system's Back asks; "Stay" and Back on it keep the screen. */
@Composable
private fun BackQuestion(back: PodScreenBack) {
    AlertDialog(
        onDismissRequest = back::stay,
        title = { Text(stringResource(R.string.pod_screen_back_title)) },
        text = { Text(stringResource(R.string.pod_screen_back_text)) },
        confirmButton = {
            TextButton(back::confirm, Modifier.testTag("pod_screen_back_yes")) { Text(stringResource(R.string.pod_screen_back_yes), color = goldWord()) }
        },
        dismissButton = {
            TextButton(back::stay, Modifier.testTag("pod_screen_back_no")) { Text(stringResource(R.string.pod_screen_back_no), color = goldWord()) }
        },
        modifier = Modifier.countsAsTouch().testTag("pod_screen_back_question"),
    )
}

/** How often the full screen looks at whether it still holds the display on: a touch or a Pod that comes back holds it again within this. */
private const val HOLD_LOOK_MS = 1_000L

/** Whether the full screen holds the display on now ([PodAway.holdsScreen]), looked at again every [HOLD_LOOK_MS]. */
@Composable
private fun rememberPodScreenHold(noDashStopMinutes: Int): Boolean {
    val context = LocalContext.current.applicationContext
    val projection by ProjectionService.projection.collectAsStateWithLifecycle()
    val openedAt = remember { MonotonicClock.nowMs() }
    val holds by produceState(true, projection, noDashStopMinutes) {
        while (true) {
            value = PodAway.holdsScreen(projection, MonotonicClock.nowMs(), openedAt, PodRiderSigns.shared.look(context), noDashStopMinutes)
            delay(HOLD_LOOK_MS)
        }
    }
    return holds
}

/** The picture's surface: it shows the compositor's picture, is held lit while [holdsScreen], and every finger on it goes to Android Auto. [onSize] is told its size as it changes. */
@Composable
private fun PodSurface(modifier: Modifier, holdsScreen: Boolean, onSize: (Int, Int) -> Unit) {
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
        // Let go while the Pod has been gone for long with no sign of the rider, so the phone's own timeout turns the screen off.
        update = { it.keepScreenOn = holdsScreen },
        modifier = modifier.testTag("pod_screen_picture"),
    )
}

/** The picture's surface; it takes a click so a finger listener on it stays accessible (lint's ClickableViewAccessibility). */
private class PodPictureView(context: android.content.Context) : SurfaceView(context) {
    override fun performClick(): Boolean = super.performClick()
}

/** Edge to edge in a window of its own: the full width and height, the system's Back asked about and a touch outside never dismissing. */
private val PodDialogProperties = DialogProperties(
    dismissOnBackPress = true, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
)

private val ICON = 22.dp
private val TOUCH = 48.dp
private const val INK = 0xFFECE7DDL
