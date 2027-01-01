@file:Suppress("MatchingDeclarationName")

package com.reau.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.ui.platform.LocalDensity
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
                    if (looked == null) ui.opened?.let { OpenEnd(it) }
                }
            }
            val chosen = picking.chosen
            if (ui.opened != null && looked == null) OpenFoot(several, chosen.size, ui.keeping, onClose) { onImport(chosen) }
            if (ui.opened == null || looked != null) Box(Modifier.navigationBarsPadding())
        }
    }
}

/** The last lines of what scrolls. */
@Composable
private fun OpenEnd(opened: TripOpened) {
    if (opened.incomplete) Said(R.string.trip_open_incomplete, "trip_open_incomplete")
    if (openOwnScrolls(LocalDensity.current.fontScale)) OwnLine()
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
            if (!openOwnScrolls(LocalDensity.current.fontScale)) OwnLine()
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val yes = @Composable { modifier: Modifier -> YesButton(if (several) chosen else null, !keeping && chosen > 0, onYes, modifier) }
                if (openStacked(maxWidth.value, LocalDensity.current.fontScale)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        yes(Modifier.fillMaxWidth())
                        NoButton(!keeping, onNo, Modifier.fillMaxWidth())
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        NoButton(!keeping, onNo, Modifier.weight(1f))
                        yes(Modifier.weight(YES_WIDE))
                    }
                }
            }
        }
    }
}

/** Whoever brings the trips of another phone one by one would have them as received, adding up to nothing. */
@Composable
private fun OwnLine() = Text(
    stringResource(R.string.trip_open_own, stringResource(R.string.trips_back), stringResource(R.string.trips_copy)),
    Modifier.fillMaxWidth().testTag("trip_open_own"),
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
)

@Composable
private fun NoButton(ready: Boolean, onNo: () -> Unit, modifier: Modifier) =
    OutlinedButton(onNo, modifier.heightIn(min = REauSpace.touch).testTag("trip_open_no"), ready, MaterialTheme.shapes.small) {
        Text(stringResource(R.string.trip_open_no), textAlign = TextAlign.Center)
    }

/** [count]: how many are to be imported, of a file with several. */
@Composable
private fun YesButton(count: Int?, ready: Boolean, onYes: () -> Unit, modifier: Modifier) =
    Button(onYes, modifier.heightIn(min = REauSpace.touch).testTag("trip_open_yes"), ready, MaterialTheme.shapes.small) {
        MsIcon(R.drawable.ic_ms_download, 20.dp, LocalContentColor.current)
        val words = if (count != null) stringResource(R.string.trip_open_yes_many, count) else stringResource(R.string.trip_open_yes)
        Text(words, Modifier.padding(start = 8.dp), textAlign = TextAlign.Center)
    }

/** As [outStacked], from a little wider: with "large" letters a 360 dp phone still broke a German word of these. Whether the two buttons go one over the other in a foot [widthDp] wide, with letters [fontScale] times theirs. */
internal fun openStacked(widthDp: Float, fontScale: Float): Boolean = widthDp < OPEN_BESIDE * fontScale

/** Whether the foot has no room for all of its lines, however wide it is: with letters this large ([fontScale]) it would take half of the screen. */
internal fun openOwnScrolls(fontScale: Float): Boolean = fontScale >= LARGE_LETTERS

private const val OPEN_BESIDE = 260f

/** "Large" in Android's settings. */
private const val LARGE_LETTERS = 1.3f
private const val YES_WIDE = 1.2f
