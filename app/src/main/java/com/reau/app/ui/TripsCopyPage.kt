package com.reau.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripEntry
import com.reau.app.ui.components.KpiIcon
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.theme.REauSpace

/**
 * With two motorcycles or more: the [name] of the one in use, how many trips are [mine] (its own, none received), how many there are in [all], of every motorcycle and received, and whether a place is kept for it.
 */
internal data class TripsCopyMoto(val name: String, val mine: Int, val all: Int, val hasSpot: Boolean, val number: Int = 0, val erasing: Boolean = false) {
    override fun toString(): String = "TripsCopyMoto"
}

/** What the page "Cópia dos trajetos" shows. */
internal data class TripsCopyUi(
    /** All the trips there are, not only the ones on show; with [moto], the ones of the list of that motorcycle. */
    val trips: Int,
    /** How many of them may be shared now: not one that is not over, nor one that cannot be read. */
    val toShare: Int,
    /** There is a place kept for "Onde estacionei", which goes only with all the trips. */
    val hasSpot: Boolean,
    /** How much of each end of a trip is hidden in what is shared, as said. */
    val hidden: String,
    /** What they take on the phone, as said; null while there are none. */
    val room: String? = null,
    val busy: TripsBusy? = null,
    val moto: TripsCopyMoto? = null,
) {
    /** Some of the trips can be read, so what keeps them from being shared passes. */
    var readable = true
        private set

    constructor(
        trips: List<TripEntry>, toShare: Int, hasSpot: Boolean, hidden: String, room: String?, busy: TripsBusy?, moto: TripsCopyMoto? = null,
    ) : this(trips.size, toShare, hasSpot, hidden, room, busy, moto) {
        readable = trips.isEmpty() || trips.any { it.readable }
        onlyReceived = trips.isNotEmpty() && trips.all { it.received }
    }

    /** All there are came from others: none of them goes with "Share all". */
    private var onlyReceived = false

    /** Also with no trips and only the place where the bike was left; never while they are being read or written. */
    val canErase: Boolean get() = (saved > 0 || hasSpot) && idle

    /** Nothing is being read, written or erased. */
    val idle: Boolean get() = busy == null && moto?.erasing != true

    /** The motorcycle's own trips, or its place, may be erased. */
    val canEraseMoto: Boolean get() = moto != null && (moto.mine > 0 || moto.hasSpot) && idle

    /** What a saved copy takes: every trip, of every motorcycle. */
    val saved: Int get() = moto?.all ?: trips

    /** What is said of sharing them: why not, when they cannot be. */
    val shareSays: Int
        get() = when {
            trips == 0 -> if (moto == null) R.string.trips_copy_none else R.string.moto_none_mine
            toShare > 0 -> R.string.trips_share_sub
            onlyReceived -> R.string.trips_share_received
            readable -> R.string.trip_share_later
            else -> R.string.trips_share_unreadable
        }
}

/** What is being done, and how many trips it has gone through. */
internal data class TripsBusy(val work: TripsWork, val done: Int = 0) {
    /** Of how many, when that is known: what a file has is not. */
    fun of(ui: TripsCopyUi): Int? = when (work) {
        TripsWork.SAVING -> ui.saved
        TripsWork.SHARING -> ui.toShare
        TripsWork.RESTORING -> null
    }
}

/** What the trips take on the phone, as [said] by the size; null while there are none. */
internal fun roomSaid(kept: Pair<List<TripEntry>, Long>?, said: (Long) -> String): String? = kept?.takeIf { it.first.isNotEmpty() }?.let { said(it.second) }

/** What a tap on it asks for. */
internal class TripsCopyActions(
    val onBack: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onRestore: () -> Unit = {},
    /** Every trip goes; the page has asked already. */
    val onEraseAll: () -> Unit = {},
    /** Those of the motorcycle of this number alone go; the page has asked already. */
    val onEraseMoto: (Int) -> Unit = {},
)

/** The page itself, drawn from [ui] alone: all the trips go to a file and come back from one, and here they are erased. */
@Composable
internal fun TripsCopyPage(ui: TripsCopyUi, actions: TripsCopyActions, snackbar: SnackbarHostState = remember { SnackbarHostState() }) {
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.trips_copy), actions.onBack, titleTag = "trips_copy_title")
            Box(Modifier.fillMaxWidth().weight(1f)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp).testTag("trips_copy_list"),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    ui.busy?.let { Working(it, ui) }
                    Ways(ui, actions)
                    Erasing(ui, actions)
                    ui.room?.let {
                        Text(
                            stringResource(R.string.trips_space, it), Modifier.padding(horizontal = 4.dp).testTag("trips_space"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                TripSnackbar(snackbar)
            }
        }
    }
}

@Composable
private fun Working(busy: TripsBusy, ui: TripsCopyUi) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(8.dp)) {
        val said = busy.of(ui)?.let { stringResource(R.string.trips_working, busy.done, it) } ?: stringResource(R.string.trips_working_restore, busy.done)
        // A screen reader is told that it began, and not of each trip.
        val told = Modifier.semantics { if (busy.done == 0) liveRegion = LiveRegionMode.Polite }
        Text(said, told.testTag("trips_working"), style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

/** The three ways: each says why when it cannot be taken. A file that tells where the rider lives asks first. */
@Composable
private fun Ways(ui: TripsCopyUi, actions: TripsCopyActions) {
    var asking by rememberSaveable { mutableStateOf<TripsWork?>(null) }
    val idle = ui.idle
    SettingsGroup(null, null, listOf<@Composable () -> Unit>(
        {
            val sub = when {
                ui.saved == 0 -> stringResource(R.string.trips_copy_none)
                ui.moto == null -> stringResource(R.string.trips_save_sub)
                // The copy takes more than the list shows: it says how many.
                else -> pluralStringResource(R.plurals.moto_save_all, ui.saved, ui.saved)
            }
            Way(R.drawable.ic_ms_folder_managed, R.string.trips_save, sub, idle && ui.saved > 0, "trips_save") { asking = TripsWork.SAVING }
        },
        {
            val ofMoto = ui.moto != null && ui.toShare > 0
            val sub = if (ofMoto) pluralStringResource(R.plurals.moto_share_mine, ui.toShare, ui.toShare) else stringResource(ui.shareSays)
            Way(R.drawable.ic_ms_share, R.string.share_title, sub, idle && ui.toShare > 0, "trips_share") { asking = TripsWork.SHARING }
        },
        { Way(R.drawable.ic_ms_restart_alt, R.string.trips_back, stringResource(R.string.trips_restore_sub), idle, "trips_restore", actions.onRestore) },
    ))
    when (asking) {
        TripsWork.SAVING -> {
            val text = stringResource(R.string.trips_copy_text)
            Ask(R.string.trips_save, text, R.string.wallpaper_save, "trips_save_yes", { asking = null }, actions.onSave)
        }
        TripsWork.SHARING -> {
            val text = "${stringResource(R.string.trips_share_text, ui.hidden)}\n\n${stringResource(R.string.trip_share_warning)}"
            Ask(R.string.share_title, text, R.string.share_title, "trips_share_yes", { asking = null }, actions.onShare)
        }
        else -> Unit
    }
}

@Composable
private fun Ask(@StringRes title: Int, text: String, @StringRes yes: Int, tag: String, onClose: () -> Unit, onYes: () -> Unit) {
    TripAsking(title, text, onClose) {
        Button({ onClose(); onYes() }, Modifier.heightIn(min = REauSpace.touch).testTag(tag), shape = MaterialTheme.shapes.small) { Text(stringResource(yes)) }
    }
}

@Composable
private fun Way(@DrawableRes icon: Int, @StringRes title: Int, sub: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    Line(stringResource(title), sub, enabled, tag, onClick) { KpiIcon(icon, filled = false) }
}

@Composable
private fun Line(title: String, sub: String, enabled: Boolean, tag: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = REauSpace.touch).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp).testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.alpha(if (enabled) 1f else DIMMED)) { icon() }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

/**
 * Also with no trips and only the place where the bike was left: erasing a trip at a time does not take it. With two motorcycles or more there are two ways, each saying exactly what goes: the ones of the motorcycle in
 * use, and the ones of all of them.
 */
@Composable
private fun Erasing(ui: TripsCopyUi, actions: TripsCopyActions) {
    val moto = ui.moto
    if (moto == null) {
        val some = ui.trips > 0 || ui.hasSpot
        EraseLine(
            stringResource(TripErasing.ALL.label), stringResource(if (some) R.string.trips_erase_sub else R.string.trips_erase_none),
            ui.canErase, TripErasing.ALL.tag, stringResource(TripErasing.ALL.question), stringResource(TripErasing.ALL.text), actions.onEraseAll,
        )
        return
    }
    EraseLine(
        stringResource(R.string.moto_erase_mine), pluralStringResource(R.plurals.moto_erase_mine_sub, moto.mine, moto.mine, moto.name), ui.canEraseMoto,
        "trips_erase_moto", stringResource(R.string.moto_erase_mine_ask), pluralStringResource(R.plurals.moto_erase_mine_text, moto.mine, moto.mine, moto.name),
        { actions.onEraseMoto(moto.number) }, of = moto.number,
    )
    EraseLine(
        stringResource(R.string.moto_erase_all), pluralStringResource(R.plurals.moto_erase_all_sub, moto.all, moto.all), ui.canErase, TripErasing.ALL.tag,
        stringResource(R.string.moto_erase_all_ask), pluralStringResource(R.plurals.moto_erase_all_text, moto.all, moto.all), actions.onEraseAll,
    )
}

@Composable
private fun EraseLine(title: String, sub: String, enabled: Boolean, tag: String, question: String, words: String, onErase: () -> Unit, of: Int = 0) {
    // The question is about the motorcycle it was asked of: another one in use closes it, and nothing of it is erased.
    var askedOf by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(of) { if (askedOf != of) askedOf = null }
    val error = MaterialTheme.colorScheme.error
    SettingsGroup(null, null, listOf({
        Line(title, sub, enabled, tag, { askedOf = of }) {
            Box(
                Modifier.size(40.dp).border(BorderStroke(1.dp, error), RoundedCornerShape(12.dp)), Alignment.Center,
            ) { MsIcon(R.drawable.ic_ms_delete, 24.dp, error) }
        }
    }))
    if (askedOf == of) {
        EraseDialog(question, words, onCancel = { askedOf = null }) {
            askedOf = null
            onErase()
        }
    }
}

private const val DIMMED = 0.4f
