package com.reau.app.ui

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.theme.Grafite
import com.reau.app.video.PhonePreview
import com.reau.app.video.PodOrientation
import com.reau.app.video.PodVideoNow
import com.reau.app.video.PodVideoPlan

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
    PodWindowWhile(orientation)
    DisposableEffect(Unit) {
        onDispose {
            // A finger that was down when the screen went is taken back at once, and the preview is switched off (the decoder is not touched).
            PhonePreview.fingers(PodTouch(PodTouch.Action.CANCEL, 0, emptyList()))
            PhonePreview.hide()
        }
    }
    var surface by remember { mutableStateOf(0 to 0) }
    // The picture's area is the window less the bar's own thickness, whatever the system's bars do (they lie over it when they show), so the surface is always the area the margin was made for.
    PodAreaWatch(surface)
    // A window of its own, edge to edge and immersive: nothing of the activity's window (its insets, its decor, its bars) is touched, so there is nothing to give back when it closes. The system's Back
    // asks "Back to REau?" ([PodScreenBack]); the window is taken away only when the composition leaves it.
    Dialog(onDismissRequest = back::systemBack, properties = PodDialogProperties) {
        PodDialogWindow()
        AppTheme {
            Box(Modifier.fillMaxSize().background(Color.Black).countsAsTouch().testTag("pod_screen")) {
                val view = LocalView.current
                val barDp = with(LocalDensity.current) { (plan?.barPx ?: 0).toDp() }.coerceAtLeast(PodVideoPlan.BAR_DP.dp)
                val pads = rememberBarPads(WindowInsets.systemBars)
                // The bar is where the position asked puts it until the display's rotation has stood still on another one (a maker may have ignored the position); the picture's view stays where it is in
                // the tree, whatever the edge, so a change of side only moves the room left for the bar and never makes a new surface.
                val edge = rememberBarEdge(orientation, view)
                BarLayout(
                    edge, barDp, pads,
                    bar = { modifier -> PodBar(modifier, edge, pads, back) },
                    picture = { modifier -> PodSurface(modifier) { w, h -> surface = w to h } },
                )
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
 * The room the picture leaves: the bar's own [thickness] at the bar's edge and nothing at the others. It never reads the system's bars: in the immersive mode they come and go (the navigation bar is
 * there for an instant when the window opens), and a picture that follows them changes the size of its surface, which the system does not always take the crop back from (a strip of background was left
 * under the picture on a phone).
 */
internal fun pictureGap(edge: PodOrientation.BarEdge, thickness: Dp): PaddingValues = PaddingValues(
    start = if (edge == PodOrientation.BarEdge.LEFT) thickness else 0.dp, end = if (edge == PodOrientation.BarEdge.RIGHT) thickness else 0.dp,
    top = if (edge == PodOrientation.BarEdge.TOP) thickness else 0.dp, bottom = if (edge == PodOrientation.BarEdge.BOTTOM) thickness else 0.dp,
)

/** The box of the bar: its [thickness] and, where a system bar shows ([pads]), as much more as that bar is, so the buttons (which keep out from under it) have their thickness. */
internal fun barRoom(edge: PodOrientation.BarEdge, thickness: Dp, pads: BarPads): Dp = thickness + pads.at(edge)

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
    if (edge.vertical) {
        val inner = PaddingValues(
            start = if (edge == PodOrientation.BarEdge.LEFT) pads.left else 0.dp, end = if (edge == PodOrientation.BarEdge.RIGHT) pads.right else 0.dp,
            top = pads.top, bottom = pads.bottom,
        )
        Column(
            modifier.background(Grafite).padding(inner).testTag("pod_screen_bar"),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween,
        ) { arrow(); question() }
    } else {
        val inner = PaddingValues(
            start = pads.left, end = pads.right,
            top = if (edge == PodOrientation.BarEdge.TOP) pads.top else 0.dp, bottom = if (edge == PodOrientation.BarEdge.BOTTOM) pads.bottom else 0.dp,
        )
        Row(
            modifier.background(Grafite).padding(inner).testTag("pod_screen_bar"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
        ) { arrow(); question() }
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

/** Edge to edge in a window of its own: the full width and height, the system's Back asked about and a touch outside never dismissing. */
private val PodDialogProperties = DialogProperties(
    dismissOnBackPress = true, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
)

private val ICON = 22.dp
private val TOUCH = 48.dp
private const val INK = 0xFFECE7DDL
