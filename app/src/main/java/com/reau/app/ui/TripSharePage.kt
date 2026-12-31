package com.reau.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.InfoButton
import com.reau.app.ui.components.KpiIcon
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.PickSheet
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.Segment
import com.reau.app.ui.components.SegmentRow
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.SwitchRow
import com.reau.app.ui.components.goldWord
import com.reau.app.ui.components.textColor
import com.reau.app.ui.theme.REauSpace

/** The file that a trip goes in. */
internal enum class TripFile(val tag: String) { PICTURE("trip_picture"), VIDEO("trip_video"), GPX("trip_gpx") }

/** The picture of a trip as others will get it, all that is written on it ([said]), and the name of its file. */
internal class TripPicture(val image: Bitmap, val said: String, val fileName: String)

/** How the picture and the video are wanted, as the page shows it. */
internal data class TripShareLook(
    /** The drawing was chosen in three dimensions. */
    val solid: Boolean = false,
    /** There are altitudes enough for that; null while the trip is being read. */
    val rises: Boolean? = null,
    val light: Boolean = false,
    /** Whether the video in three dimensions goes around the path. */
    val moving: Boolean = true,
    val fullHd: Boolean = false,
    /** The numbers of the kind on show, in their order. */
    val numbers: List<TripKpi> = TripKpi.DEFAULT,
)

/** What is said of the GPX file of one trip: its name when it has one, the name of the file, how far and how long. */
internal data class TripFileCard(val called: String, val fileName: String, val distance: String, val time: String)

/** What the page "Compartilhar ou salvar" shows. */
internal data class TripShareUi(
    val numbers: TripNumbers,
    /** The distance hidden at the two ends: which one of [TripNumbers.nearby], counted from 1, or 0 for none. */
    val hiding: Int,
    /** The picture, or a still of the video, as [kind] is; null while it is being made. */
    val picture: TripPicture? = null,
    /** How far the trip goes in what is shared and how far it went, with a distance to hide; null otherwise. */
    val kept: Pair<String, String>? = null,
    /** With this distance nothing is left to be seen. */
    val nothing: Boolean = false,
    /** A file is being written. */
    val busy: Boolean = false,
    /** How much of the video is made, in hundredths; null while none is being made. */
    val making: Int? = null,
    /** What is to go is still being looked at: nothing may leave yet. */
    val checking: Boolean = false,
    /** Some place of what is to go had the bike a long while ([com.reau.app.trips.TripSeen.hasLongStop]). */
    val longStop: Boolean = false,
    /** The size of the video that was just made, when it is smaller than wished; null when it is not. */
    val smaller: String? = null,
    /** What is on show. */
    val kind: TripFile = TripFile.PICTURE,
    /** Null while the trip is being read, and when nothing of it is left to be seen. */
    val file: TripFileCard? = null,
    val look: TripShareLook = TripShareLook(),
) {
    /** The button of [kind] may be tapped. */
    val ready: Boolean get() = !nothing && !busy && !checking && when (kind) {
        TripFile.PICTURE -> picture != null
        TripFile.VIDEO -> file != null
        TripFile.GPX -> true
    }
}

/** What a tap on the page asks for. */
@Suppress("LongParameterList") // one for each thing that can be tapped
internal class TripShareActions(
    val onBack: () -> Unit = {},
    val onHide: (Int) -> Unit = {},
    val onSend: (TripFile) -> Unit = {},
    val onSave: (TripFile) -> Unit = {},
    /** The video being made is not wanted. */
    val onCancel: () -> Unit = {},
    val onMoving: (Boolean) -> Unit = {},
    val onFullHd: (Boolean) -> Unit = {},
    val onKind: (TripFile) -> Unit = {},
    val onSolid: (Boolean) -> Unit = {},
    val onLight: (Boolean) -> Unit = {},
    val onNumbers: (List<TripKpi>) -> Unit = {},
)

/**
 * The page itself, drawn from [ui] alone: which of the three files is wanted, what it looks like as others will get it, its own choices, what the path may give away with the distance to hide, and the two ways out, which stay
 * at the bottom whatever is scrolled. What is shown goes beside the rest when there is room for the two.
 */
@Composable
internal fun TripSharePage(ui: TripShareUi, actions: TripShareActions = TripShareActions(), snackbar: SnackbarHostState = remember { SnackbarHostState() }) {
    // Kept up here: the options change place when the phone turns, and what they opened stays open.
    var pickingNumbers by rememberSaveable { mutableStateOf(false) }
    var pickingHiding by rememberSaveable { mutableStateOf(false) }
    val opens = TripSheetsOpen({ pickingNumbers = true }, { pickingHiding = true })
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.trip_share), actions.onBack, titleTag = "trip_share_title")
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val beside = maxWidth >= TWO_COLUMNS && ui.kind != TripFile.GPX
                val highest = maxHeight * if (beside) PICTURE_BESIDE else PICTURE_PART
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    KindSelector(ui.kind, actions.onKind)
                    if (beside) {
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Box(Modifier.weight(1f)) { TripPreview(ui, highest) }
                            Column(Modifier.weight(1f), Arrangement.spacedBy(14.dp)) {
                                Options(ui, actions, opens.numbers)
                                HidingGroup(ui, opens.hiding)
                            }
                        }
                    } else {
                        if (ui.kind == TripFile.GPX) TripFileShown(ui) else TripPreview(ui, highest)
                        Options(ui, actions, opens.numbers)
                        HidingGroup(ui, opens.hiding)
                    }
                }
                TripSnackbar(snackbar)
            }
            OutBar(ui, actions)
        }
        if (pickingNumbers && ui.kind != TripFile.GPX) {
            TripNumbersSheet(stringResource(ui.kind.numbersTitle), ui.kind == TripFile.VIDEO, ui.look.numbers, actions.onNumbers) { pickingNumbers = false }
        }
        if (pickingHiding) {
            val options = hidingDistances(ui).mapIndexed { i, distance -> distance to "trip_hide_$i" }
            val pick: (Int) -> Unit = { pickingHiding = false; actions.onHide(it) }
            PickSheet(stringResource(R.string.trip_hide), options, ui.hiding, onPick = pick, onDismiss = { pickingHiding = false })
        }
    }
}

/** Picture, video or GPX file: one at a time, and only what is of it is under this. */
@Composable
private fun KindSelector(kind: TripFile, onKind: (TripFile) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).border(1.dp, colors.outlineVariant, shape)) {
        for ((file, label) in listOf(TripFile.PICTURE to R.string.trip_picture, TripFile.VIDEO to R.string.trip_video, TripFile.GPX to R.string.trip_gpx)) {
            val chosen = file == kind
            Box(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = REauSpace.touch).background(if (chosen) colors.primary else colors.background)
                    .selectable(chosen, role = Role.Tab) { onKind(file) }.padding(horizontal = 6.dp, vertical = 8.dp).testTag("trip_kind_${file.tag}"),
                Alignment.Center,
            ) {
                val ink = if (chosen) colors.onPrimary else colors.onBackground
                Text(stringResource(label), style = MaterialTheme.typography.titleSmall, color = ink, textAlign = TextAlign.Center)
            }
        }
    }
}

/** The choices of the picture or of the video; the GPX file has none. */
@Composable
private fun Options(ui: TripShareUi, actions: TripShareActions, onPickNumbers: () -> Unit) {
    if (ui.kind == TripFile.GPX) return
    val video = ui.kind == TripFile.VIDEO
    val free = ui.making == null
    val title = stringResource(ui.kind.numbersTitle)
    SettingsGroup(null, null, buildList<@Composable () -> Unit> {
        add { DrawingChoice(ui.look, actions.onSolid) }
        add {
            Choice(stringResource(R.string.trip_colors)) {
                Segment(stringResource(R.string.theme_night), !ui.look.light, "trip_colors_dark", Modifier) { actions.onLight(false) }
                Segment(stringResource(R.string.theme_day), ui.look.light, "trip_colors_light", Modifier) { actions.onLight(true) }
            }
        }
        add {
            val listed = ui.look.numbers.map { stringResource(it.label) }.joinToString(" · ")
            NavRow(title, onPickNumbers, "trip_numbers", listed)
        }
        if (video && ui.look.solid && ui.look.rises == true) {
            add { SwitchRow(stringResource(R.string.trip_video_moving), ui.look.moving, actions.onMoving, "trip_video_moving", enabled = free) }
        }
        if (video) {
            add {
                val sub = stringResource(R.string.trip_video_full_sub)
                SwitchRow(stringResource(R.string.trip_video_full), ui.look.fullHd, actions.onFullHd, "trip_video_full", sub, enabled = free)
            }
        }
    })
}

private val TripFile.numbersTitle: Int get() = if (this == TripFile.VIDEO) R.string.trip_video_numbers else R.string.trip_picture_numbers

@Composable
private fun hidingDistances(ui: TripShareUi): List<String> = listOf(stringResource(R.string.trip_hide_none)) + ui.numbers.nearby.map { it.second }

/** What opens what the page picks from. */
private class TripSheetsOpen(val numbers: () -> Unit, val hiding: () -> Unit)

/** A title over the two or three things to pick from. */
@Composable
private fun Choice(title: String, under: String? = null, segments: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        SegmentRow { segments() }
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        under?.let { Text(it, Modifier.testTag("trip_view_no_height"), style = MaterialTheme.typography.bodySmall, color = quiet) }
    }
}

/** Flat or in three dimensions; without the altitudes for the second it cannot be chosen, and why is written. */
@Composable
private fun DrawingChoice(look: TripShareLook, onSolid: (Boolean) -> Unit) {
    val rises = look.rises == true
    val three = look.solid && rises
    val flatSaid = stringResource(R.string.trip_view_flat_said)
    val solidSaid = stringResource(R.string.trip_view_solid_said)
    Choice(stringResource(R.string.trip_drawing_kind), stringResource(R.string.trip_view_no_height).takeIf { look.rises == false }) {
        Segment(stringResource(R.string.trip_view_flat), !three, "trip_share_flat", Modifier.semantics { contentDescription = flatSaid }) { onSolid(false) }
        val named = Modifier.semantics { contentDescription = solidSaid }
        Segment(stringResource(R.string.trip_view_solid), three, "trip_share_solid", named, rises) { onSolid(true) }
    }
}

/** What the path may give away, and how much of its two ends to keep to oneself. */
@Composable
private fun HidingGroup(ui: TripShareUi, onPick: () -> Unit) {
    val distance = hidingDistances(ui)[ui.hiding]
    SettingsGroup(null, null, buildList<@Composable () -> Unit> {
        add { HidingRow(ui, distance, onPick) }
        if (ui.longStop) add { Said(R.string.trip_share_long_stop, "trip_share_long_stop", StatusKind.CONNECTING.textColor()) }
    })
}

/**
 * The lock, what is hidden and how much. Under it, always, what stays in sight: with the trip cut, how far of it goes and that its stops stay; with nothing cut, that the path may show where the rider lives.
 */
@Composable
private fun HidingRow(ui: TripShareUi, distance: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp).testTag("trip_hide"),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        KpiIcon(R.drawable.ic_ms_lock, filled = false)
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            val title = stringResource(R.string.trip_hide)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                InfoButton(Info(title, stringResource(R.string.trip_hide_info)), "trip_hide_info")
            }
            val small = MaterialTheme.typography.bodySmall
            val cut = ui.kept
            val warning = cut?.let { (shown, whole) -> stringResource(R.string.trip_hide_goes, shown, whole) } ?: stringResource(R.string.trip_share_warning)
            val tone = if (cut == null) StatusKind.CONNECTING.textColor() else colors.onSurfaceVariant
            Text(warning, Modifier.testTag("trip_share_warning"), style = small, color = tone)
        }
        Text(distance, Modifier.testTag("trip_hide_value"), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        MsIcon(R.drawable.ic_ms_expand_more, 24.dp, colors.onSurfaceVariant)
    }
}

/** "Salvar" and "Compartilhar", always in sight; while a video is being made, how far it is and the way to give it up take their place. */
@Composable
private fun OutBar(ui: TripShareUi, actions: TripShareActions) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
            val small = MaterialTheme.typography.bodySmall
            val soft = MaterialTheme.colorScheme.onSurfaceVariant
            val making = ui.making
            if (making != null) {
                Text(stringResource(R.string.trip_video_making, making), Modifier.testTag("trip_video_making"), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator({ making / WHOLE }, Modifier.fillMaxWidth())
                val tap = Modifier.heightIn(min = REauSpace.touch).testTag("trip_video_cancel")
                TextButton(actions.onCancel, tap) { Text(stringResource(R.string.action_cancel), color = goldWord()) }
                return@Column
            }
            ui.smaller?.takeIf { ui.kind == TripFile.VIDEO }?.let {
                val said = stringResource(R.string.trip_video_smaller, it)
                Text(said, Modifier.testTag("trip_video_smaller"), style = small, color = StatusKind.CONNECTING.textColor())
            }
            // What the buttons wait for is said; with nothing left to be seen, the page says so above.
            if (!ui.ready && !ui.nothing) Text(stringResource(R.string.headline_preparing), Modifier.testTag("trip_share_busy"), style = small, color = soft)
            OutButtons(ui.kind, ui.ready, actions)
        }
    }
}

/** The two ways out of [file], one over the other where the letters are too large for the longer word beside the other button. */
@Composable
private fun OutButtons(file: TripFile, ready: Boolean, actions: TripShareActions) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (outStacked(maxWidth.value, LocalDensity.current.fontScale)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SendButton(file, ready, actions, Modifier.fillMaxWidth())
                SaveButton(file, ready, actions, Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
                SaveButton(file, ready, actions, Modifier.fillMaxHeight().weight(1f))
                SendButton(file, ready, actions, Modifier.fillMaxHeight().weight(SHARE_WIDER))
            }
        }
    }
}

/** Whether the buttons of a bar [widthDp] wide go one over the other, with letters [fontScale] times theirs. */
internal fun outStacked(widthDp: Float, fontScale: Float): Boolean = widthDp < OUT_BESIDE * fontScale

@Composable
private fun SaveButton(file: TripFile, ready: Boolean, actions: TripShareActions, modifier: Modifier) = OutlinedButton(
    { actions.onSave(file) }, modifier.heightIn(min = BUTTON).testTag("${file.tag}_save"), enabled = ready, shape = MaterialTheme.shapes.medium,
    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
) { Text(stringResource(R.string.wallpaper_save), textAlign = TextAlign.Center) }

@Composable
private fun SendButton(file: TripFile, ready: Boolean, actions: TripShareActions, modifier: Modifier) =
    Button({ actions.onSend(file) }, modifier.heightIn(min = BUTTON).testTag("${file.tag}_send"), enabled = ready, shape = MaterialTheme.shapes.medium) {
        MsIcon(R.drawable.ic_ms_share, 20.dp, LocalContentColor.current)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.share_title), textAlign = TextAlign.Center)
    }

/** The narrowest bar, in dp, that has the two buttons side by side with the letters at their own size. */
private const val OUT_BESIDE = 250f

/** From this width on, what is shown and the rest go side by side. */
private val TWO_COLUMNS = 600.dp
private val BUTTON = 52.dp

/** What is shown takes no more than this part of the height that is scrolled, so that it is seen whole, and with it what comes after it. */
private const val PICTURE_PART = 0.62f
private const val PICTURE_BESIDE = 0.85f
private const val SHARE_WIDER = 1.5f
private const val WHOLE = 100f
