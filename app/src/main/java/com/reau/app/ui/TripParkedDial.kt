package com.reau.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.reau.app.R
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.theme.LocalREauDark

/** The colours of the compass in one theme. */
private class DialInk(val face: Color, val ring: Color, val tick: Color, val needle: Color, val edge: Color)

/**
 * A compass of [size]: with an [arrow], in degrees clockwise from the top, it points at the bike; with none it is the dial alone. [arrow] is read where the needle is drawn, and the rest hears only of the quarter it
 * points into, so that a turning phone draws the needle again and nothing else. The needle is Ouro, with a dark edge in the light theme: gold is never drawn on Marfim by itself.
 */
@Composable
internal fun ParkedDial(arrow: () -> Float?, size: Dp) {
    val ink = dialInk()
    val now by rememberUpdatedState(arrow)
    val side by remember { derivedStateOf { now()?.let(TripParkedLook::side) } }
    val said = stringResource(
        when (side) {
            ParkedSide.AHEAD -> R.string.parked_compass_ahead
            ParkedSide.RIGHT -> R.string.parked_compass_right
            ParkedSide.BEHIND -> R.string.parked_compass_behind
            ParkedSide.LEFT -> R.string.parked_compass_left
            null -> R.string.parked_compass_none
        },
    )
    Canvas(Modifier.size(size).testTag(if (side == null) "parked_dial" else "parked_arrow").semantics { contentDescription = said }) {
        // The drawing is made on a square of GRID, as the prototype was.
        scale(this.size.width / GRID, Offset.Zero) { dial(ink, now()) }
    }
}

/**
 * The same compass of [size] as a drawing alone: its needle stands at [STILL_ARROW], in a dull neutral colour, and follows nothing. It says no direction, to the eye or to who listens to the screen: it has no
 * words.
 */
@Composable
internal fun ParkedStillDial(size: Dp) {
    val ink = dialInk(pointing = false)
    Canvas(Modifier.size(size).testTag("parked_dial")) {
        scale(this.size.width / GRID, Offset.Zero) { dial(ink, STILL_ARROW) }
    }
}

/**
 * The bike close by, of [size]: there is no way to point at, so its drawing in a disc of Ouro with two waves round it, standing still. It is a drawing alone, as the still compass: the line says it. In the light
 * theme the waves are Ouro suave: a thin line of gold is not drawn on Marfim.
 */
@Composable
internal fun ParkedNearMark(size: Dp) {
    val colors = MaterialTheme.colorScheme
    val wave = if (LocalREauDark.current) colors.primary else colors.secondary
    val disc = colors.primary
    Box(Modifier.size(size).testTag("parked_near"), Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            scale(this.size.width / GRID, Offset.Zero) {
                val centre = Offset(GRID / 2, GRID / 2)
                drawCircle(wave.copy(alpha = OUTER_WAVE), RADIUS, centre, style = Stroke(RING))
                drawCircle(wave.copy(alpha = INNER_WAVE), INNER_RADIUS, centre, style = Stroke(RING))
                drawCircle(disc, DISC_RADIUS, centre)
            }
        }
        MsIcon(R.drawable.ic_ms_two_wheeler, size * BIKE, colors.onPrimary)
    }
}

/**
 * The compass of [size] that is not to be trusted: the dial with a "?" in place of the needle. It is a drawing alone: the line says what to do about it.
 */
@Composable
internal fun ParkedUnsureDial(size: Dp) {
    val ink = dialInk()
    // Of the drawing, not of the letters: it does not grow with the size of the text.
    val letter = with(LocalDensity.current) { (size * MARK).toSp() }
    Box(Modifier.size(size).testTag("parked_unsure"), Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            scale(this.size.width / GRID, Offset.Zero) { dial(ink, null) }
        }
        val style = MaterialTheme.typography.titleMedium.copy(fontSize = letter, lineHeight = letter)
        Text("?", Modifier.clearAndSetSemantics {}, MaterialTheme.colorScheme.onSurface, style = style)
    }
}

/** The fill and the edge of the needle: Ouro ([gold], with its [edge]) only for one that is [pointing]; one that stands still is a dull [neutral] on the [face], so that it is not read as a way. */
internal fun parkedNeedle(pointing: Boolean, face: Color, gold: Color, edge: Color, neutral: Color): Pair<Color, Color> =
    if (pointing) gold to edge else lerp(face, neutral, DULL).let { it to it }

@Composable
private fun dialInk(pointing: Boolean = true): DialInk {
    val colors = MaterialTheme.colorScheme
    val dark = LocalREauDark.current
    val face = if (dark) colors.background else lerp(colors.surfaceContainer, Color.White, LIGHTER)
    val (needle, edge) = parkedNeedle(pointing, face, colors.primary, if (dark) colors.primary else colors.onSurface, colors.onSurfaceVariant)
    return DialInk(face = face, ring = colors.secondary, tick = colors.secondary.copy(alpha = TICKS), needle = needle, edge = edge)
}

private fun DrawScope.dial(ink: DialInk, arrow: Float?) {
    val centre = Offset(GRID / 2, GRID / 2)
    drawCircle(ink.face, RADIUS, centre)
    drawCircle(ink.ring, RADIUS, centre, style = Stroke(RING))
    for (hour in 0 until TICK_COUNT) {
        val major = hour % QUARTER_TICKS == 0
        rotate(hour * FULL_TURN / TICK_COUNT, centre) {
            drawLine(ink.tick, Offset(centre.x, TICK_TOP), Offset(centre.x, if (major) MAJOR_END else MINOR_END), if (major) MAJOR else MINOR, StrokeCap.Round)
        }
    }
    if (arrow == null) return
    val needle = Path().apply {
        moveTo(centre.x, TIP)
        lineTo(centre.x + WING, TAIL)
        lineTo(centre.x, NOTCH)
        lineTo(centre.x - WING, TAIL)
        close()
    }
    rotate(arrow, centre) {
        drawPath(needle, ink.needle)
        drawPath(needle, ink.edge, style = Stroke(RING, join = StrokeJoin.Round))
    }
}

/** Where the needle of the still compass stands, in degrees clockwise from the top. */
private const val STILL_ARROW = 35f
/** The height of the "?", as a share of the drawing's side. */
private const val MARK = 0.47f

/** How much of the neutral colour is in a needle that stands still. */
private const val DULL = 0.6f
private const val OUTER_WAVE = 0.45f
private const val INNER_WAVE = 0.75f
private const val INNER_RADIUS = 84f
private const val DISC_RADIUS = 60f

/** The side of the bike's icon, as a share of the drawing's. */
private const val BIKE = 0.39f
private const val LIGHTER = 0.6f
private const val TICKS = 0.75f
private const val FULL_TURN = 360f
private const val GRID = 230f
private const val RADIUS = 108f
private const val RING = 6f
private const val TICK_COUNT = 12
private const val QUARTER_TICKS = 3
private const val TICK_TOP = 17f
private const val MAJOR_END = 36f
private const val MINOR_END = 28f
private const val MAJOR = 6f
private const val MINOR = 4f
private const val TIP = 42f
private const val TAIL = 162f
private const val NOTCH = 136f
private const val WING = 45f
