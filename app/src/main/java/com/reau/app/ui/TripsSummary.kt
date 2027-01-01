package com.reau.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripDays
import com.reau.app.trips.TripNote
import com.reau.app.trips.TripSpan
import com.reau.app.trips.TripWish
import com.reau.app.trips.TripsSum
import com.reau.app.ui.components.FieldRow
import com.reau.app.ui.components.GroupLabel
import com.reau.app.ui.components.KpiTile
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.SegmentedRow
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.kpiText

/**
 * The trips on show added up, the distance over all, and under it what chooses them: the words to look for, once any of them has a name or a note, and how much of the calendar at a time and which part of it.
 */
@Composable
internal fun TripsSummary(ui: TripsUi, actions: TripsKeptActions) {
    val all = ui.wish.span == TripSpan.ALL
    val none = ui.picked.trips.isEmpty()
    val named = remember(ui.trips) { ui.trips.orEmpty().any { !it.note.isEmpty } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GroupLabel(null, stringResource(R.string.trips_summary))
        Numbers(remember(ui.picked) { TripDays.sumOf(ui.picked.trips) }, ui.numbers)
        SettingsGroup(null, null, buildList<@Composable () -> Unit> {
            // Words typed before the last name went are still looked for: they have to be in sight.
            if (named || ui.wish.words.isNotEmpty()) add { SearchRow(ui.wish, actions.onWish) }
            // What the words did not find is said right under them: at the foot of the group it is behind the keyboard while they are typed.
            val noneOfWords = none && ui.wish.words.isNotEmpty()
            if (noneOfWords) add { Said(R.string.trips_search_none, "trips_search_none") }
            add { SpanRow(ui.wish, actions.onWish) }
            if (!all && !none) add { PeriodRow(ui, actions.onWish) }
            if (none && !noneOfWords) add { Said(R.string.trips_search_none, "trips_search_none") }
        })
    }
}

/** The distance, large, and beside it how many trips and how long; one under the other where there is no room for two columns. */
@Composable
private fun Numbers(sum: TripsSum, numbers: TripNumbers) {
    val distance = numbers.distance(sum.meters)
    val count: @Composable (Modifier) -> Unit = { modifier ->
        val label = stringResource(if (sum.count == 1) R.string.trips_kpi_trip else R.string.trips_kpi_trips)
        KpiTile(R.drawable.ic_ms_map, "${sum.count}", label, "trips_kpi_count", modifier)
    }
    val time: @Composable (Modifier) -> Unit = { modifier ->
        KpiTile(R.drawable.ic_kpi_stopwatch, tripTime(sum.ms), stringResource(R.string.trips_kpi_time), "trips_kpi_time", modifier)
    }
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= TWO_SIDES * scale) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Distance(distance, Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                    count(Modifier.fillMaxWidth())
                    time(Modifier.fillMaxWidth())
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Distance(distance, Modifier.fillMaxWidth())
                count(Modifier.fillMaxWidth())
                time(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Distance(value: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.background(colors.primary, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {}.testTag("trips_kpi_distance"),
        Arrangement.SpaceBetween,
    ) {
        MsIcon(R.drawable.ic_kpi_road, 30.dp, colors.onPrimary)
        Column {
            Text(kpiText(value), style = MaterialTheme.typography.displaySmall, color = colors.onPrimary)
            Text(stringResource(R.string.trips_kpi_distance), style = MaterialTheme.typography.bodyMedium, color = colors.onPrimary)
        }
    }
}

@Composable
private fun SpanRow(wish: TripWish, onWish: (TripWish) -> Unit) {
    val options = TripSpan.entries.map { stringResource(nameOf(it)) to "trips_span_${it.ordinal}" }
    SegmentedRow(stringResource(R.string.trips_period), options, wish.span.ordinal, { onWish(wish.copy(span = TripSpan.entries[it])) }, tag = "trips_span")
}

@StringRes
private fun nameOf(span: TripSpan): Int = when (span) {
    TripSpan.WEEK -> R.string.trips_week
    TripSpan.MONTH -> R.string.trips_month
    TripSpan.YEAR -> R.string.trips_year
    TripSpan.ALL -> R.string.trips_all
}

/** The name of the period between the ways to the ones beside it. A screen reader says it again when it changes. */
@Composable
private fun PeriodRow(ui: TripsUi, onWish: (TripWish) -> Unit) {
    fun go(day: Long) = onWish(ui.wish.copy(day = day))
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        StepButton(R.drawable.ic_ms_keyboard_arrow_left, R.string.trips_before, "trips_before", ui.picked.before, ::go)
        Text(
            tripPeriod(ui.picked.days, ui.wish.span), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }.testTag("trips_period"),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center,
        )
        StepButton(R.drawable.ic_ms_keyboard_arrow_right, R.string.trips_after, "trips_after", ui.picked.after, ::go)
    }
}

@Composable
private fun StepButton(@DrawableRes icon: Int, @StringRes name: Int, tag: String, day: Long?, onDay: (Long) -> Unit) {
    IconButton({ day?.let(onDay) }, Modifier.size(48.dp).testTag(tag), enabled = day != null) {
        MsIcon(icon, 28.dp, LocalContentColor.current, description = stringResource(name))
    }
}

@Composable
private fun SearchRow(wish: TripWish, onWish: (TripWish) -> Unit) {
    fun look(words: String) = onWish(wish.copy(words = TripNote.cut(words, TripNote.NAME_MOST)))
    FieldRow(stringResource(R.string.trips_search), wish.words, ::look, "trips_search", onDone = {})
}

/** From this width on, with letters of the usual size, the distance has the other two beside it. */
private val TWO_SIDES = 300.dp
