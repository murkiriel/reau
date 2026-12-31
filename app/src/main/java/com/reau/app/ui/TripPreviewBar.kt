package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.ui.components.MsIcon
import kotlin.math.roundToInt

/**
 * The replay in one line: the button, the bar, and, of a trip with times ([timed]), how many times as fast it goes, changed by a tap. One with no times goes along its path at a steady pace, the whole of it in
 * [UNTIMED_SHOWN_MS], and nothing of hours or speed is said.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripPreviewBar(ride: TripRide, numbers: TripNumbers, player: TripPlayer, timed: Boolean) {
    if (!timed) LaunchedEffect(ride) { player.times = untimedTimes(ride.replay.endMs - ride.replay.startMs) }
    val awake = if (player.playing) Modifier.keepScreenOn() else Modifier
    Row(Modifier.fillMaxWidth().then(awake).padding(12.dp).testTag("trip_preview_replay"), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        FilledIconButton({ player.toggle(ride.replay) }, Modifier.size(56.dp).testTag("trip_play")) {
            MsIcon(
                if (player.playing) R.drawable.ic_ms_pause else R.drawable.ic_ms_play_arrow, 30.dp, LocalContentColor.current,
                description = stringResource(if (player.playing) R.string.wallpaper_cut_pause else R.string.trip_replay_play),
            )
        }
        val share by remember(ride, player) { derivedStateOf { (ride.shareOf(player.atMs) * BAR_STEPS).roundToInt() / BAR_STEPS } }
        val name = stringResource(R.string.trip_replay_moment)
        val far = numbers.distance(ride.replay.at(player.saidMs).meters.toLong()).takeIf { !player.playing }
        Slider(
            share, { player.hold(ride.momentOf(it)) },
            Modifier.weight(1f).systemGestureExclusion().testTag("trip_moment").semantics {
                contentDescription = name
                far?.let { stateDescription = it }
            },
            onValueChangeFinished = player::release,
            thumb = { MomentThumb() },
            track = { MomentTrack(it.value) },
        )
        if (timed) {
            val speeds = stringResource(R.string.trip_replay_times)
            val button = Modifier.heightIn(min = 48.dp).semantics { contentDescription = speeds }.testTag("trip_preview_times")
            TextButton({ player.times = nextTimes(player.times) }, button) {
                Text("${player.times}×", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** The next of [TripPlayer.TIMES] after [times], the first one after the last. */
internal fun nextTimes(times: Int): Int = TripPlayer.TIMES[(TripPlayer.TIMES.indexOf(times) + 1) % TripPlayer.TIMES.size]

/** How many times as fast as its made-up time a trip with no times goes, so that the whole of [wholeMs] is seen in [UNTIMED_SHOWN_MS]. */
internal fun untimedTimes(wholeMs: Int): Int = (wholeMs / UNTIMED_SHOWN_MS).coerceAtLeast(1)

internal const val UNTIMED_SHOWN_MS = 40_000
