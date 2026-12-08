@file:Suppress("TooManyFunctions") // a screen of many small composables, one for each group of controls

package com.reau.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.card.WallpaperEditing
import com.reau.app.card.WallpaperFit
import com.reau.app.card.WallpaperImaging
import com.reau.app.card.WallpaperParams
import com.reau.app.card.WallpaperPhoto
import com.reau.app.card.WallpaperPixels
import com.reau.app.card.WallpaperProblem
import com.reau.app.card.WallpaperSoftness
import com.reau.app.card.WallpaperStore
import com.reau.app.card.WallpaperTaps
import com.reau.app.card.WallpaperTransform
import com.reau.app.card.WallpaperWeight
import com.reau.app.ui.components.ActionsRow
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.Segment
import com.reau.app.ui.components.SegmentRow
import com.reau.app.ui.components.WallpaperMask
import com.reau.app.ui.theme.Marfim
import com.reau.app.ui.theme.OuroSuave
import com.reau.app.video.DashGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/** What the editor opens: the kept photo as a bitmap (null when it cannot be read) and the parameters saved with it. */
private class Loaded(val bitmap: Bitmap?, val photo: WallpaperPhoto?, val params: WallpaperParams)

private val ParamsSaver = Saver<WallpaperParams, String>(save = { it.serialized() }, restore = { WallpaperParams.parse(it) })

private const val WINDOW_PAD_DP = 12
private const val ZOOM_STEP = 1.15
private const val MOVE_STEP_PX = 10.0
private const val RESULT_DELAY_MS = 220L
private const val SLIDER_PERCENT = 100

/**
 * The wallpaper's editor, full screen: the kept photo moves under a window fixed at the dash's 526×300, the glass drawn with its exact circle ([WallpaperMask]: no maneuver ring, the dash is
 * never sent one in the wallpaper mode). One finger drags, two pinch, a double tap fits (the cover and the whole photo, back and forth); the limits never leave a hole on the glass
 * ([WallpaperTransform]). The shortcuts Whole, Height and Cover, the quarter turn, brightness, contrast and the "Sun" shortcut are in sight; the light blur ("Leveza") and the rest are under
 * "Mais ajustes", with the exact result the dash will get ([WallpaperPixels.render]) and its estimated weight. "Salvar" keeps the parameters and the frame, and sends it to the dash at once
 * when the wallpaper is on it ([WallpaperEditing]).
 */
@Composable
fun WallpaperEditorScreen(onClose: () -> Unit, onSaved: (live: Boolean) -> Unit) {
    val context = LocalContext.current
    val store = remember { WallpaperImaging.storeOf(context) }
    val loaded by produceState<Loaded?>(null, store) { value = withContext(Dispatchers.IO) { loadKept(store) } }
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            val ready = loaded
            val bitmap = ready?.bitmap
            val photo = ready?.photo
            val turn = remember { mutableStateOf<(() -> Unit)?>(null) }
            REauTopBar(stringResource(R.string.wallpaper_editor_title), onClose, titleTag = "wallpaper_editor_title", backTag = "wallpaper_editor_back") {
                if (bitmap != null && photo != null) {
                    IconButton({ turn.value?.invoke() }, Modifier.heightIn(min = 48.dp).testTag("wallpaper_turn")) {
                        MsIcon(R.drawable.ic_ms_rotate_right, 24.dp, LocalContentColor.current, description = stringResource(R.string.wallpaper_turn))
                    }
                }
            }
            when {
                ready == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.wallpaper_editor_loading)) }
                bitmap == null || photo == null -> Unreadable(onClose)
                else -> EditorBody(bitmap, photo, ready.params, onClose, onSaved) { turn.value = it }
            }
        }
    }
}

private fun loadKept(store: WallpaperStore): Loaded {
    // Off the main thread: decoding the kept photo and reading its pixels (the exact result is drawn from them) take a moment on a large photo.
    val bitmap = runCatching { BitmapFactory.decodeFile(store.originalFile.path) }.getOrNull()
    val photo = bitmap?.let { runCatching { WallpaperImaging.photoOf(it) }.getOrNull() }
    return Loaded(bitmap.takeIf { photo != null }, photo, store.params())
}

@Composable
private fun Unreadable(onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.wallpaper_editor_unreadable), modifier = Modifier.testTag("wallpaper_editor_unreadable"))
        ActionsRow(null, listOf(RowAction(stringResource(R.string.action_back), "wallpaper_editor_unreadable_back", null, onClick = onClose)))
    }
}

@Composable
private fun EditorBody(
    bitmap: Bitmap, photo: WallpaperPhoto, initial: WallpaperParams, onClose: () -> Unit, onSaved: (live: Boolean) -> Unit, registerTurn: (() -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var params by rememberSaveable(stateSaver = ParamsSaver) { mutableStateOf(initial) }
    val turnedSize = WallpaperTransform.turnedSize(bitmap.width, bitmap.height, params.turns)
    val pw = turnedSize.w
    val ph = turnedSize.h
    val shown = remember(bitmap) { bitmap.asImageBitmap() }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<WallpaperProblem?>(null) }
    var more by rememberSaveable { mutableStateOf(false) }
    // The top bar's turn button acts on the parameters kept here; the state it is handed through is written after the composition, not in it.
    SideEffect { registerTurn { params = WallpaperTransform.turned(params, bitmap.width, bitmap.height) } }
    val result = rememberResult(photo, params)
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().weight(1f).heightIn(min = 160.dp)) {
            PhotoWindow(shown, params, pw, ph) { params = it }
        }
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FitRow(params, pw, ph) { params = it }
            ZoomRow(params, pw, ph) { params = it }
            ToneRows(params) { params = it }
            result?.let { WeightLine(it.bytes) }
            MoreAdjustments(more, { more = it }, params, pw, ph, result?.image) { params = it }
            problem?.let {
                Text(
                    stringResource(WallpaperProblemText.of(it)), color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("wallpaper_editor_problem"),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RowCancel(onClose)
                Button(
                    {
                        saving = true
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) { WallpaperEditing.save(context, params) }
                            saving = false
                            when (outcome) {
                                is WallpaperEditing.Result.Saved -> onSaved(outcome.live)
                                is WallpaperEditing.Result.Failed -> problem = outcome.problem
                            }
                        }
                    },
                    Modifier.weight(1f).heightIn(min = 48.dp).testTag("wallpaper_editor_save"),
                    enabled = !saving,
                ) { Text(stringResource(if (saving) R.string.wallpaper_saving else R.string.wallpaper_save)) }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.RowCancel(onClose: () -> Unit) {
    androidx.compose.material3.OutlinedButton(onClose, Modifier.weight(1f).heightIn(min = 48.dp).testTag("wallpaper_editor_cancel")) {
        Text(stringResource(R.string.action_cancel))
    }
}

/** What the editor shows of the exact result: the weight estimate and the frame as a picture. */
private class Result(val bytes: Int, val image: ImageBitmap)

/** The exact frame and its weight for [params], drawn (and made a picture of) off the main thread a moment after the last change, not while the photo is being moved. */
@Composable
private fun rememberResult(photo: WallpaperPhoto, params: WallpaperParams): Result? {
    val result by produceState<Result?>(null, photo, params) {
        delay(RESULT_DELAY_MS)
        // A failure (memory, on a large photo) leaves the last result as it was: it is a preview, the save has its own answer.
        value = withContext(Dispatchers.Default) {
            runCatching {
                val rendered = WallpaperPixels.render(photo, params)
                Result(rendered.bytes, WallpaperImaging.bitmapOf(rendered.frame).asImageBitmap())
            }.getOrNull()
        } ?: value
    }
    return result
}

/**
 * The picture under its window and the mask over it, and the gestures. The window is as large as the area allows; every number of the photo's place is the frame's pixels, which the
 * screen draws at [k] each.
 */
@Composable
private fun PhotoWindow(image: ImageBitmap, params: WallpaperParams, pw: Int, ph: Int, onParams: (WallpaperParams) -> Unit) {
    var area by remember { mutableStateOf(IntSize.Zero) }
    val pad = with(androidx.compose.ui.platform.LocalDensity.current) { WINDOW_PAD_DP.dp.toPx() }
    val k = if (area == IntSize.Zero) 1f else min((area.width - 2 * pad) / DashGlass.FRAME_W, (area.height - 2 * pad) / DashGlass.FRAME_H).coerceAtLeast(0.1f)
    val window = Rect(
        Offset((area.width - DashGlass.FRAME_W * k) / 2, (area.height - DashGlass.FRAME_H * k) / 2),
        Size(DashGlass.FRAME_W * k, DashGlass.FRAME_H * k),
    )
    var dragging by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val slop = LocalViewConfiguration.current.touchSlop
    val current = rememberUpdatedState(Triple(params, pw to ph, window))
    val taps = remember { WallpaperTaps() }
    val gestures = GestureEnv(current, taps, slop, onParams, { dragging = it }) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    val description = stringResource(R.string.wallpaper_editor_canvas)
    val tone = WallpaperPixels.liveTone(params.brightness, params.contrast)?.let { ColorFilter.colorMatrix(ColorMatrix(it)) }
    Box(
        Modifier.fillMaxSize().clipToBounds().background(Color.Black).onSizeChanged { area = it }
            .semantics { contentDescription = description }.testTag("wallpaper_editor_canvas")
            .pointerInput(slop) { awaitEachGesture { editGesture(gestures) } },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val at = WallpaperTransform.placement(params, pw, ph)
            // The kept photo is drawn turned by the canvas, about the middle of its place: no second bitmap is made for a turn.
            val middle = Offset((window.left + (at.left + at.width / 2) * k).toFloat(), (window.top + (at.top + at.height / 2) * k).toFloat())
            val sideways = Math.floorMod(params.turns, 2) == 1
            val drawnW = ((if (sideways) at.height else at.width) * k).roundToInt().coerceAtLeast(1)
            val drawnH = ((if (sideways) at.width else at.height) * k).roundToInt().coerceAtLeast(1)
            withTransform({ rotate(90f * Math.floorMod(params.turns, WallpaperParams.TURNS), middle) }) {
                drawImage(
                    image,
                    dstOffset = IntOffset((middle.x - drawnW / 2f).roundToInt(), (middle.y - drawnH / 2f).roundToInt()),
                    dstSize = IntSize(drawnW, drawnH),
                    filterQuality = FilterQuality.Medium,
                    colorFilter = tone,
                )
            }
        }
        WallpaperMask(window, Modifier.fillMaxSize())
        if (dragging) Guides(window, params, pw, ph)
    }
}

private val Offset.finite: Boolean get() = x.isFinite() && y.isFinite()

/** What a gesture on the picture needs: the parameters, the photo's size and the window as they are now, the taps' memory, the touch slop and the three things it does (move the photo, show the guides, buzz). */
private class GestureEnv(
    val current: State<Triple<WallpaperParams, Pair<Int, Int>, Rect>>,
    val taps: WallpaperTaps,
    val slop: Float,
    val onParams: (WallpaperParams) -> Unit,
    val dragging: (Boolean) -> Unit,
    val buzz: () -> Unit,
) {
    /** One event of the touch, [moved] being how far it has gone in all: past the slop, or with two fingers, it moves the photo (and is consumed); true when the parameters changed. */
    fun step(event: PointerEvent, moved: Float): Boolean {
        if (event.changes.size <= 1 && moved <= slop) return false
        // Only past the slop (or with two fingers) is it a drag: the guides do not come on for a tap.
        dragging(true)
        val changed = move(event)
        event.changes.forEach { if (it.positionChanged()) it.consume() }
        return changed
    }

    /** A pinch and a drag in [event] applied to the parameters; true when something changed. */
    private fun move(event: PointerEvent): Boolean {
        val zoom = event.calculateZoom()
        val pan = event.calculatePan()
        val centroid = event.calculateCentroid()
        val (now, size, win) = current.value
        val k = win.width / DashGlass.FRAME_W.toDouble()
        var next = now
        if (centroid.finite && zoom != 1f) {
            next = WallpaperTransform.zoomedAround(next, size.first, size.second, zoom.toDouble(), (centroid.x - win.left) / k, (centroid.y - win.top) / k)
        }
        if (pan != Offset.Zero) next = WallpaperTransform.pannedBy(next, size.first, size.second, pan.x / k, pan.y / k)
        if (next == now) return false
        onParams(next)
        return true
    }

    /** The touch ended: after a pinch or a drag the magnet takes the photo to what it is near; a tap is the first or the second of a double tap, which fits. */
    fun ended(edited: Boolean, multi: Boolean, down: PointerInputChange, up: PointerInputChange?, moved: Float) {
        val (now, size, _) = current.value
        when {
            edited -> {
                taps.broken()
                val snap = WallpaperTransform.snapped(now, size.first, size.second)
                if (snap.params != now.sanitized()) {
                    onParams(snap.params)
                    buzz()
                }
            }
            // Two fingers that did not move are no tap: they would be the first of a double tap.
            multi -> taps.broken()
            up != null && WallpaperTaps.isTap(up.uptimeMillis - down.uptimeMillis, moved, slop) -> {
                if (taps.tapped(up.uptimeMillis, up.position.x, up.position.y)) {
                    onParams(WallpaperTransform.doubleTapped(now, size.first, size.second))
                    buzz()
                }
            }
            else -> taps.broken()
        }
    }
}

private suspend fun AwaitPointerEventScope.editGesture(env: GestureEnv) {
    val down = awaitFirstDown(requireUnconsumed = false)
    var moved = 0f
    var edited = false
    var multi = false
    var last: PointerEvent
    do {
        last = awaitPointerEvent()
        moved += last.calculatePan().getDistance()
        multi = multi || last.changes.size > 1
        edited = env.step(last, moved) || edited
    } while (last.changes.any { it.pressed })
    env.dragging(false)
    env.ended(edited, multi, down, last.changes.firstOrNull(), moved)
}

/** The centre lines of the window while the photo is being moved; gold on the axis where the magnet would take the photo's middle to the window's. */
@Composable
private fun Guides(window: Rect, params: WallpaperParams, pw: Int, ph: Int) {
    val snap = WallpaperTransform.snapped(params, pw, ph)
    Canvas(Modifier.fillMaxSize()) {
        val stroke = 1.dp.toPx()
        val cx = window.center.x
        val cy = window.center.y
        drawLine(if (snap.centredX) OuroSuave else Marfim.copy(alpha = 0.35f), Offset(cx, window.top), Offset(cx, window.bottom), stroke)
        drawLine(if (snap.centredY) OuroSuave else Marfim.copy(alpha = 0.35f), Offset(window.left, cy), Offset(window.right, cy), stroke)
    }
}

@Composable
private fun FitRow(params: WallpaperParams, pw: Int, ph: Int, onParams: (WallpaperParams) -> Unit) {
    // One segment only, even where the height is the whole photo or the cover (the first that fits).
    val highlighted = WallpaperTransform.highlighted(params, pw, ph)
    SegmentRow {
        for ((fit, label, tag) in listOf(
            Triple(WallpaperFit.WHOLE, R.string.wallpaper_fit_whole, "wallpaper_fit_whole"),
            Triple(WallpaperFit.HEIGHT, R.string.wallpaper_fit_height, "wallpaper_fit_height"),
            Triple(WallpaperFit.COVER, R.string.wallpaper_fit_cover, "wallpaper_fit_cover"),
        )) {
            val chosen = fit == highlighted
            Segment(stringResource(label), chosen, tag, Modifier) { onParams(WallpaperTransform.fitted(params, fit, pw, ph)) }
        }
    }
}

@Composable
private fun ZoomRow(params: WallpaperParams, pw: Int, ph: Int, onParams: (WallpaperParams) -> Unit) {
    val centreX = DashGlass.FRAME_W / 2.0
    val centreY = DashGlass.FRAME_H / 2.0
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            { onParams(WallpaperTransform.zoomedAround(params, pw, ph, 1 / ZOOM_STEP, centreX, centreY)) },
            Modifier.heightIn(min = 48.dp).testTag("wallpaper_zoom_out"),
        ) {
            MsIcon(R.drawable.ic_ms_remove, 24.dp, MaterialTheme.colorScheme.onSurface, description = stringResource(R.string.wallpaper_zoom_out))
        }
        IconButton(
            { onParams(WallpaperTransform.zoomedAround(params, pw, ph, ZOOM_STEP, centreX, centreY)) },
            Modifier.heightIn(min = 48.dp).testTag("wallpaper_zoom_in"),
        ) {
            MsIcon(R.drawable.ic_ms_add, 24.dp, MaterialTheme.colorScheme.onSurface, description = stringResource(R.string.wallpaper_zoom_in))
        }
        androidx.compose.material3.TextButton(
            { onParams(params.copy(cx = WallpaperParams.CENTRE, cy = WallpaperParams.CENTRE).let { WallpaperTransform.clamp(it, pw, ph) }) },
            Modifier.heightIn(min = 48.dp).testTag("wallpaper_center"),
        ) { Text(stringResource(R.string.wallpaper_center)) }
    }
}

@Composable
private fun ToneRows(params: WallpaperParams, onParams: (WallpaperParams) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            ToneSlider(R.string.wallpaper_brightness, params.brightness, "wallpaper_brightness") { onParams(params.copy(brightness = it).sanitized()) }
            ToneSlider(R.string.wallpaper_contrast, params.contrast, "wallpaper_contrast") { onParams(params.copy(contrast = it).sanitized()) }
        }
        SegmentRow(Modifier.fillMaxWidth(0.3f)) {
            Segment(stringResource(R.string.wallpaper_sun), params.sunOn, "wallpaper_sun", Modifier) { onParams(params.withSun(!params.sunOn)) }
        }
    }
}

@Composable
private fun ToneSlider(label: Int, value: Double, tag: String, onChange: (Double) -> Unit) {
    val name = stringResource(label)
    val percent = (value * SLIDER_PERCENT).roundToInt()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(0.38f), style = MaterialTheme.typography.bodyMedium)
        Slider(
            value.toFloat(), { onChange(it.toDouble()) }, Modifier.weight(0.62f).heightIn(min = 48.dp).semantics {
                contentDescription = name
                stateDescription = "$percent%"
            }.testTag(tag),
            valueRange = -1f..1f,
        )
    }
}

@Composable
private fun WeightLine(bytes: Int) {
    val level = stringResource(
        when (WallpaperWeight.of(bytes)) {
            WallpaperWeight.LIGHT -> R.string.wallpaper_weight_light
            WallpaperWeight.MEDIUM -> R.string.wallpaper_weight_medium
            WallpaperWeight.HEAVY -> R.string.wallpaper_weight_heavy
        },
    )
    Text(
        stringResource(R.string.wallpaper_weight, level, (bytes + 500) / 1000),
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("wallpaper_weight"),
    )
    // Over the video's own cap a keyframe is held back: said, so the rider raises the lightness or chooses a simpler picture.
    if (WallpaperWeight.overCap(bytes)) {
        Text(
            stringResource(R.string.wallpaper_weight_over_cap), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("wallpaper_weight_over_cap"),
        )
    }
}

@Composable
private fun MoreAdjustments(
    open: Boolean, onOpen: (Boolean) -> Unit, params: WallpaperParams, pw: Int, ph: Int, image: ImageBitmap?, onParams: (WallpaperParams) -> Unit,
) {
    androidx.compose.material3.TextButton({ onOpen(!open) }, Modifier.heightIn(min = 48.dp).testTag("wallpaper_more")) {
        MsIcon(if (open) R.drawable.ic_ms_expand_less else R.drawable.ic_ms_expand_more, 20.dp, MaterialTheme.colorScheme.onSurface)
        Text(stringResource(if (open) R.string.wallpaper_less else R.string.wallpaper_more), modifier = Modifier.padding(start = 6.dp))
    }
    if (!open) return
    Text(stringResource(R.string.wallpaper_softness), style = MaterialTheme.typography.titleSmall)
    SegmentRow {
        for ((softness, label) in listOf(
            WallpaperSoftness.AUTO to R.string.wallpaper_soft_auto,
            WallpaperSoftness.OFF to R.string.wallpaper_soft_off,
            WallpaperSoftness.LIGHT to R.string.wallpaper_soft_light,
            WallpaperSoftness.MEDIUM to R.string.wallpaper_soft_medium,
            WallpaperSoftness.STRONG to R.string.wallpaper_soft_strong,
        )) {
            val tag = "wallpaper_soft_${softness.name.lowercase()}"
            Segment(stringResource(label), params.softness == softness, tag, Modifier) { onParams(params.copy(softness = softness)) }
        }
    }
    Text(stringResource(R.string.wallpaper_softness_help), style = MaterialTheme.typography.bodySmall)
    MoveRow(params, pw, ph, onParams)
    image?.let {
        Text(stringResource(R.string.wallpaper_result), style = MaterialTheme.typography.titleSmall)
        Image(
            it, stringResource(R.string.wallpaper_result),
            Modifier.fillMaxWidth().aspectRatio(DashGlass.FRAME_W.toFloat() / DashGlass.FRAME_H).testTag("wallpaper_result"),
        )
    }
    androidx.compose.material3.TextButton(
        { onParams(WallpaperParams.DEFAULT.copy(turns = params.turns)) },
        Modifier.heightIn(min = 48.dp).testTag("wallpaper_reset"),
    ) {
        Text(stringResource(R.string.wallpaper_reset))
    }
}

@Composable
private fun MoveRow(params: WallpaperParams, pw: Int, ph: Int, onParams: (WallpaperParams) -> Unit) {
    val move = { dx: Double, dy: Double -> onParams(WallpaperTransform.pannedBy(params, pw, ph, dx, dy)) }
    val ink = MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        IconButton({ move(-MOVE_STEP_PX, 0.0) }, Modifier.heightIn(min = 48.dp).testTag("wallpaper_move_left")) {
            MsIcon(R.drawable.ic_ms_keyboard_arrow_left, 24.dp, ink, description = stringResource(R.string.wallpaper_move_left))
        }
        IconButton({ move(0.0, -MOVE_STEP_PX) }, Modifier.heightIn(min = 48.dp).testTag("wallpaper_move_up")) {
            MsIcon(R.drawable.ic_ms_keyboard_arrow_up, 24.dp, ink, description = stringResource(R.string.wallpaper_move_up))
        }
        IconButton({ move(0.0, MOVE_STEP_PX) }, Modifier.heightIn(min = 48.dp).testTag("wallpaper_move_down")) {
            MsIcon(R.drawable.ic_ms_keyboard_arrow_down, 24.dp, ink, description = stringResource(R.string.wallpaper_move_down))
        }
        IconButton({ move(MOVE_STEP_PX, 0.0) }, Modifier.heightIn(min = 48.dp).testTag("wallpaper_move_right")) {
            MsIcon(R.drawable.ic_ms_keyboard_arrow_right, 24.dp, ink, description = stringResource(R.string.wallpaper_move_right))
        }
    }
}
