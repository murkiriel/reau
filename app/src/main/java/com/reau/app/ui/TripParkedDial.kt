package com.reau.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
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
import com.reau.app.ui.components.rememberAnimationsOn
import com.reau.app.ui.theme.LocalREauDark

/** The colours of the compass in one theme. */
private class DialInk(val face: Color, val ring: Color, val tick: Color, val needle: Color, val edge: Color)

/**
 * A compass of [size]: with an [arrow], in degrees clockwise from the top, it points at the bike; with none it is the dial alone. [arrow] is read where the needle is drawn, and the rest hears only of the quarter it
 * points into, so that a turning phone draws the needle again and nothing else. With [grows] the needle comes out of the middle. It is Ouro, with a dark edge in the light theme: gold is never drawn on Marfim by itself.
 */
@Composable
internal fun ParkedDial(arrow: () -> Float?, size: Dp, grows: Boolean = false) {
    val grown = remember { Animatable(if (grows) 0f else 1f) }
    LaunchedEffect(Unit) { grown.animateTo(1f, tween(GROW_MS)) }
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
        scale(this.size.width / GRID, Offset.Zero) { dial(ink, now(), grown.value) }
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
 * The dial of [size] with no needle while the place of the phone is looked for: a light goes round it, with a tail that fades, as on a radar (the owner's choice of 31/12/2026). With Android's animations off it
 * stands still. The angle is read where it is drawn, so that going round draws and recomposes nothing. It is a drawing alone: it has no words.
 */
@Composable
internal fun ParkedSeekingDial(size: Dp) {
    val ink = dialInk()
    val light = MaterialTheme.colorScheme.primary
    val turn = if (rememberAnimationsOn()) {
        rememberInfiniteTransition(label = "parked")
            .animateFloat(0f, FULL_TURN, infiniteRepeatable(tween(SWEEP_MS, easing = LinearEasing), RepeatMode.Restart), label = "parked")
    } else {
        null
    }
    // A layer of its own: each frame draws this again and not the screen around it. So does the bike close by.
    Canvas(Modifier.size(size).testTag("parked_seeking").graphicsLayer()) {
        scale(this.size.width / GRID, Offset.Zero) {
            dial(ink, null) {
                val centre = Offset(GRID / 2, GRID / 2)
                // The sweep begins at three o'clock: the head of the light is at the end of it, and is turned to where the angle says.
                val tail = Brush.sweepGradient(1f - TAIL_TURN to light.copy(alpha = 0f), 1f to light.copy(alpha = HEAD), center = centre)
                rotate(turn?.value ?: STILL_ARROW, centre) { drawCircle(tail, RADIUS - RING / 2, centre) }
            }
        }
    }
}

/**
 * The bike close by, of [size]: there is no way to point at, so its drawing in a disc of Ouro with two waves that leave it slowly and fade ([nearWave], asked for by the owner on 31/12/2026). With Android's
 * animations off the two stand still. The step is read where they are drawn, so that they recompose nothing. It is a drawing alone, as the still compass: the line says it. In the light theme the waves are Ouro
 * suave: a thin line of gold is not drawn on Marfim.
 */
@Composable
internal fun ParkedNearMark(size: Dp) {
    val colors = MaterialTheme.colorScheme
    val wave = if (LocalREauDark.current) colors.primary else colors.secondary
    val disc = colors.primary
    val step = if (rememberAnimationsOn()) {
        rememberInfiniteTransition(label = "near")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(WAVE_MS, easing = LinearEasing), RepeatMode.Restart), label = "near")
    } else {
        null
    }
    Box(Modifier.size(size).testTag("parked_near"), Alignment.Center) {
        Canvas(Modifier.matchParentSize().graphicsLayer()) {
            scale(this.size.width / GRID, Offset.Zero) {
                val centre = Offset(GRID / 2, GRID / 2)
                for (second in listOf(false, true)) {
                    val (radius, strength) = nearWave(step?.value, second)
                    drawCircle(wave.copy(alpha = strength), radius, centre, style = Stroke(RING))
                }
                drawCircle(disc, DISC_RADIUS, centre)
            }
        }
        MsIcon(R.drawable.ic_ms_two_wheeler, size * BIKE, colors.onPrimary)
    }
}

/**
 * The radius and the strength of one of the two waves of the bike close by at [step] of the way (0 to 1): it comes out from under the disc and fades until it is gone at the rim, and the [second] is half a way behind.
 * With no [step] they stand where the drawing was chosen with them.
 */
internal fun nearWave(step: Float?, second: Boolean): Pair<Float, Float> {
    if (step == null) return if (second) RADIUS to OUTER_WAVE else INNER_RADIUS to INNER_WAVE
    val way = (step + if (second) HALF else 0f) % 1f
    return DISC_RADIUS - RING + (RADIUS - DISC_RADIUS + RING) * way to 1f - way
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

private fun DrawScope.dial(ink: DialInk, arrow: Float?, grown: Float = 1f, under: DrawScope.() -> Unit = {}) {
    val centre = Offset(GRID / 2, GRID / 2)
    drawCircle(ink.face, RADIUS, centre)
    under()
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
        scale(grown, centre) {
            drawPath(needle, ink.needle)
            drawPath(needle, ink.edge, style = Stroke(RING, join = StrokeJoin.Round))
        }
    }
}

/** How long the light takes to go round, and the needle to come out. */
private const val SWEEP_MS = 1_800
private const val GROW_MS = 500

/** The tail of the light, as a share of the turn, and how strong its head is. */
private const val TAIL_TURN = 0.25f
private const val HEAD = 0.75f

/** Where the needle of the still compass stands, in degrees clockwise from the top. */
private const val STILL_ARROW = 35f
/** The height of the "?", as a share of the drawing's side. */
private const val MARK = 0.47f

/** How much of the neutral colour is in a needle that stands still. */
private const val DULL = 0.6f

/** How long a wave takes from the disc to the rim, and how far behind the second one is. */
private const val WAVE_MS = 2_800
private const val HALF = 0.5f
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
