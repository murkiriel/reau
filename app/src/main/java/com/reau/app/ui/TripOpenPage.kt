@file:Suppress("MatchingDeclarationName")

package com.reau.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripOffer
import com.reau.app.trips.TripOpened
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.hairline
import com.reau.app.ui.theme.REauSpace

/** What the page of an opened file shows: what was [opened], null while it is being read, and whether the chosen trips are being written ([keeping]). */
internal class TripOpenUi(val opened: TripOpened?, val numbers: TripNumbers, val today: Long, val keeping: Boolean = false)

/** Which of the [offers] of a file are taken: all of them, until the rider unmarks some. */
internal class TripPicking(private val offers: List<TripOffer>) {
    var left by mutableStateOf(emptySet<TripOffer>())
        private set

    val chosen: List<TripOffer> get() = offers.filterNot { it in left }

    fun toggle(offer: TripOffer) {
        left = if (offer in left) left - offer else left + offer
    }
}

/**
 * The page of a file that was opened or handed over: one trip to look at, or, of a file with several, their list with which to take, and each of them a tap away. At its foot "Don't import" and "Import": nothing of
 * the file is kept but by the second. [onClose] also answers the back gesture.
 */
@Composable
internal fun TripOpenPage(ui: TripOpenUi, onClose: () -> Unit, onImport: (List<TripOffer>) -> Unit) {
    AppTheme {
        val offers = ui.opened?.offers.orEmpty()
        var looked by remember(ui.opened) { mutableStateOf<TripOffer?>(null) }
        val picking = remember(ui.opened) { TripPicking(offers) }
        val several = offers.size > 1
        val back = { if (looked != null) looked = null else onClose() }
        BackHandler(onBack = back)
        Column(Modifier.fillMaxSize()) {
            val title = if (several && looked == null) R.string.trip_open_title_many else R.string.trip_open_title
            REauTopBar(stringResource(title), back, titleTag = "trip_open_title")
            Box(Modifier.fillMaxWidth().weight(1f)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("trip_open"),
                    Arrangement.spacedBy(14.dp),
                ) {
                    val one = looked ?: offers.singleOrNull()
                    when {
                        ui.opened == null -> Said(R.string.trip_open_reading, "trip_open_reading")
                        one != null -> TripOpenOne(one, ui)
                        else -> TripOpenList(ui, picking.left, picking::toggle) { looked = it }
                    }
                    if (ui.opened?.incomplete == true && looked == null) Said(R.string.trip_open_incomplete, "trip_open_incomplete")
                }
            }
            val chosen = picking.chosen
            if (ui.opened != null && looked == null) OpenFoot(several, chosen.size, ui.keeping, onClose) { onImport(chosen) }
            if (ui.opened == null || looked != null) Box(Modifier.navigationBarsPadding())
        }
    }
}

/** What is to be done, always in sight under what scrolls. */
@Composable
private fun OpenFoot(several: Boolean, chosen: Int, keeping: Boolean, onNo: () -> Unit, onYes: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = hairline(0.18f))
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(if (several) R.string.trip_open_note_many else R.string.trip_open_note), Modifier.fillMaxWidth().testTag("trip_open_note"),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            // Whoever brings the trips of another phone one by one would have them as received, adding up to nothing.
            Text(
                stringResource(R.string.trip_open_own, stringResource(R.string.trips_back), stringResource(R.string.trips_copy)),
                Modifier.fillMaxWidth().testTag("trip_open_own"),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                val tall = Modifier.heightIn(min = REauSpace.touch)
                OutlinedButton(onNo, tall.weight(1f).testTag("trip_open_no"), !keeping, MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.trip_open_no), textAlign = TextAlign.Center)
                }
                Button(onYes, tall.weight(YES_WIDE).testTag("trip_open_yes"), !keeping && chosen > 0, MaterialTheme.shapes.small) {
                    MsIcon(R.drawable.ic_ms_download, 20.dp, androidx.compose.material3.LocalContentColor.current)
                    val words = if (several) stringResource(R.string.trip_open_yes_many, chosen) else stringResource(R.string.trip_open_yes)
                    Text(words, Modifier.padding(start = 8.dp), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private const val YES_WIDE = 1.2f
