package com.reau.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripsSum
import com.reau.app.ui.components.ActionsRow
import com.reau.app.ui.components.ButtonRow
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.PickSheet
import com.reau.app.ui.components.PickerRow
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.SwitchRow
import com.reau.app.ui.components.textColor
import com.reau.app.ui.theme.REauSpace

/** The file that a trip goes in. */
internal enum class TripFile(val tag: String) { PICTURE("trip_picture"), VIDEO("trip_video"), GPX("trip_gpx") }

/** The picture of a trip as others will get it, all that is written on it ([said]), and the name of its file. */
internal class TripPicture(val image: Bitmap, val said: String, val fileName: String)

/** What the page "Compartilhar ou salvar" shows, of one trip or of several. */
internal data class TripShareUi(
    val numbers: TripNumbers,
    /** The distance hidden at the two ends: which one of [TripNumbers.nearby], counted from 1, or 0 for none. */
    val hiding: Int,
    val speeds: Boolean = true,
    /** What was made with the two above; null while it is being made. */
    val picture: TripPicture? = null,
    /** How far the trip goes in what is shared and how far it went, with a distance to hide and one trip alone; null otherwise. */
    val kept: Pair<String, String>? = null,
    /** With this distance nothing is left to be seen. */
    val nothing: Boolean = false,
    /** A file is being written. */
    val busy: Boolean = false,
    /** What several trips come to; null for one alone. They go in a GPX file, and have no picture. */
    val several: TripsSum? = null,
    /** How many of them are not in the last file, for having nothing left to be seen. */
    val left: Int = 0,
    /** How much of the video is made, in hundredths; null while none is being made. */
    val making: Int? = null,
    /** What is to go is still being looked at: nothing may leave yet. */
    val checking: Boolean = false,
    /** Some place of what is to go had the bike a long while ([com.reau.app.trips.TripSeen.hasLongStop]). */
    val longStop: Boolean = false,
    /** Whether the video in three dimensions goes around the path; null when the video is not in three dimensions. */
    val moving: Boolean? = null,
    val fullHd: Boolean = false,
    /** The size of the video that was just made, when it is smaller than wished; null when it is not. */
    val smaller: String? = null,
)

/** What a tap on the page asks for. */
@Suppress("LongParameterList") // one for each thing that can be tapped
internal class TripShareActions(
    val onBack: () -> Unit = {},
    val onHide: (Int) -> Unit = {},
    val onSpeeds: (Boolean) -> Unit = {},
    val onSend: (TripFile) -> Unit = {},
    val onSave: (TripFile) -> Unit = {},
    /** The video being made is not wanted. */
    val onCancel: () -> Unit = {},
    val onMoving: (Boolean) -> Unit = {},
    val onFullHd: (Boolean) -> Unit = {},
)

/** The page itself, drawn from [ui] alone: what the path may give away with the distance to hide, the picture as others will get it, and the GPX file; the picture beside the rest when there is room for the two. */
@Composable
internal fun TripSharePage(ui: TripShareUi, actions: TripShareActions = TripShareActions(), snackbar: SnackbarHostState = remember { SnackbarHostState() }) {
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.trip_share), actions.onBack, titleTag = "trip_share_title")
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val beside = maxWidth >= TWO_COLUMNS && ui.several == null
                val highest = maxHeight * if (beside) PICTURE_BESIDE else PICTURE_PART
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (beside) {
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            PictureGroup(ui, actions, highest, Modifier.weight(1f))
                            Column(Modifier.weight(1f), Arrangement.spacedBy(18.dp)) {
                                HidingGroup(ui, actions.onHide)
                                VideoGroup(ui, actions)
                                GpxGroup(ui, actions)
                            }
                        }
                    } else {
                        HidingGroup(ui, actions.onHide)
                        if (ui.several == null) PictureGroup(ui, actions, highest)
                        if (ui.several == null) VideoGroup(ui, actions)
                        GpxGroup(ui, actions)
                    }
                }
                TripSnackbar(snackbar)
            }
        }
    }
}

/** What the path may give away, and how much of its two ends to keep to oneself. */
@Composable
private fun HidingGroup(ui: TripShareUi, onHide: (Int) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.trip_hide)
    val distances = listOf(stringResource(R.string.trip_hide_none)) + ui.numbers.nearby.map { it.second }
    val sub = when {
        ui.several != null -> stringResource(R.string.trips_hide_all)
        else -> ui.kept?.let { (shown, whole) -> stringResource(R.string.trip_hide_kept, shown, whole) }
    }
    SettingsGroup(null, null, buildList<@Composable () -> Unit> {
        add { Said(R.string.trip_share_warning, "trip_share_warning", StatusKind.CONNECTING.textColor()) }
        add { PickerRow(title, distances[ui.hiding], { picking = true }, "trip_hide", sub, info = Info(title, stringResource(R.string.trip_hide_info))) }
        if (ui.longStop) add { Said(R.string.trip_share_long_stop, "trip_share_long_stop", StatusKind.CONNECTING.textColor()) }
    })
    if (picking) {
        val options = distances.mapIndexed { i, distance -> distance to "trip_hide_$i" }
        PickSheet(title, options, ui.hiding, onPick = { picking = false; onHide(it) }, onDismiss = { picking = false })
    }
}

@Composable
private fun PictureGroup(ui: TripShareUi, actions: TripShareActions, highest: Dp, modifier: Modifier = Modifier) {
    SettingsGroup(null, stringResource(R.string.trip_picture), listOf(
        { if (ui.nothing) Said(R.string.trip_hide_nothing, "trip_hide_nothing") else Preview(ui.picture, highest) },
        { SwitchRow(stringResource(R.string.trip_picture_speeds), ui.speeds, actions.onSpeeds, "trip_picture_speeds") },
        { OutRow(TripFile.PICTURE, ready = ui.picture != null && !ui.nothing && !ui.busy && !ui.checking, actions) },
    ), modifier)
}

/**
 * The video has what the picture has, by the same two choices above, and two of its own; while it is being made, how far it is and the way to give it up take the place of them all.
 */
@Composable
private fun VideoGroup(ui: TripShareUi, actions: TripShareActions) {
    val making = ui.making
    SettingsGroup(null, stringResource(R.string.trip_video), buildList<@Composable () -> Unit> {
        if (making == null) {
            ui.moving?.let { moving ->
                add { SwitchRow(stringResource(R.string.trip_video_moving), moving, actions.onMoving, "trip_video_moving", enabled = !ui.busy) }
            }
            add {
                val sub = stringResource(R.string.trip_video_full_sub)
                SwitchRow(stringResource(R.string.trip_video_full), ui.fullHd, actions.onFullHd, "trip_video_full", sub, enabled = !ui.busy)
            }
            add {
                OutRow(TripFile.VIDEO, ready = ui.picture != null && !ui.busy && !ui.nothing && !ui.checking, actions, stringResource(R.string.trip_video_sub))
            }
            ui.smaller?.let { size ->
                add { Said(stringResource(R.string.trip_video_smaller, size), "trip_video_smaller", StatusKind.CONNECTING.textColor()) }
            }
        } else {
            add {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.trip_video_making, making), Modifier.testTag("trip_video_making"), style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator({ making / WHOLE }, Modifier.fillMaxWidth())
                    TextButton(actions.onCancel, Modifier.heightIn(min = REauSpace.touch).testTag("trip_video_cancel")) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        }
    })
}

@Composable
private fun GpxGroup(ui: TripShareUi, actions: TripShareActions) {
    SettingsGroup(null, stringResource(R.string.trip_gpx), buildList<@Composable () -> Unit> {
        ui.several?.let { sum -> add { ButtonRow(tripsSum(sum, ui.numbers), null, "trips_share_sum", null) } }
        add { OutRow(TripFile.GPX, ready = !ui.nothing && !ui.busy && !ui.checking, actions, stringResource(R.string.trip_gpx_sub)) }
        // One alone is there at once; years of them take a while.
        if (ui.several != null && (ui.busy || ui.checking)) add { Said(R.string.headline_preparing, "trips_share_busy") }
        if (ui.left > 0) add { Said(pluralStringResource(R.plurals.trips_left_out, ui.left, ui.left), "trips_left_out") }
    })
}

/** The two ways out of [file]. */
@Composable
private fun OutRow(file: TripFile, ready: Boolean, actions: TripShareActions, sub: String? = null) {
    val send = RowAction(stringResource(R.string.share_title), "${file.tag}_send", R.drawable.ic_ms_share, enabled = ready) { actions.onSend(file) }
    val save = RowAction(stringResource(R.string.wallpaper_save), "${file.tag}_save", enabled = ready) { actions.onSave(file) }
    ActionsRow(null, listOf(send, save), sub, file.tag)
}

/** The picture as it will go; while it is being made its place is kept, or the page would jump. */
@Composable
private fun Preview(picture: TripPicture?, highest: Dp) {
    Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
        val place = Modifier.heightIn(max = highest).aspectRatio(TripCard.WIDE / TripCard.HIGH).clip(MaterialTheme.shapes.small)
        if (picture == null) {
            Box(place.background(MaterialTheme.colorScheme.background))
        } else {
            val image = remember(picture) { picture.image.asImageBitmap() }
            Image(image, stringResource(R.string.trip_picture_said, picture.said), place.testTag("trip_picture_preview"))
        }
    }
}

/** From this width on, the picture and the rest go side by side. */
private val TWO_COLUMNS = 600.dp

/** The picture takes no more than this part of the window's height, so that it is seen whole, and with it what comes after it. */
private const val PICTURE_PART = 0.6f
private const val PICTURE_BESIDE = 0.85f
private const val WHOLE = 100f
