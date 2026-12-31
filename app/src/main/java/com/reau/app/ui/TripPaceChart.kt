package com.reau.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.trips.TripPace
import com.reau.app.ui.components.hairline

/** The speeds of the chart: the lines of their scale, at its left, and the numbers on them. */
internal class TripSpeedScale(val axis: TripAxis, val words: TripPaceWords)

/** The altitudes of the chart, whose numbers are at its right. */
internal class TripRiseScale(val axis: TripRiseAxis, val words: TripPaceWords)

/**
 * The speed and the altitude along the whole trip in one chart: the average speed in each piece of the time as a line, over a shade of Ouro up to the moment that the replay shows, and the altitude as an area behind
 * it. A scale that has nothing to say is not there (null). A stop is at zero; where the GPS saw nothing there is no line, only the dashes that the drawing has there too. The upright line is the moment, and a finger
 * moves it. A screen reader hears [said] alone, and has the bar.
 */
@Composable
internal fun TripPaceChart(ride: TripRide, speed: TripSpeedScale?, rise: TripRiseScale?, said: String, player: TripPlayer) {
    val ink = tripInk()
    val rule = hairline(RULE, RULE_LIGHT)
    val words = speed?.words ?: rise?.words ?: return
    val density = LocalDensity.current
    fun room(of: TripPaceWords?) = of?.let { with(density) { it.numbersWide.toDp() } + PAD } ?: BARE
    val left = room(speed?.words)
    val right = room(rise?.words)
    // The trip being recorded is read again every ten seconds, with a finger on it or not: the finger goes on with the new reading.
    val latest by rememberUpdatedState(ride)
    val moved = Modifier.testTag("trip_pace").clearAndSetSemantics { contentDescription = said }.movedOver({ latest }, left, right, player)
    Spacer(
        moved.fillMaxWidth().height(chartHigh(words)).drawWithCache {
            val area = PaceArea.of(size.width, size.height, left.toPx(), right.toPx(), words.high)
            val speeds = speed?.let { scale ->
                TripPace.runs(ride.pace).map { run -> ChartBand(run, ride.pace.size, area) { i -> (ride.pace[i]!!.mean / scale.axis.cms).toFloat() } }
            }.orEmpty()
            val rises = rise?.let { scale ->
                TripPace.runs(ride.rise).map { run -> ChartBand(run, ride.rise.size, area) { i -> scale.axis.level(ride.rise[i]!!.mean) } }
            }.orEmpty()
            val frame = ChartFrame(area, speeds, rises, speed, rise)
            onDrawBehind { frame.run { draw(ride, player.scene(ride.replay), ink, rule) } }
        },
    )
}

/** What each of the two is, over the chart; only of what it has. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TripChartLegend(speed: String?, rise: String?) {
    val ink = tripInk()
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(4.dp)) {
        if (speed != null) {
            LegendItem(speed) { drawLine(ink.mark, Offset(0f, center.y), Offset(size.width, center.y), LINE.toPx() * 2, StrokeCap.Round) }
        }
        if (rise != null) LegendItem(rise) { drawRect(ink.path, alpha = RISE_SAMPLE) }
    }
}

@Composable
private fun LegendItem(text: String, mark: DrawScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(16.dp, 10.dp), mark)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A tap, or a finger going sideways, takes the replay to the moment under it; [left] and [right] are the room of the scales at the sides. */
internal fun Modifier.movedOver(ride: () -> TripRide, left: Dp, right: Dp, player: TripPlayer): Modifier {
    fun PointerInputScope.momentAt(x: Float) = ride().momentOf(((x - left.toPx()) / (size.width - left.toPx() - right.toPx())).coerceIn(0f, 1f))
    return pointerInput(player, left, right) { detectTapGestures { player.moveTo(momentAt(it.x)) } }.pointerInput(player, left, right) {
        player.heldIn {
            detectHorizontalDragGestures(onDragEnd = player::release, onDragCancel = player::release) { change, _ -> player.hold(momentAt(change.position.x)) }
        }
    }
}

/** How high a chart with these [words] is. */
@Composable
internal fun chartHigh(words: TripPaceWords): Dp = with(LocalDensity.current) { maxOf(LOWEST, words.high.toDp() * LINES) + words.high.toDp() * 2 }

/** The chart is at least this high, and as many lines of its words. */
private val LOWEST = 112.dp
private const val LINES = 6

/** From the numbers to the lines they are of. */
private val PAD = 8.dp

/** At a side with no scale, enough for the dot. */
private val BARE = 6.dp
private val LINE = 2.dp
private const val RULE = 0.22f
private const val RULE_LIGHT = 0.4f
private const val RISE_SAMPLE = 0.45f
