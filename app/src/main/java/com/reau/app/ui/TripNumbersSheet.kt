package com.reau.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.ui.components.GroupLabel
import com.reau.app.ui.components.KpiIcon
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.REauSheet
import com.reau.app.ui.components.goldWord
import com.reau.app.ui.theme.REauSpace

/** [list] with the one at [from] one place further, [by] -1 or 1; as it was when there is no such place. */
internal fun <T> moved(list: List<T>, from: Int, by: Int): List<T> {
    val to = from + by
    if (from !in list.indices || to !in list.indices) return list
    return list.toMutableList().apply { add(to, removeAt(from)) }
}

/**
 * Which numbers the picture or the video ([video]) has and in which order: the ones [chosen], each with the arrows that move it and the button that takes it out, and the others under them, to be put in. One at least
 * stays and [TripKpi.MOST] at most go in, and a button that cannot be tapped says why. Arrows, and not only dragging, for who reads the screen by ear.
 */
@Composable
internal fun TripNumbersSheet(title: String, video: Boolean, chosen: List<TripKpi>, onPick: (List<TripKpi>) -> Unit, onDismiss: () -> Unit) {
    REauSheet(onDismiss, "trip_numbers_sheet") {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            GroupLabel(null, stringResource(if (video) R.string.trip_numbers_in_video else R.string.trip_numbers_in_picture), Modifier.padding(top = 8.dp))
            // Each row is its number's: what a screen reader has in hand goes with it when it is moved.
            for ((i, kpi) in chosen.withIndex()) key(kpi) { ChosenNumber(kpi, i, chosen, onPick) }
            if (chosen.size == 1) Why(R.string.trip_numbers_least, "trip_numbers_least")
            val others = TripKpi.all(video) - chosen.toSet()
            if (others.isNotEmpty()) GroupLabel(null, stringResource(R.string.trip_numbers_other), Modifier.padding(top = 8.dp))
            val full = chosen.size >= TripKpi.MOST
            if (full && others.isNotEmpty()) Why(R.string.trip_numbers_full, "trip_numbers_full")
            for (kpi in others) {
                key(kpi) {
                    NumberRow(kpi) {
                        val add = stringResource(R.string.trip_number_add, stringResource(kpi.label))
                        Act(R.drawable.ic_ms_add, add, "${kpi.tag}_add", !full) { onPick(chosen + kpi) }
                    }
                }
            }
            TextButton({ onPick(TripKpi.DEFAULT) }, Modifier.heightIn(min = REauSpace.touch).testTag("trip_numbers_default")) {
                Text(stringResource(R.string.trip_numbers_default), color = goldWord())
            }
        }
    }
}

@Composable
private fun ChosenNumber(kpi: TripKpi, i: Int, chosen: List<TripKpi>, onPick: (List<TripKpi>) -> Unit) {
    val name = stringResource(kpi.label)
    NumberRow(kpi) {
        // The first one goes no higher and the last no lower: their arrow stays, off, or what a screen reader has in hand would be gone.
        val up = stringResource(R.string.trip_number_up, name)
        Act(R.drawable.ic_ms_keyboard_arrow_up, up, "${kpi.tag}_up", i > 0) { onPick(moved(chosen, i, -1)) }
        val down = stringResource(R.string.trip_number_down, name)
        Act(R.drawable.ic_ms_keyboard_arrow_down, down, "${kpi.tag}_down", i < chosen.lastIndex) { onPick(moved(chosen, i, 1)) }
        Act(R.drawable.ic_ms_remove, stringResource(R.string.trip_number_remove, name), "${kpi.tag}_remove", chosen.size > 1) { onPick(chosen - kpi) }
    }
}

/** A number's icon and name, and its buttons at the right, or under them when the name would be squeezed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NumberRow(kpi: TripKpi, buttons: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth().testTag("${kpi.tag}_number"), Arrangement.End) {
        Row(Modifier.weight(1f).widthIn(min = 180.dp).heightIn(min = REauSpace.touch), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            KpiIcon(kpi.icon, filled = false)
            Text(stringResource(kpi.label), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        }
        Row(verticalAlignment = Alignment.CenterVertically) { buttons() }
    }
}

@Composable
private fun Act(@DrawableRes icon: Int, said: String, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(REauSpace.touch).testTag(tag), enabled = enabled) { MsIcon(icon, 24.dp, LocalContentColor.current, description = said) }
}

@Composable
private fun Why(@StringRes why: Int, tag: String) =
    Text(stringResource(why), Modifier.testTag(tag), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
