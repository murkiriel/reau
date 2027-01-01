package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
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
 * waypoints too far from the path to be drawn. The pencil of a place opens its dialog ([TripWayDialog], by what [way] keeps). The first [FIRST_PLACES] are shown until the rider asks for all.
 */
@Composable
internal fun TripWayCard(ui: TripUi, way: TripWayState, modifier: Modifier = Modifier) {
    if (ui.stops.size > 0) Way(ui, way, modifier)
}

@Composable
private fun Way(ui: TripUi, way: TripWayState, modifier: Modifier) {
    val rows = placeRows(ui)
    var shown by remember(ui.trip.id) { mutableIntStateOf(if (way.all) PLACES_AGAIN else FIRST_PLACES) }
    // A few more at each frame: hundreds at once would hold the page.
    LaunchedEffect(way.all, rows.size) {
        while (way.all && shown < rows.size) {
            shown += MORE_EACH_FRAME
            withFrameNanos {}
        }
    }
    Column(modifier.fillMaxWidth().testTag("trip_way"), Arrangement.spacedBy(8.dp)) {
        WayTitle()
        val onWay = rows.take(minOf(shown, ui.stops.onWay.size))
        val off = rows.subList(ui.stops.onWay.size, maxOf(ui.stops.onWay.size, minOf(shown, rows.size)))
        WayRows(ui, onWay, off, way::open, if (shown < rows.size && !way.all) ({ way.all = true }) else null)
    }
}

@Composable
private fun goldLine(): Color = if (LocalREauDark.current) MaterialTheme.colorScheme.primary else OuroTextoNoClaro

@Composable
private fun WayTitle() {
    Row(
        Modifier.padding(horizontal = 4.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MsIcon(R.drawable.ic_ms_flag, 18.dp, goldLine())
        Text(
            stringResource(R.string.trip_way_title), style = MaterialTheme.typography.titleMedium.copy(fontFamily = Fraunces),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** The rows of the card: the places shown ([onWay], and [off] the way), the others of which wait for [onAll]. */
@Composable
private fun WayRows(ui: TripUi, onWay: List<WayRow>, off: List<WayRow>, onEdit: (TripStop) -> Unit, onAll: (() -> Unit)?) {
    val (start, end) = endRows(ui)
    val hours = (onWay + off + start + end).mapNotNull { it.hour }
    val shape = MaterialTheme.shapes.large
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val column = hourColumn(hours, maxWidth)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, hairline(0.18f), shape)
                .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        ) {
            WayLine(start, column, onEdit)
            onWay.forEach { WayLine(it, column, onEdit) }
            if (onAll != null) AllRow(column, onAll)
            WayLine(end, column, onEdit)
            if (off.isNotEmpty()) {
                Text(
                    stringResource(R.string.trip_way_off), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 4.dp).testTag("trip_way_off"),
                )
                off.forEach { WayLine(it, column, onEdit) }
            }
        }
    }
}

@Composable
private fun WayLine(row: WayRow, column: Dp?, onEdit: (TripStop) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val place = row.stop != null
    val title = row.title.ifEmpty { placeLabel(row.number) }
    // Read at once: the hour, the number, the name and the distance. The pencil stays apart, as what can be tapped does.
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (place) REauSpace.touch else END_HIGH).wayLine(row.mark, column, spineWide(), goldLine())
            .semantics(mergeDescendants = true) {}.testTag("trip_way_row"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WAY_GAP),
    ) {
        if (column != null && column > 0.dp) {
            Text(
                row.hour.orEmpty(), Modifier.width(column), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                textAlign = TextAlign.End,
            )
        }
        Spine(row)
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            val unnamed = place && row.title.isEmpty()
            Text(
                title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (unnamed) colors.onSurfaceVariant else colors.onSurface, modifier = Modifier.testTag("trip_way_name"),
            )
            val said = listOfNotNull(row.hour.takeIf { column == null }, row.far).joinToString(" · ")
            if (said.isNotEmpty()) {
                Text(said, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.testTag("trip_way_far"))
            }
        }
        row.stop?.let { stop ->
            val edit = stringResource(R.string.trip_way_edit, title)
            IconButton({ onEdit(stop) }, Modifier.size(REauSpace.touch).testTag("trip_way_edit")) {
                MsIcon(R.drawable.ic_ms_edit, 18.dp, colors.onSurfaceVariant, description = edit)
            }
        }
    }
}

/** The mark of a row on the line of the way. */
@Composable
private fun Spine(row: WayRow) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.width(spineWide()), Alignment.Center) {
        when (row.mark) {
            WayMark.START -> Box(Modifier.size(DOT).background(StatusSucesso, CircleShape))
            WayMark.END -> Box(Modifier.size(DOT).background(StatusErro, CircleShape))
            WayMark.NOW -> Box(Modifier.size(SQUARE).background(colors.onSurface))
            WayMark.OFF -> MsIcon(R.drawable.ic_ms_flag, 18.dp, goldLine())
            // Wider than it is high for the numbers that do not fit a circle.
            WayMark.PLACE -> Box(
                Modifier.heightIn(min = NUMBER * letters()).widthIn(min = NUMBER * letters()).background(colors.primary, CircleShape), Alignment.Center,
            ) {
                Text(row.number.toString(), style = MaterialTheme.typography.labelLarge, color = colors.onPrimary, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun AllRow(column: Dp?, onAll: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = REauSpace.touch).wayLine(null, column, spineWide(), goldLine())
            .clickable(role = Role.Button, onClick = onAll).testTag("trip_way_all"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WAY_GAP),
    ) {
        if (column != null && column > 0.dp) Box(Modifier.width(column))
        Box(Modifier.width(spineWide()))
        Text(
            stringResource(R.string.trip_way_all), style = MaterialTheme.typography.labelLarge, color = goldLine(),
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
    }
}

/** How much larger than usual the letters are, and what stands around them with it. */
@Composable
private fun letters(): Float = LocalDensity.current.fontScale.coerceAtLeast(1f)

/** The column of the line: as wide as the circle of a number of two digits asks for. */
@Composable
private fun spineWide(): Dp = SPINE * letters()

/** How many places the card shows before the rider asks for all, and how many more come with each frame then. */
internal const val FIRST_PLACES = 10
private const val MORE_EACH_FRAME = 4

/** How many are there at once when all had been asked for before the phone was turned or another page was seen, so that the page comes back where it was. */
private const val PLACES_AGAIN = 30

private val SPINE = 28.dp
private val DOT = 14.dp
private val SQUARE = 10.dp
private val NUMBER = 24.dp
private val END_HIGH = 40.dp
