package com.reau.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.data.LogFiles
import com.reau.app.trips.TripDays
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripLog
import com.reau.app.trips.TripReading
import com.reau.app.trips.TripShape
import com.reau.app.ui.components.GroupLabel
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.ValueRow
import com.reau.app.ui.components.textColor

/** What the file of a trip said, for its page: the path, null when there are too few points for one, and whether some of it could not be read. */
internal class TripPath(val shape: TripShape?, val damaged: Boolean = false) {
    companion object {
        fun of(reading: TripReading?) = TripPath(reading?.let { TripShape.of(it.points) }, reading?.damaged ?: false)
    }
}

/** What the page of one trip shows: [trip], its line in the list, its [path] and what the ride log has of it ([log]), each null until it has been read. [current]: it is the one being recorded. */
internal data class TripUi(
    val trip: TripEntry, val path: TripPath?, val today: Long, val numbers: TripNumbers, val current: Boolean = false, val log: TripLog? = null,
)

/**
 * The page of one trip, drawn from [ui] alone: its day, its hours, its path and its numbers, side by side when there is room for the two, and its log, which opens at a [LogFiles.Spot] ([onOpenLog]). Where the page
 * stands ([scroll]) is kept by who opens the log over it.
 */
@Composable
internal fun TripPage(
    ui: TripUi, onErase: () -> Unit, onBack: () -> Unit, scroll: ScrollState = rememberScrollState(), onOpenLog: (LogFiles.Spot) -> Unit = {},
) {
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(tripDay(TripDays.dayOf(ui.trip.id, ui.trip.startOffsetMin), ui.today), onBack, titleTag = "trip_title")
            val path = ui.path ?: return@Column
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val beside = maxWidth >= TWO_COLUMNS && ui.trip.readable
                val highest = minOf(maxHeight * DRAWING_PART, HIGHEST)
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    val hours = tripHours(ui.trip, ui.current)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GroupLabel(null, hours, Modifier.testTag("trip_hours"))
                        if (beside) {
                            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                PathGroup(ui, path, hours, highest, Modifier.weight(1f))
                                FiguresGroup(ui, Modifier.weight(1f))
                            }
                        } else {
                            PathGroup(ui, path, hours, highest)
                        }
                    }
                    if (!beside && ui.trip.readable) FiguresGroup(ui)
                    if (ui.trip.readable) TripLogGroup(ui.log, onOpenLog)
                    SettingsGroup(null, null, listOf { TripEraseRow(TripErasing.ONE, onErase) })
                }
            }
        }
    }
}

/** The path, or why there is none. */
@Composable
private fun PathGroup(ui: TripUi, path: TripPath, hours: String, highest: Dp, modifier: Modifier = Modifier) {
    SettingsGroup(null, null, buildList<@Composable () -> Unit> {
        val shape = path.shape
        if (shape != null) add {
            val said = stringResource(R.string.trip_drawing, ui.numbers.distance(ui.trip.totals.meters.toLong()), hours)
            val signs = remember(shape, ui.log) { ui.log?.signs.orEmpty().mapNotNull { it.point }.map(shape::placeOf) }
            TripDrawing(shape, stringResource(if (ui.current) R.string.trip_now else R.string.trip_end), said, ui.numbers, highest, signs)
        }
        if (!ui.trip.readable) add { Said(R.string.trip_newer, "trip_newer") } else if (shape == null) add { Said(R.string.trip_few_points, "trip_few_points") }
        if (path.damaged) add { Said(R.string.trip_damaged, "trip_damaged", StatusKind.CONNECTING.textColor()) }
    }, modifier, tag = "trip_path")
}

@Composable
private fun FiguresGroup(ui: TripUi, modifier: Modifier = Modifier) {
    val rows = tripFigures(ui.trip.totals, ui.numbers).map { figure ->
        @Composable {
            ValueRow(stringResource(figure.label), figure.text ?: tripTime((figure.ms ?: 0).toLong()), figure.tag, sub = figure.sub?.let { stringResource(it) })
        }
    }
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        SettingsGroup(null, null, rows, tag = "trip_numbers")
        Text(
            stringResource(R.string.trip_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp).testTag("trip_note"),
        )
    }
}

/** A line of a group that is words alone. */
@Composable
internal fun Said(text: Int, tag: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        stringResource(text), style = MaterialTheme.typography.bodyMedium, color = color,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).testTag(tag),
    )
}

/** From this width on, the path and the numbers go side by side. */
private val TWO_COLUMNS = 600.dp

/** The drawing takes no more than this part of the window's height, so that it is seen whole, nor more than this. */
private const val DRAWING_PART = 0.6f
private val HIGHEST = 360.dp
