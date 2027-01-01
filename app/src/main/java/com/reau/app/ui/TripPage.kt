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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.data.LogFiles
import com.reau.app.trips.TripDays
import com.reau.app.trips.TripEdit
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripLog
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripNote
import com.reau.app.trips.TripReading
import com.reau.app.trips.TripSplits
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripStatus
import com.reau.app.trips.TripStop
import com.reau.app.trips.TripStops
import com.reau.app.trips.TripsBeside
import kotlinx.coroutines.launch
import com.reau.app.ui.components.GroupLabel
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.textColor

/** What the file of a trip said, for its page: the path, null when there are too few points for one, whether some of it could not be read, and what its replay needs, null when there is nothing to see again. */
internal class TripPath(val shape: TripShape?, val damaged: Boolean = false, val ride: TripRide? = null, val points: List<TripPoint> = emptyList()) {
    companion object {
        /** [guess]: as in [TripRide.of]. */
        fun of(reading: TripReading?, guess: Boolean = false): TripPath {
            val shape = reading?.let { TripShape.of(it.points) }
            return TripPath(shape, reading?.damaged ?: false, shape?.let { TripRide.of(reading, it, guess) }, reading?.points.orEmpty())
        }
    }
}

/** What the page of one trip shows: [trip], its line in the list, its [path] and what the ride log has of it ([log]), each null until it has been read. [current]: it is the one being recorded. */
internal data class TripUi(
    val trip: TripEntry, val path: TripPath?, val today: Long, val numbers: TripNumbers, val current: Boolean = false, val log: TripLog? = null,
    /** The recorder may still write to it ([TripStatus.mayChange]). */
    val held: Boolean = false,
    val beside: TripsBeside = TripsBeside(),
    /** The trips that this one can be separated into ([com.reau.app.trips.TripEditor.pieces]); none when it was not made of others. */
    val parts: List<TripEntry> = emptyList(),
    /** Whether the page says what the ride log has of the trip, and marks it on the drawing: in the Dev build alone. */
    val logShown: Boolean = com.reau.app.BuildConfig.DEBUG,
    /** The places of the trip, marked or brought as waypoints, numbered on the drawing and listed under it. Found off the screen's thread. */
    val stops: TripStops = TripStops(),
    /** Which of the two separations of one of more than two is offered. */
    val splits: TripSplits = TripSplits(),
)

/** How the trip is being looked at: where its replay is, and the drawing. */
private class TripSeeing(val player: TripPlayer, val viewer: TripViewer)

/** What a tap on the page of a trip asks for. */
internal class TripActions(
    val onBack: () -> Unit = {},
    /** The trip goes; the page has asked already. */
    val onErase: () -> Unit = {},
    val onOpenLog: (LogFiles.Spot) -> Unit = {},
    val onNote: (TripNote) -> Unit = {},
    val onShare: () -> Unit = {},
    /** The trip is joined or separated; the page has asked already. */
    val onEdit: (TripEdit) -> Unit = {},
)

/**
 * The page of one trip, drawn from [ui] alone: its day, its name and note, its hours, its path with the replay and its numbers, side by side when there is room for the two, its log and what can be done with it. Where the page
 * stands ([scroll]) and where the replay does ([player]) are kept by who opens another screen over it.
 */
@Composable
internal fun TripPage(
    ui: TripUi, actions: TripActions = TripActions(), scroll: ScrollState = rememberScrollState(), player: TripPlayer = remember { TripPlayer() },
    snackbar: SnackbarHostState = remember { SnackbarHostState() }, viewer: TripViewer = remember { TripViewer() },
    /** The rider wants to say that the trip is of another motorcycle; null when that is not offered. */
    onMoto: (() -> Unit)? = null,
    /** A place of the way is given a name, or, with none (null), taken away. */
    onPlace: (TripStop, String?) -> Unit = { _, _ -> },
    /** What is being done on the card of the way. */
    way: TripWayState = rememberSaveable(saver = TripWayState.Saver) { TripWayState() },
) {
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            val seen = ui.path?.shape != null
            val scope = rememberCoroutineScope()
            val later = stringResource(R.string.trip_share_later)
            // One with no times has no day of a ride: its name in the list is when it was imported.
            val day = tripDay(TripDays.dayOf(ui.trip.id, ui.trip.startOffsetMin), ui.today)
            val title = if (ui.trip.untimed) stringResource(R.string.trip_untimed) else day
            REauTopBar(title, actions.onBack, titleTag = "trip_title") {
                if (seen) ShareButton(ui.held, actions.onShare) { scope.launch { snackbar.showSnackbar(later) } }
            }
            val path = ui.path ?: return@Column
            val seeing = TripSeeing(player, viewer)
            path.ride?.let { TripPlaying(player, it.replay) }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val beside = maxWidth >= TWO_COLUMNS && ui.trip.readable
                val highest = minOf(maxHeight * DRAWING_PART, HIGHEST)
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    val hours = if (ui.trip.untimed) {
                        stringResource(R.string.trip_imported_on, tripDate(ui.trip.id, ui.trip.startOffsetMin))
                    } else {
                        tripHours(ui.trip, ui.current)
                    }
                    SettingsGroup(null, null, listOf { TripNamingRow(ui.trip.note, actions.onNote) })
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GroupLabel(null, hours, Modifier.testTag("trip_hours"))
                        if (beside) {
                            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                PathColumn(Modifier.weight(1f), ui, way) { PathGroup(ui, path, hours, highest, seeing) }
                                FiguresGroup(ui, Modifier.weight(1f))
                            }
                        } else {
                            PathColumn(Modifier, ui, way) { PathGroup(ui, path, hours, highest, seeing) }
                        }
                    }
                    if (!beside && ui.trip.readable) FiguresGroup(ui)
                    if (ui.logShown && ui.trip.readable) TripLogGroup(ui.log, actions.onOpenLog)
                    if (!path.damaged && !ui.trip.received) TripEditGroup(ui, actions.onEdit)
                    TripMotoRow(onMoto)
                    SettingsGroup(null, null, listOf { TripEraseRow(TripErasing.ONE, onErase = actions.onErase) })
                }
                TripSnackbar(snackbar)
            }
            TripWayDialog(ui, way, onPlace)
        }
    }
}

/**
 * Always in sight, at the top of the page. A trip that the recorder may still write to ([held]) has to be over first, or it would go in part, with where the rider is now at its end: the button is dim, and a tap says so
 * ([onLater]).
 */
@Composable
private fun ShareButton(held: Boolean, onShare: () -> Unit, onLater: () -> Unit) {
    val later = stringResource(R.string.trip_share_later)
    val color = LocalContentColor.current
    IconButton(if (held) onLater else onShare, Modifier.size(48.dp).semantics { if (held) stateDescription = later }.testTag("trip_share_top")) {
        MsIcon(R.drawable.ic_ms_share, 24.dp, if (held) color.copy(alpha = DIM) else color, description = stringResource(R.string.trip_share))
    }
}

/** Where the drawings of a path show the signs of its log: nowhere, unless they are [shown], which is of the debug build alone. */
internal fun shownSigns(log: TripLog?, shown: Boolean): List<TripPoint> = log?.takeIf { shown }?.signs.orEmpty().mapNotNull { it.point }

/** The drawing of the [path] and, under it, the places of the way. */
@Composable
private fun PathColumn(modifier: Modifier, ui: TripUi, way: TripWayState, path: @Composable () -> Unit) {
    Column(modifier, Arrangement.spacedBy(18.dp)) {
        path()
        TripWayCard(ui, way)
    }
}

/** The path and its replay, or why there is none. */
@Composable
private fun PathGroup(ui: TripUi, path: TripPath, hours: String, highest: Dp, seeing: TripSeeing, modifier: Modifier = Modifier) {
    SettingsGroup(null, null, buildList<@Composable () -> Unit> {
        val shape = path.shape
        val ride = path.ride
        val player = seeing.player
        if (shape != null) add {
            val distance = ui.numbers.distance(ui.trip.totals.meters.toLong())
            val points = remember(ui.log, ui.logShown) { shownSigns(ui.log, ui.logShown) }
            val signs = remember(shape, points) { points.map(shape::placeOf) }
            val flags = remember(ui.stops) { ui.stops.flags }
            val marked = remember(shape, flags) { flags.map(shape::placeOf) }
            // Being recorded, its end is only where the bike is: no arrival is marked.
            val arrived = !ui.current
            val end = stringResource(if (arrived) R.string.trip_end else R.string.trip_now)
            // Where it started and where it ended have no words on the drawing: a screen reader has them here.
            val said = "${stringResource(R.string.trip_drawing, distance, hours)}. ${stringResource(R.string.trip_start)}, $end"
            val flat: @Composable () -> Unit = {
                TripDrawing(shape, arrived, said, ui.numbers, highest, signs, marked, numbered = true) { ride?.let { player.scene(it.replay) } }
            }
            val beside = TripBeside(points, flags, numbered = true)
            if (ride == null) flat() else TripStage(ride, TripSketch(end, arrived, distance, hours, highest, beside), seeing.viewer, player, flat)
        }
        if (ride != null) add {
            if (ui.trip.untimed) TripPreviewBar(ride, ui.numbers, player, timed = false) else TripReplayControls(ui.trip, ride, ui.numbers, player)
        }
        if (!ui.trip.readable) add { Said(R.string.trip_newer, "trip_newer") } else if (shape == null) add { Said(R.string.trip_few_points, "trip_few_points") }
        if (path.damaged) add { Said(R.string.trip_damaged, "trip_damaged", StatusKind.CONNECTING.textColor()) }
    }, modifier, tag = "trip_path")
}

@Composable
private fun FiguresGroup(ui: TripUi, modifier: Modifier = Modifier) {
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        TripKpis(tripFiguresOf(ui.trip, ui.numbers, ui.path?.ride))
        if (ui.trip.untimed) TripNotePanel(R.drawable.ic_kpi_stopwatch, R.string.trip_untimed_title, R.string.trip_untimed_text, "trip_untimed")
        // The numbers of a received one are of another's phone.
        if (!ui.trip.received) Text(
            stringResource(R.string.trip_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp).testTag("trip_note"),
        )
    }
}

/** A line of a group that is words alone. */
@Composable
internal fun Said(text: Int, tag: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Said(stringResource(text), tag, color)

@Composable
internal fun Said(text: String, tag: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text, style = MaterialTheme.typography.bodyMedium, color = color,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).testTag(tag),
    )
}

/** From this width on, the path and the numbers go side by side. */
private val TWO_COLUMNS = 600.dp

/** The drawing takes no more than this part of the window's height, so that it is seen whole, nor more than this. */
private const val DRAWING_PART = 0.6f
/** How much of the share button's color is left while it cannot be used. */
private const val DIM = 0.38f
private val HIGHEST = 360.dp
