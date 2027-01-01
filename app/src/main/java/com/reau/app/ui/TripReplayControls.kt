package com.reau.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripStretch
import com.reau.app.ui.components.KpiTile
import com.reau.app.ui.components.MsIcon
import kotlin.math.roundToInt

/**
 * What is said of a moment of the replay: its hour, how fast the bike went or why that is not known ([how]), how far it had gone and, when the trip has its altitudes, how high it was ([height]).
 */
private class Moment(val hour: String, val speed: String, val how: String, val distance: String, val height: String?)

/** One of the tiles of the moment. */
private class MomentTile(@param:DrawableRes val icon: Int, val value: String, val name: String, val tag: String)

/**
 * The replay's part of the path's card: the moment shown in tiles, the speeds and altitudes along the trip with that moment on them, the button, the bar that moves it, and how fast it goes. What changes while
 * it plays is read by the part that shows it, not here.
 */
@Composable
internal fun TripReplayControls(trip: TripEntry, ride: TripRide, numbers: TripNumbers, player: TripPlayer) {
    val awake = if (player.playing) Modifier.keepScreenOn() else Modifier
    Column(Modifier.fillMaxWidth().then(awake).padding(12.dp).testTag("trip_replay"), Arrangement.spacedBy(12.dp)) {
        MomentTiles(trip, ride, numbers, player)
        // Once for the whole page: the tile, the chart and the highest speed are of the same.
        if (ride.replay.guessed) Text(
            stringResource(R.string.trip_speed_about), Modifier.testTag("trip_speed_about"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Charts(ride, numbers, player)
        MomentBar(trip, ride, numbers, player)
        val times = stringResource(R.string.trip_replay_times)
        GoldSelector(
            TripPlayer.TIMES.map { GoldOption("$it×", player.times == it, "trip_times_$it") { player.times = it } },
            Modifier.fillMaxWidth().semantics { contentDescription = times }, fill = true,
        )
    }
}

@Composable
private fun MomentTiles(trip: TripEntry, ride: TripRide, numbers: TripNumbers, player: TripPlayer) {
    val moment = momentOf(trip, ride, numbers, player.saidMs)
    val tiles = listOfNotNull(
        MomentTile(R.drawable.ic_kpi_gauge_whole, moment.speed, moment.how, "trip_replay_speed"),
        MomentTile(R.drawable.ic_kpi_clock, moment.hour, stringResource(R.string.trip_replay_hour), "trip_replay_hour"),
        MomentTile(R.drawable.ic_kpi_road, moment.distance, stringResource(R.string.trip_distance), "trip_replay_distance"),
        moment.height?.let { MomentTile(R.drawable.ic_kpi_climb, it, stringResource(R.string.trip_altitude), "trip_replay_altitude") },
    )
    // As wide as their half of the row whatever they say, so that nothing moves aside at each digit.
    // Two lines for the name, which in a stop or with no GPS is long: a tile that grew while it plays would push the chart and the button down.
    TileRows(tiles) { tile, modifier -> KpiTile(tile.icon, tile.value, tile.name, tile.tag, modifier, small = true, lines = NAME_LINES) }
}

/** The chart of the speeds and of the altitudes, each when it has something to say, with what each is over it. */
@Composable
private fun Charts(ride: TripRide, numbers: TripNumbers, player: TripPlayer) {
    val rise = ride.heights?.let { heights -> remember(heights, numbers) { numbers.riseAxis(heights.low, heights.high) } }
    val pace = ride.top?.let { top -> remember(top, numbers) { numbers.axis(top) } }
    if (rise == null && pace == null) return
    val speeds = pace?.let { TripSpeedScale(it, tripPaceWords(it, numbers)) }
    val rises = rise?.let { TripRiseScale(it, chartWords(numbers.heightUnit, it.words)) }
    val pacing = ride.top?.let { stringResource(R.string.trip_pace, numbers.speed(it)) }
    // The altitudes are said to a screen reader alone: the scale shows them.
    val heights = ride.heights?.let { stringResource(R.string.trip_height_range, numbers.aboutHeight(it.low), numbers.aboutHeight(it.high)) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TripChartLegend(
            speeds?.let { "${stringResource(R.string.trip_replay_speed)} (${numbers.speedUnit})" },
            rises?.let { "${stringResource(R.string.trip_altitude)} (${numbers.heightUnit})" },
        )
        TripPaceChart(ride, speeds, rises, listOfNotNull(pacing, heights).joinToString(". "), player)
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
        ride.heights?.let { numbers.heightAt(it, tMs) },
    )
}

/** The button and the bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MomentBar(trip: TripEntry, ride: TripRide, numbers: TripNumbers, player: TripPlayer) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledIconButton({ player.toggle(ride.replay) }, Modifier.size(BUTTON).testTag("trip_play")) {
            MsIcon(
                if (player.playing) R.drawable.ic_ms_pause else R.drawable.ic_ms_play_arrow, 30.dp, LocalContentColor.current,
                description = stringResource(if (player.playing) R.string.wallpaper_cut_pause else R.string.trip_replay_play),
            )
        }
        // By a thousandth of itself, about a pixel: at each frame the bar would be made again for nothing.
        val share by remember(ride, player) { derivedStateOf { (ride.shareOf(player.atMs) * BAR_STEPS).roundToInt() / BAR_STEPS } }
        val name = stringResource(R.string.trip_replay_moment)
        val moment = momentOf(trip, ride, numbers, player.saidMs)
        val height = moment.height?.let { "${stringResource(R.string.trip_altitude)} $it" }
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
            thumb = { MomentThumb() },
            track = { MomentTrack(it.value) },
        )
    }
}

@Composable
internal fun MomentThumb() {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(22.dp).background(colors.primary, CircleShape).border(3.dp, colors.onSurface, CircleShape))
}

/** The bar in Ouro up to [share] of it, and faint Ouro after: Material's own color for that part is a lilac that the theme has nothing of. */
@Composable
internal fun MomentTrack(share: Float) {
    val gold = MaterialTheme.colorScheme.primary
    Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(gold.copy(alpha = TO_COME))) {
        Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(gold))
    }
}

private const val NAME_LINES = 2
private const val NOT_KNOWN = "–"
internal const val BAR_STEPS = 1_000f
private const val TO_COME = 0.24f
private val BUTTON = 56.dp
