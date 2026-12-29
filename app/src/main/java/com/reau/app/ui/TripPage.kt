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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.data.LogFiles
import com.reau.app.trips.TripDays
import com.reau.app.trips.TripEdit
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripLog
import com.reau.app.trips.TripNote
import com.reau.app.trips.TripReading
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripStatus
import com.reau.app.trips.TripsBeside
import com.reau.app.ui.components.ButtonRow
import com.reau.app.ui.components.GroupLabel
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.ValueRow
import com.reau.app.ui.components.textColor

/** What the file of a trip said, for its page: the path, null when there are too few points for one, whether some of it could not be read, and what its replay needs, null when there is nothing to see again. */
internal class TripPath(val shape: TripShape?, val damaged: Boolean = false, val ride: TripRide? = null) {
    companion object {
        fun of(reading: TripReading?): TripPath {
            val shape = reading?.let { TripShape.of(it.points) }
            return TripPath(shape, reading?.damaged ?: false, shape?.let { TripRide.of(reading, it) })
        }
    }
}

/** What the page of one trip shows: [trip], its line in the list, its [path] and what the ride log has of it ([log]), each null until it has been read. [current]: it is the one being recorded. */
internal data class TripUi(
    val trip: TripEntry, val path: TripPath?, val today: Long, val numbers: TripNumbers, val current: Boolean = false, val log: TripLog? = null,
    /** The recorder may still write to it ([TripStatus.mayChange]). */
    val held: Boolean = false,
    val beside: TripsBeside = TripsBeside(),
    /** It is the one on the main screen. */
    val onHome: Boolean = false,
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
    /** The trip is cut or joined; the page has asked already. */
    val onEdit: (TripEdit) -> Unit = {},
)

/** What the switch of the main screen asks for. */
internal class TripHomeActions(
    /** The trip is to be on the main screen, or not. */
    val onChoose: (Boolean) -> Unit = {},
    /** It is to be there after it is given the name and note typed, when it had no name. */
    val onNamed: (TripNote) -> Unit = {},
)

/**
 * The page of one trip, drawn from [ui] alone: its day, its name if it has one, its hours, its path with the replay and its numbers, side by side when there is room for the two, its note and its log. Where the page
 * stands ([scroll]) and where the replay does ([player]) are kept by who opens another screen over it.
 */
@Composable
internal fun TripPage(
    ui: TripUi, actions: TripActions = TripActions(), scroll: ScrollState = rememberScrollState(), player: TripPlayer = remember { TripPlayer() },
    snackbar: SnackbarHostState = remember { SnackbarHostState() }, viewer: TripViewer = remember { TripViewer() },
    home: TripHomeActions = TripHomeActions(),
) {
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            val seen = ui.path?.shape != null
            REauTopBar(tripDay(TripDays.dayOf(ui.trip.id, ui.trip.startOffsetMin), ui.today), actions.onBack, titleTag = "trip_title") {
                if (seen && !ui.held) ShareButton(actions.onShare)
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
                    val hours = tripHours(ui.trip, ui.current)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TripHead(ui.trip.note.name, hours)
                        if (beside) {
                            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                PathGroup(ui, path, hours, highest, seeing, Modifier.weight(1f))
                                FiguresGroup(ui, Modifier.weight(1f))
                            }
                        } else {
                            PathGroup(ui, path, hours, highest, seeing)
                        }
                    }
                    if (!beside && ui.trip.readable) FiguresGroup(ui)
                    SettingsGroup(null, null, buildList<@Composable () -> Unit> {
                        add { TripNamingRow(ui.trip.note, actions.onNote) }
                        if (ui.trip.readable) add { TripHomeRow(ui.trip.note, ui.onHome, home.onChoose, home.onNamed) }
                        if (seen) add { ShareRow(ui.held, actions.onShare) }
                    })
                    if (ui.trip.readable) TripLogGroup(ui.log, actions.onOpenLog)
                    path.ride?.let { if (!path.damaged) TripEditGroup(ui, it, player, actions.onEdit) }
                    SettingsGroup(null, null, listOf { TripEraseRow(TripErasing.ONE, onErase = actions.onErase) })
                }
                TripSnackbar(snackbar)
            }
        }
    }
}

/** Always in sight, at the top of the page. */
@Composable
private fun ShareButton(onShare: () -> Unit) {
    IconButton(onShare, Modifier.size(48.dp).testTag("trip_share_top")) {
        MsIcon(R.drawable.ic_ms_share, 24.dp, LocalContentColor.current, description = stringResource(R.string.trip_share))
    }
}

/** The same with what it does; one that the recorder may still write to ([held]) has to be over first, or it would go in part, with where the rider is now at its end. */
@Composable
private fun ShareRow(held: Boolean, onShare: () -> Unit) {
    val title = stringResource(R.string.trip_share)
    if (held) {
        ButtonRow(title, stringResource(R.string.trip_share_later), "trip_share_later", null)
    } else {
        NavRow(title, onShare, "trip_share", stringResource(R.string.trip_share_sub))
    }
}

/** What the rider calls the trip, if anything, over its hours. */
@Composable
private fun TripHead(name: String, hours: String) {
    if (name.isNotEmpty()) {
        Text(
            name, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() }.testTag("trip_page_name"),
        )
    }
    GroupLabel(null, hours, Modifier.testTag("trip_hours"))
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
            val said = stringResource(R.string.trip_drawing, distance, hours)
            val points = remember(ui.log) { ui.log?.signs.orEmpty().mapNotNull { it.point } }
            val signs = remember(shape, points) { points.map(shape::placeOf) }
            // Being recorded, its end is only where the bike is: no arrival is marked.
            val arrived = !ui.current
            val end = stringResource(if (arrived) R.string.trip_end else R.string.trip_now)
            val flat: @Composable () -> Unit = { TripDrawing(shape, end, arrived, said, ui.numbers, highest, signs) { ride?.let { player.scene(it.replay) } } }
            if (ride == null) flat() else TripStage(ride, TripSketch(end, arrived, distance, hours, highest, points), seeing.viewer, player, flat)
        }
        if (ride != null) add { TripReplayControls(ui.trip, ride, ui.numbers, player) }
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
private val HIGHEST = 360.dp
