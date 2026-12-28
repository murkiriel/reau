package com.reau.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.rememberTextMeasurer

/** The words down the side of the chart: the unit over the numbers of its three lines, from the top one to the zero, and the room they take ([wide]). */
internal class TripPaceWords(val unit: TextLayoutResult, val lines: List<TextLayoutResult>) {
    val wide: Int get() = (lines + unit).maxOf { it.size.width }
    val high: Int get() = unit.size.height
}

@Composable
internal fun tripPaceWords(axis: TripAxis, numbers: TripNumbers): TripPaceWords {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val density = LocalDensity.current
    return remember(axis, numbers, style, density, measurer) {
        TripPaceWords(measurer.measure(numbers.speedUnit, style), listOf(axis.top, axis.top / 2, 0).map { measurer.measure(it.toString(), style) })
    }
}
