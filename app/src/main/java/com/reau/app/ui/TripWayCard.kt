package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripStop
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.hairline
import com.reau.app.ui.theme.Fraunces
import com.reau.app.ui.theme.LocalREauDark
import com.reau.app.ui.theme.OuroTextoNoClaro
import com.reau.app.ui.theme.REauSpace
import com.reau.app.ui.theme.StatusErro
import com.reau.app.ui.theme.StatusSucesso

/**
 * The card "O caminho", under the drawing of a trip that has places: a line from where it started to where it ended, with each place in the order the way passes it, numbered as on the drawing, and after it the
 * waypoints too far from the path to be drawn. The pencil of a place asks its name, or takes it away ([onPlace], with a null name). The first [FIRST_PLACES] are shown until the rider asks for all.
 */
@Composable
internal fun TripWayCard(ui: TripUi, onPlace: (TripStop, String?) -> Unit, modifier: Modifier = Modifier) {
    val stops = ui.stops
    if (stops.size > 0) Way(ui, onPlace, modifier)
}

@Composable
private fun Way(ui: TripUi, onPlace: (TripStop, String?) -> Unit, modifier: Modifier) {
    val stops = ui.stops
    var all by rememberSaveable(ui.trip.id) { mutableStateOf(false) }
    var shown by remember(ui.trip.id) { mutableIntStateOf(FIRST_PLACES) }
    // A few more at each frame: hundreds at once would hold the page.
    LaunchedEffect(all, stops.size) {
        while (all && shown < stops.size) {
            shown += MORE_EACH_FRAME
            withFrameNanos {}
        }
    }
    var editing by rememberSaveable(ui.trip.id) { mutableStateOf<Int?>(null) }
    val listed = stops.onWay + stops.off
    Column(modifier.fillMaxWidth().testTag("trip_way"), Arrangement.spacedBy(8.dp)) {
        WayTitle()
        WayRows(ui, shown, onEdit = { editing = it }, onAll = if (shown < stops.size && !all) ({ all = true }) else null)
    }
    editing?.let { index ->
        listed.getOrNull(index)?.let { stop ->
            TripPlaceDialog(stop, placeLabel(index + 1), stops.keepsTrip && stop.mark != null, onCancel = { editing = null }) { name ->
                editing = null
                onPlace(stop, name)
            }
        }
    }
}

@Composable
private fun goldLine(): Color = if (LocalREauDark.current) MaterialTheme.colorScheme.primary else OuroTextoNoClaro

@Composable
private fun WayTitle() {
    Row(
        Modifier.padding(horizontal = 4.dp).semantics { heading() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MsIcon(R.drawable.ic_ms_flag, 18.dp, goldLine())
        Text(
            stringResource(R.string.trip_way_title), style = MaterialTheme.typography.titleMedium.copy(fontFamily = Fraunces),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** The rows of the card, of which the places past [shown] wait for [onAll]. */
@Composable
private fun WayRows(ui: TripUi, shown: Int, onEdit: (Int) -> Unit, onAll: (() -> Unit)?) {
    val onWay = ui.stops.onWay.take(shown)
    val off = ui.stops.off.take((shown - onWay.size).coerceAtLeast(0))
    val places = onWay.mapIndexed { i, stop -> placeRow(ui, stop, i, WayMark.PLACE) }
    val farOff = off.mapIndexed { i, stop -> placeRow(ui, stop, ui.stops.onWay.size + i, WayMark.OFF) }
    val (start, end) = endRows(ui)
    val hours = (places + farOff + start + end).mapNotNull { it.hour }
    val shape = MaterialTheme.shapes.large
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val column = hourColumn(hours, maxWidth)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, hairline(0.18f), shape)
                .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        ) {
            WayLine(start, column, onEdit)
            places.forEach { WayLine(it, column, onEdit) }
            if (onAll != null) AllRow(column, onAll)
            WayLine(end, column, onEdit)
            if (farOff.isNotEmpty()) {
                Text(
                    stringResource(R.string.trip_way_off), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 4.dp).testTag("trip_way_off"),
                )
                farOff.forEach { WayLine(it, column, onEdit) }
            }
        }
    }
}

@Composable
private fun WayLine(row: WayRow, column: Dp?, onEdit: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val place = row.stop != null
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = if (place) REauSpace.touch else END_HIGH).testTag("trip_way_row"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (column != null && column > 0.dp) {
            Text(
                row.hour.orEmpty(), Modifier.width(column), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                textAlign = TextAlign.End,
            )
        }
        Spine(row)
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            val unnamed = place && row.stop?.name.isNullOrEmpty()
            Text(
                row.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (unnamed) colors.onSurfaceVariant else colors.onSurface, modifier = Modifier.testTag("trip_way_name"),
            )
            val said = listOfNotNull(row.hour.takeIf { column == null }, row.far).joinToString(" · ")
            if (said.isNotEmpty()) {
                Text(said, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.testTag("trip_way_far"))
            }
        }
        if (place) {
            val edit = stringResource(R.string.trip_way_edit, row.title)
            IconButton({ onEdit(row.number - 1) }, Modifier.size(REauSpace.touch).testTag("trip_way_edit")) {
                MsIcon(R.drawable.ic_ms_edit, 18.dp, colors.onSurfaceVariant, description = edit)
            }
        }
    }
}

/** The line of the way, with the mark of the row on it. Off the way there is none. */
@Composable
private fun Spine(row: WayRow) {
    val colors = MaterialTheme.colorScheme
    val line = goldLine()
    Box(Modifier.width(SPINE).fillMaxHeight(), Alignment.Center) {
        if (row.mark != WayMark.OFF) {
            Column(Modifier.fillMaxHeight().width(LINE)) {
                val last = row.mark == WayMark.END || row.mark == WayMark.NOW
                Box(Modifier.weight(1f).fillMaxWidth().background(if (row.mark == WayMark.START) Color.Transparent else line))
                Box(Modifier.weight(1f).fillMaxWidth().background(if (last) Color.Transparent else line))
            }
        }
        when (row.mark) {
            WayMark.START -> Box(Modifier.size(DOT).background(StatusSucesso, CircleShape))
            WayMark.END -> Box(Modifier.size(DOT).background(StatusErro, CircleShape))
            WayMark.NOW -> Box(Modifier.size(SQUARE).background(colors.onSurface))
            WayMark.OFF -> MsIcon(R.drawable.ic_ms_flag, 18.dp, line)
            // Wider than it is high for the numbers that do not fit a circle.
            WayMark.PLACE -> Box(
                Modifier.heightIn(min = NUMBER).widthIn(min = NUMBER).background(colors.primary, CircleShape), Alignment.Center,
            ) {
                Text(row.number.toString(), style = MaterialTheme.typography.labelLarge, color = colors.onPrimary, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun AllRow(column: Dp?, onAll: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = REauSpace.touch)
            .clickable(role = Role.Button, onClick = onAll).testTag("trip_way_all"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (column != null && column > 0.dp) Box(Modifier.width(column))
        Box(Modifier.width(SPINE).fillMaxHeight(), Alignment.Center) { Box(Modifier.fillMaxHeight().width(LINE).background(goldLine())) }
        Text(
            stringResource(R.string.trip_way_all), style = MaterialTheme.typography.labelLarge, color = goldLine(),
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
    }
}

/** How many places the card shows before the rider asks for all, and how many more come with each frame then. */
internal const val FIRST_PLACES = 10
private const val MORE_EACH_FRAME = 30

private val SPINE = 28.dp
private val LINE = 3.dp
private val DOT = 14.dp
private val SQUARE = 10.dp
private val NUMBER = 24.dp
private val END_HIGH = 40.dp
