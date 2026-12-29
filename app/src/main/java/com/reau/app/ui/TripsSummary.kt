package com.reau.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.reau.app.ui.components.ButtonRow
import com.reau.app.ui.components.FieldRow
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.SegmentedRow
import com.reau.app.ui.components.SettingsGroup

/**
 * The trips on show added up, with what chooses them: how much of the calendar at a time and which part of it, and the words to look for once any of them has a name or a note. Then what can be done with them: the
 * ones on show can be shared, and all of them copied and erased, here and not under the last one, which with years of trips is far away.
 */
@Composable
internal fun TripsSummary(ui: TripsUi, actions: TripsKeptActions) {
    val all = ui.wish.span == TripSpan.ALL
    val none = ui.picked.trips.isEmpty()
    val whole = all && ui.wish.words.isBlank()
    val named = remember(ui.trips) { ui.trips.orEmpty().any { !it.note.isEmpty } }
    SettingsGroup(null, stringResource(R.string.trips_summary), buildList<@Composable () -> Unit> {
        add { SpanRow(ui.wish, actions.onWish) }
        if (!all && !none) add { PeriodRow(ui, actions.onWish) }
        // Words typed before the last name went are still looked for: they have to be in sight.
        if (named || ui.wish.words.isNotEmpty()) add { SearchRow(ui.wish, actions.onWish) }
        add { if (none) Said(R.string.trips_search_none, "trips_search_none") else SumRow(ui) }
        if (ui.toShare.isNotEmpty()) add {
            NavRow(stringResource(R.string.trip_share), actions.onShare, "trips_share", stringResource(R.string.trips_share_sub))
        }
        if (whole) add { TripsCopyRow(ui, actions) }
        // The copy may be the one to be left when they are gone: it has to be whole first.
        if (whole) add { TripEraseRow(TripErasing.ALL, enabled = !ui.copying, actions.onEraseAll) }
    })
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

/** What the trips on show come to; the room on the phone is that of all there are. */
@Composable
private fun SumRow(ui: TripsUi) {
    val sum = remember(ui.picked) { TripDays.sumOf(ui.picked.trips) }
    val room = if (ui.picked.trips.size == ui.trips?.size) stringResource(R.string.trips_space, ui.numbers.size(ui.bytes)) else null
    ButtonRow(tripsSum(sum, ui.numbers), room, "trips_total", null)
}
