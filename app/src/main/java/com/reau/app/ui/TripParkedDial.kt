package com.reau.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.reau.app.R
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
 * The same compass of [size] as a drawing alone: its needle stands at [STILL_ARROW] and follows nothing. It says no direction, to the eye or to who listens to the screen: it has no words.
 */
@Composable
internal fun ParkedStillDial(size: Dp) {
    val ink = dialInk()
    Canvas(Modifier.size(size).testTag("parked_dial")) {
        scale(this.size.width / GRID, Offset.Zero) { dial(ink, STILL_ARROW) }
    }
}

@Composable
private fun dialInk(): DialInk {
    val colors = MaterialTheme.colorScheme
    val dark = LocalREauDark.current
    return DialInk(
        face = if (dark) colors.background else lerp(colors.surfaceContainer, Color.White, LIGHTER),
        ring = colors.secondary,
        tick = colors.secondary.copy(alpha = TICKS),
        needle = colors.primary,
        edge = if (dark) colors.primary else colors.onSurface,
    )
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
