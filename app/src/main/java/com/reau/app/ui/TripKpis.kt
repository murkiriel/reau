package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.ui.components.KpiTile

/**
 * The numbers of a trip as tiles, two to a row and both as high as the higher; one to a row on a narrow screen or with large letters ([tripColumns]). The time with no GPS, when there is any, comes last, so that
 * the others keep their pairs.
 */
@Composable
internal fun TripKpis(figures: List<TripFigure>) {
    TileRows(figures.sortedBy { it.tag == "trip_lost" }, Modifier.testTag("trip_numbers")) { figure, modifier -> Tile(figure, modifier) }
}

/** [items] as tiles, [tripColumns] to a row, those of a row as high as the highest and each as wide as the others, also one that is left alone. */
@Composable
internal fun <T> TileRows(items: List<T>, modifier: Modifier = Modifier, tile: @Composable (T, Modifier) -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = tripColumns(maxWidth.value, LocalDensity.current.fontScale)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in items.chunked(columns)) {
                Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                    for (item in row) tile(item, Modifier.weight(1f).fillMaxHeight())
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Tile(figure: TripFigure, modifier: Modifier) {
    val value = figure.text ?: tripTime((figure.ms ?: 0).toLong())
    val name = stringResource(figure.label)
    val label = figure.sub?.let { "$name\n${stringResource(it)}" } ?: name
    // The sign before the number may be read as nothing at all.
    val about = if (figure.about) stringResource(R.string.trip_speed_about) else null
    val said = if (about != null) modifier.semantics { stateDescription = about } else modifier
    KpiTile(figure.icon, value, label, figure.tag, said, filled = figure.tag == "trip_distance")
}

/** How many tiles go side by side in [widthDp] of room with letters [fontScale] times their usual size. */
internal fun tripColumns(widthDp: Float, fontScale: Float): Int = if (widthDp >= TWO_TILES_DP * fontScale) 2 else 1

/** The least room for two tiles with letters of the usual size. */
private const val TWO_TILES_DP = 280f
