package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reau.app.R
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripStretch
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.Segment
import com.reau.app.ui.components.SegmentRow
import com.reau.app.ui.theme.REauMono
import kotlin.math.roundToInt

/**
 * What is said of a moment of the replay: its hour, how fast the bike went or why that is not known ([how]), how far it had gone and, when the trip has its altitudes, how high it was ([height], with its name).
 */
private class Moment(val hour: String, val speed: String, val how: String, val distance: String, val height: Pair<String, String>?)

/** The replay's part of the path's card: the moment shown, the speeds along the trip with that moment on them, the button, the bar that moves it, and how fast it goes. */
@Composable
internal fun TripReplayControls(trip: TripEntry, ride: TripRide, numbers: TripNumbers, player: TripPlayer) {
    val awake = if (player.playing) Modifier.keepScreenOn() else Modifier
    Column(Modifier.fillMaxWidth().then(awake).padding(horizontal = 16.dp, vertical = 14.dp).testTag("trip_replay"), Arrangement.spacedBy(10.dp)) {
        val moment = momentOf(trip, ride, numbers, player.saidMs)
        MomentRow(moment)
        Charts(ride, numbers, moment, player)
        Text(stringResource(R.string.trip_replay_times), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SegmentRow { for (times in TripPlayer.TIMES) Segment("$times×", player.times == times, "trip_times_$times", Modifier) { player.times = times } }
    }
}

/** The charts of the altitude and of the speed, each when it has something to say, over the button and the bar, which all have the same room at their side. */
@Composable
private fun Charts(ride: TripRide, numbers: TripNumbers, moment: Moment, player: TripPlayer) {
    Column {
        val rise = ride.heights?.let { heights -> remember(heights, numbers) { numbers.riseAxis(heights.low, heights.high) } }
        val pace = ride.top?.let { top -> remember(top, numbers) { numbers.axis(top) } }
        val riseWords = rise?.let { chartWords(numbers.heightUnit, it.words) }
        val paceWords = pace?.let { tripPaceWords(it, numbers) }
        val wide = listOfNotNull(riseWords?.wide, paceWords?.wide).maxOrNull()
        val side = if (wide == null) BUTTON else with(LocalDensity.current) { maxOf(BUTTON, wide.toDp()) } + GAP
        val heights = ride.heights
        if (heights != null && rise != null && riseWords != null) {
            val said = stringResource(R.string.trip_height_range, numbers.aboutHeight(heights.low), numbers.aboutHeight(heights.high))
            // The chart says it to a screen reader; once is enough.
            Text(
                said, Modifier.padding(bottom = 4.dp).clearAndSetSemantics {}.testTag("trip_height_range"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TripRiseChart(ride, rise, riseWords, side, said, player)
        }
        val top = ride.top
        if (top != null && pace != null && paceWords != null) {
            TripPaceChart(ride, pace, paceWords, side, stringResource(R.string.trip_pace, numbers.speed(top)), player)
        }
        MomentBar(ride, moment, player, side)
    }
}

@Composable
private fun momentOf(trip: TripEntry, ride: TripRide, numbers: TripNumbers, saidMs: Int): Moment {
    val tMs = saidMs.coerceIn(ride.replay.startMs, ride.replay.endMs)
    val scene = ride.replay.at(tMs)
    return Moment(
        tripSecond(trip.id + tMs, ride.offsetAt(tMs) ?: trip.startOffsetMin),
        scene.speedCms?.let(numbers::speed) ?: NOT_KNOWN,
        // A stop that the trip ends in has no length.
        when (scene.stretch.takeIf { scene.idleMs > 0 }) {
            null, TripStretch.MOVING -> stringResource(R.string.trip_replay_speed)
            TripStretch.STANDING -> stringResource(R.string.trip_replay_standing, tripTime(scene.idleMs.toLong()))
            TripStretch.LOST -> stringResource(R.string.trip_replay_lost, tripTime(scene.idleMs.toLong()))
        },
        numbers.distance(scene.meters.toLong()),
        ride.heights?.let { numbers.heightAt(it, tMs) to stringResource(R.string.trip_altitude) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MomentRow(moment: Moment) {
    // In two pairs, so that where the four do not fit in one row they are two and two, and not one left alone.
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp), Arrangement.spacedBy(8.dp)) {
        MomentPair {
            MomentNumber(moment.hour, stringResource(R.string.trip_replay_hour), "trip_replay_hour")
            MomentNumber(moment.speed, moment.how, "trip_replay_speed")
        }
        MomentPair {
            MomentNumber(moment.distance, stringResource(R.string.trip_distance), "trip_replay_distance")
            moment.height?.let { (value, name) -> MomentNumber(value, name, "trip_replay_altitude") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MomentPair(numbers: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { numbers() }
}

/** One number of the moment over its name; as wide as the usual ones at least, so that the next does not move at each digit. */
@Composable
private fun MomentNumber(value: String, name: String, tag: String) {
    Column(Modifier.widthIn(min = 84.dp).semantics(mergeDescendants = true) {}.testTag(tag)) {
        Text(value, style = REauMono.copy(fontSize = 16.sp, lineHeight = 22.sp), color = MaterialTheme.colorScheme.onSurface)
        Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The button, which with its gap is as wide as [side], and the bar. */
@Composable
private fun MomentBar(ride: TripRide, moment: Moment, player: TripPlayer, side: Dp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledIconButton({ player.toggle(ride.replay) }, Modifier.padding(end = side - BUTTON).size(BUTTON).testTag("trip_play")) {
            MsIcon(
                if (player.playing) R.drawable.ic_ms_pause else R.drawable.ic_ms_play_arrow, 28.dp, LocalContentColor.current,
                description = stringResource(if (player.playing) R.string.wallpaper_cut_pause else R.string.trip_replay_play),
            )
        }
        // By a thousandth of itself, about a pixel: at each frame the bar would be made again for nothing.
        val share by remember(ride, player) { derivedStateOf { (ride.shareOf(player.atMs) * BAR_STEPS).roundToInt() / BAR_STEPS } }
        val name = stringResource(R.string.trip_replay_moment)
        val height = moment.height?.let { (value, name) -> "$name $value" }
        val said = listOfNotNull(moment.hour, moment.speed, moment.how, moment.distance, height).joinToString().takeIf { !player.playing }
        val steps = listOf(stringResource(R.string.trip_replay_ahead) to TripPlayer.STEP_MS, stringResource(R.string.trip_replay_back) to -TripPlayer.STEP_MS)
        Slider(
            share, { player.hold(ride.momentOf(it)) },
            Modifier.weight(1f).systemGestureExclusion().testTag("trip_moment").semantics {
                contentDescription = name
                // Said at each change, which while it plays would never end.
                said?.let { stateDescription = it }
                customActions = steps.map { (words, ms) -> CustomAccessibilityAction(words) { player.step(ride.replay, ms); true } }
            },
            onValueChangeFinished = player::release,
            // The part not played yet is Material's lilac unless said: the theme has no color of its own for it.
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = TO_COME)),
        )
    }
}

private const val NOT_KNOWN = "–"
private const val BAR_STEPS = 1_000f
private const val TO_COME = 0.24f
private val BUTTON = 48.dp
private val GAP = 8.dp
