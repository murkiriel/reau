package com.reau.app.ui.season

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.reau.app.R
import com.reau.app.data.RideDiagnostics
import com.reau.app.ui.CalmLoop
import com.reau.app.ui.nextFrameMs
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val DAY_LOOK_MS = 60_000L

/** The width of the bar's two icons at its end and their margin: the year's second half stays before them. */
private const val ICONS_DP = 104f

/** Where today's date comes from: the phone's, unless a test says another. */
internal val LocalToday = staticCompositionLocalOf<() -> LocalDate> { LocalDate::now }

/** The phone's date, looked at once a minute while the screen is shown and at each return to it, so that the dressing comes and goes at midnight. */
@Composable
internal fun rememberToday(today: () -> LocalDate = LocalToday.current): LocalDate {
    var day by remember { mutableStateOf(today()) }
    LifecycleResumeEffect(Unit) {
        day = today()
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) {
        while (true) {
            day = today()
            delay(DAY_LOOK_MS)
        }
    }
    return day
}

/** Where the name is in the bar, in pixels; the drawing waits for both. */
private data class NamePlace(val bar: Rect, val name: Rect, val baseline: Float)

/** What the bar's content gives back about its name: [name] goes on the name's own text. */
internal class SeasonAnchor {
    private var bar: LayoutCoordinates? = null
    private var text: LayoutCoordinates? = null
    private var place by mutableStateOf<NamePlace?>(null)

    val name: Modifier = Modifier.onGloballyPositioned {
        text = it
        measure()
    }

    fun onBar(at: LayoutCoordinates) {
        bar = at
        measure()
    }

    private fun measure() {
        val b = bar?.takeIf { it.isAttached } ?: return
        val n = text?.takeIf { it.isAttached } ?: return
        val box = b.localBoundingBoxOf(n, clipBounds = false)
        place = NamePlace(Rect(0f, 0f, b.size.width.toFloat(), b.size.height.toFloat()), box, box.top + n[FirstBaseline])
    }

    /** The bar in the scene's units, and how to draw them; null until the name has its place. */
    fun frame(nameUnits: Float, density: Density): SeasonFrame? = place?.takeIf { it.name.width > 0f }?.let { p ->
        val zoom = p.name.width / nameUnits
        fun x(px: Float) = SeasonStage.NAME_X + (px - p.name.left) / zoom
        val icons = p.bar.right - with(density) { ICONS_DP.dp.toPx() }
        SeasonFrame(
            SeasonStage(x(0f), x(p.bar.right), SeasonStage.BASE + (p.bar.bottom - p.baseline) / zoom, nameUnits, x(icons)),
            zoom, Offset(p.name.left - SeasonStage.NAME_X * zoom, p.baseline - SeasonStage.BASE * zoom),
        )
    }
}

internal class SeasonFrame(val stage: SeasonStage, private val zoom: Float, private val origin: Offset) {
    fun draw(scope: DrawScope, paint: (DrawScope) -> Unit) = with(scope) {
        withTransform({
            translate(origin.x, origin.y)
            scale(zoom, zoom, Offset.Zero)
        }) { paint(this) }
    }
}

/**
 * The main screen's bar dressed for [season]: [content] is the bar as it always is, with the anchor for its name, and the scene is drawn behind it and over it. The drawings take
 * no touch and say nothing to a screen reader. With [pace] STILL, one still moment is drawn and no frame is asked. A drawing that fails is given up for the run and never takes the
 * screen with it.
 */
@Composable
internal fun SeasonBar(season: Season, day: LocalDate, pace: SeasonPace, modifier: Modifier = Modifier, content: @Composable (SeasonAnchor) -> Unit) {
    val anchor = remember { SeasonAnchor() }
    val context = LocalContext.current
    val density = LocalDensity.current
    val glyphs = remember { runCatching { SeasonGlyphs(requireNotNull(ResourcesCompat.getFont(context, R.font.fraunces_600))) }.getOrNull() }
    val units = remember(glyphs) { glyphs?.nameWidth() ?: 0f }
    val frame = if (units > 0f) anchor.frame(units, density) else null
    var scene by remember { mutableStateOf<SeasonScene?>(null) }
    // The scene is a plain object the frames move: this number is what tells the two drawings to look at it again.
    var tick by remember { mutableLongStateOf(0L) }
    val giveUp: (Throwable) -> Unit = {
        scene = null
        RideDiagnostics.log("ui", "season drawing given up: ${it.javaClass.simpleName}")
    }
    val size = frame?.stage?.let { Triple(it.left, it.right, it.bottom) }
    val moving = pace != SeasonPace.STILL
    // The scene goes on when the pace changes: to begin the projection does not begin the drawing again.
    val rest by rememberUpdatedState(pace.restMs)
    LaunchedEffect(season, day, moving, size) {
        scene = null
        val stage = frame?.stage ?: return@LaunchedEffect
        val made = withContext(Dispatchers.Default) {
            runCatching { SeasonScene.of(season, stage, requireNotNull(glyphs), Season.newYear(day), moving) }
                .onFailure(giveUp).getOrNull()
        } ?: return@LaunchedEffect
        scene = made
        if (!moving) return@LaunchedEffect
        var last = nextFrameMs()
        // A drawing that was given up asks for no more frames.
        while (scene === made) {
            val now = CalmLoop.next(last, rest, ::nextFrameMs, { delay(it) })
            val moved = runCatching { made.goOn(now - last) }
            moved.exceptionOrNull()?.let { return@LaunchedEffect giveUp(it) }
            last = now
            tick = now
        }
    }
    Box(modifier.onGloballyPositioned(anchor::onBar).testTag("season_${season.name.lowercase()}")) {
        SeasonLayer({ tick }, { scene }, frame, giveUp, SeasonScene::behind)
        content(anchor)
        SeasonLayer({ tick }, { scene }, frame, giveUp, SeasonScene::front)
    }
}

/** One of the two drawings, over the whole bar and cut at its edges. [tick] is read in the drawing itself: a frame redraws it and recomposes nothing. */
@Composable
private fun BoxScope.SeasonLayer(
    tick: () -> Long, scene: () -> SeasonScene?, frame: SeasonFrame?, giveUp: (Throwable) -> Unit, draw: SeasonScene.(DrawScope) -> Unit,
) {
    Canvas(Modifier.matchParentSize()) {
        tick()
        val now = scene() ?: return@Canvas
        val place = frame ?: return@Canvas
        // Not cut at the top: where the status bar is part of the app's own background a light goes on under it, with no edge.
        runCatching { clipRect(top = -size.height) { place.draw(this) { now.draw(it) } } }.onFailure(giveUp)
    }
}
