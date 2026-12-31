package com.reau.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.rememberTextMeasurer

/** The words down the side of the chart: the unit over the numbers of its three lines, from the top one to the zero, and how high they are. */
internal class TripPaceWords(val unit: TextLayoutResult, val lines: List<TextLayoutResult>) {
    /** The room that the numbers take: the unit is named over the chart. */
    val numbersWide: Int get() = lines.maxOf { it.size.width }
    val high: Int get() = unit.size.height
}

@Composable
internal fun tripPaceWords(axis: TripAxis, numbers: TripNumbers): TripPaceWords =
    chartWords(numbers.speedUnit, listOf(axis.top, axis.top / 2, 0).map { it.toString() })

/** The [unit] and the numbers of the [lines] of a chart, from the top one down. */
@Composable
internal fun chartWords(unit: String, lines: List<String>): TripPaceWords {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val density = LocalDensity.current
    return remember(unit, lines, style, density, measurer) { TripPaceWords(measurer.measure(unit, style), lines.map { measurer.measure(it, style) }) }
}
