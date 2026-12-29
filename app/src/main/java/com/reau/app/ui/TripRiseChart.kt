package com.reau.app.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import com.reau.app.trips.TripPace
import com.reau.app.ui.components.hairline

/**
 * How high the road was along the whole trip, made as the chart of the speeds is ([TripPaceChart]) and moved by a finger in the same way: the smoothed altitude as a line, between the lowest and the highest
 * of each piece as a shade. Where no altitude is known there is no line. A screen reader hears [said] alone.
 */
@Composable
internal fun TripRiseChart(ride: TripRide, axis: TripRiseAxis, words: TripPaceWords, side: Dp, said: String, player: TripPlayer) {
    val ink = tripInk()
    val rule = hairline(RULE, RULE_LIGHT)
    val latest by rememberUpdatedState(ride)
    val moved = Modifier.testTag("trip_rise").clearAndSetSemantics { contentDescription = said }.movedOver({ latest }, side, player)
    Spacer(
        moved.fillMaxWidth().height(chartHigh(words)).drawWithCache {
            val area = PaceArea.of(size.width, size.height, side.toPx(), CHART_THUMB.toPx(), words.high)
            val runs = TripPace.runs(ride.rise).map { run ->
                ChartBand(run, ride.rise.size, area) { i -> ride.rise[i]!!.let { ChartLevel(axis.level(it.low), axis.level(it.mean), axis.level(it.high)) } }
            }
            onDrawBehind {
                sideWords(words, area, rule)
                for ((from, to) in ride.lost) lost(area.x(from), area.x(to), area.bottom, ink)
                for (run in runs) band(run, ink)
                player.scene(ride.replay)?.let { scene ->
                    val metres = ride.heights?.at(scene.tMs) ?: Float.NaN
                    cursor(area, area.x(ride.shareOf(scene.tMs)), if (metres.isNaN()) Float.NaN else area.y(axis.level(metres)), ink)
                }
            }
        },
    )
}

private const val RULE = 0.22f
private const val RULE_LIGHT = 0.4f
