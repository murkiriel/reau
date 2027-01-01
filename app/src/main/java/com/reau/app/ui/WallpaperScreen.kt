package com.reau.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.reau.app.R
import com.reau.app.card.CardPainter
import com.reau.app.card.WallpaperChanges
import com.reau.app.card.WallpaperConversion
import com.reau.app.card.WallpaperCutting
import com.reau.app.card.WallpaperGallery
import com.reau.app.card.WallpaperGalleryState
import com.reau.app.card.WallpaperImaging
import com.reau.app.card.WallpaperKind
import com.reau.app.card.WallpaperMotionPreview
import com.reau.app.card.WallpaperNotice
import com.reau.app.card.WallpaperPreview
import com.reau.app.card.WallpaperProblem
import com.reau.app.data.RideDiagnostics
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.ActionsRow
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.LocalScreenCovered
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.hairline
import com.reau.app.video.DashGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The wallpaper's own screen, from its shortcut on the main screen (the dash mode's only: the pod gets no picture). "Ajustar a imagem" opens the editor over it, and leaving the
 * editor comes back here. What it changes is saved by the same way as the settings ([SettingsActions]).
 */
@Composable
fun WallpaperScreen(settings: REauSettings, actions: SettingsActions, onBack: () -> Unit) {
    val change: (REauSettings) -> Unit = { actions.onSettings(it.sanitized()) }
    // A video or a GIF just chosen is cut before anything else is done here.
    val cutting = WallpaperCutting.pending.collectAsStateWithLifecycle().value
    if (cutting != null) return WallpaperCutScreen(cutting, actions)
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.group_card), onBack, titleTag = "wallpaper_title")
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                CardGroup(settings, change, actions)
            }
        }
    }
}

/**
 * The card mode's picture: the picture of the gallery the rider is looking at, as the dash is sent it (the finished frame the app keeps), the gallery of small pictures (the rider's own and
 * the examples: one marked is the fixed wallpaper, two or more are the slides, with their interval), the problem with it if there is one, picking another, back to the test picture.
 */
@Composable
private fun CardGroup(s: REauSettings, change: (REauSettings) -> Unit, settingsActions: SettingsActions) {
    val context = LocalContext.current
    val gallery = remember { WallpaperImaging.galleryOf(context) }
    val state = rememberGalleryState(gallery).value
    val looked = state?.focus
    // What is looked at says the words; a moving one is not adjusted as a photo, it is cut again from its original.
    val version = WallpaperChanges.version.collectAsStateWithLifecycle().value
    val kind = kindOf(gallery, looked, version)
    val moving = kind != WallpaperKind.IMAGE
    val title = stringResource(WallpaperWords.title(kind))
    val actions = listOfNotNull(
        RowAction(stringResource(R.string.action_card_pick), "card_pick", R.drawable.ic_ms_add_photo_alternate, onClick = settingsActions.onPickCardImage),
        // For what the system's photo picker does not show (a video of a format Android does not index as one).
        RowAction(stringResource(R.string.action_card_pick_file), "card_pick_file", R.drawable.ic_ms_folder_managed, onClick = settingsActions.onPickCardFile),
        // The editor works on the kept copy of the picture the rider is looking at (a photo he chose, or an example): the built-in grid has no photo to adjust.
        RowAction(stringResource(WallpaperWords.adjust(kind)), "card_adjust", R.drawable.ic_ms_crop) {
            if (moving) settingsActions.onAdjustVideo(looked!!) else settingsActions.onAdjustCard()
        }
            .takeIf { looked != null },
        // Only a picture of the rider's own is removed; the examples are the app's.
        RowAction(stringResource(WallpaperWords.remove(kind)), "card_remove", R.drawable.ic_ms_delete, danger = true) {
            settingsActions.onGalleryDelete(looked!!)
        }
            .takeIf { looked != null && WallpaperGalleryState.isUserId(looked) },
        // "Voltar ao padrão": back to our own test picture, which stays until a picture is marked. Always there: the
        // wallpaper is for the rider's own pictures and for the test picture on the dash.
        RowAction(stringResource(R.string.action_card_legibility), "card_legibility", R.drawable.ic_ms_restart_alt) {
            change(s.copy(cardImage = REauSettings.DEFAULT_CARD))
            settingsActions.onCardReset()
        },
    )
    val problem = WallpaperNotice.problem.collectAsStateWithLifecycle().value
    val converting = WallpaperConversion.percent.collectAsStateWithLifecycle().value
    val rows = cardRows(
        converting, problem,
        buttons = {
            ActionsRow(
                title, actions, tag = "card_now",
                info = Info(title, stringResource(R.string.card_info)),
            )
        },
        notes = { percent, found ->
            percent?.let { ConvertingNote(it) }
            ProblemNote(found)
        },
        below = listOf(
            { CardPreview(s.cardImage) },
            state?.let { shown -> { WallpaperGalleryRow(shown, gallery, settingsActions.onGalleryLook, settingsActions.onGalleryMark) } },
            state?.takeIf { it.marked.size >= 2 }?.let { shown -> { SlideIntervalRow(shown.interval, settingsActions.onSlideInterval) } },
        ),
    )
    // No label over the card: the screen's bar already says "Wallpaper".
    SettingsGroup(null, null, rows, tag = "group_card")
}

/**
 * The card's rows: the [buttons], then what is [below] them. The conversion under way and the problem are [notes] drawn inside the buttons' row, right under them (a tap that could not be done,
 * "Ajustar o vídeo" with the original gone, is answered where the rider is looking), and never rows of their own: the group knows a row by its place, so one coming or going above the preview
 * and the gallery composed them again from nothing (the gallery went back to its start and the miniatures blinked).
 */
internal fun cardRows(
    converting: Int?,
    problem: WallpaperProblem?,
    buttons: @Composable () -> Unit,
    notes: @Composable (Int?, WallpaperProblem?) -> Unit,
    below: List<(@Composable () -> Unit)?>,
): List<@Composable () -> Unit> = listOfNotNull<@Composable () -> Unit>(
    {
        buttons()
        notes(converting, problem)
    },
) + below.filterNotNull()

/** A video or a GIF being converted, with the way to give it up. */
@Composable
private fun ConvertingNote(percent: Int) {
    HorizontalDivider(thickness = 1.dp, color = hairline(0.14f, 0.6f))
    ActionsRow(
        null,
        listOf(RowAction(stringResource(R.string.action_cancel), "card_convert_cancel", null) { WallpaperConversion.cancel() }),
        sub = stringResource(R.string.wallpaper_converting, percent), tag = "card_converting",
    )
}

/**
 * The problem with the picture, if there is one. The live region is there with or without it, and is never of no size (such a node may be left out of what TalkBack reads), so that the
 * problem is said as it comes.
 */
@Composable
private fun ProblemNote(found: WallpaperProblem?) {
    Column(Modifier.fillMaxWidth().heightIn(min = 1.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        if (found == null) return@Column
        HorizontalDivider(thickness = 1.dp, color = hairline(0.14f, 0.6f))
        ActionsRow(
            stringResource(R.string.warn_wallpaper_title),
            listOf(RowAction(stringResource(R.string.action_understood), "card_problem_dismiss", null) { WallpaperNotice.clear() }),
            sub = stringResource(WallpaperProblemText.of(found)), tag = "card_problem",
        )
    }
}

/** What the picture [looked] at is; read off the main thread, a still one until it is known. */
@Composable
private fun kindOf(gallery: WallpaperGallery, looked: String?, version: Long): WallpaperKind {
    val kind by produceState(WallpaperKind.IMAGE, looked, version) {
        value = if (looked == null) WallpaperKind.IMAGE else withContext(Dispatchers.IO) { gallery.store(looked).kind() }
    }
    return kind
}

/**
 * The picture as the dash will be sent it: the real frame the app keeps of the gallery's picture being looked at ([CardPainter.preview]), read off the main thread; it is read again as soon as
 * anything of the wallpaper changes ([WallpaperChanges]: the observed number, not the file's date read while composing, which nothing made the screen look at again).
 */
@Composable
private fun CardPreview(image: String?) {
    val context = LocalContext.current
    val gallery = remember { WallpaperImaging.galleryOf(context) }
    val version = WallpaperChanges.version.collectAsStateWithLifecycle().value
    val preview by produceState<WallpaperPreview<ImageBitmap>?>(null, image, version) {
        value = withContext(Dispatchers.IO) {
            WallpaperPreview.of({ RideDiagnostics.log("wallpaper", "the preview could not be made (${it.javaClass.simpleName})") }) {
                CardPainter.preview(context, gallery, image)?.asImageBitmap()
            }
        }
    }
    val moving = movingPicture(gallery, image, version)
    // The old picture stays only while the new one is being made; once it was not made, it is the words that are there, not the picture before it.
    if (preview == WallpaperPreview.Unavailable) {
        Text(
            stringResource(R.string.card_preview_unavailable), Modifier.fillMaxWidth().padding(16.dp).testTag("card_preview_unavailable"),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    (preview as? WallpaperPreview.Ready)?.picture?.let {
        Image(
            moving ?: it, stringResource(R.string.card_preview_description),
            Modifier.fillMaxWidth().padding(16.dp).aspectRatio(DashGlass.FRAME_W.toFloat() / DashGlass.FRAME_H)
                .clip(MaterialTheme.shapes.small).testTag("card_preview"),
        )
    }
}

/**
 * The picture of a moving wallpaper to show now, over the still preview; null for a still one. It plays only while the screen is visible, with nothing over it.
 */
@Composable
private fun movingPicture(gallery: WallpaperGallery, image: String?, version: Long): ImageBitmap? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val covered = LocalScreenCovered.current
    var picture by remember(image, version) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(image, version, lifecycle, covered) {
        if (covered) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.IO) { WallpaperMotionPreview.play(gallery, image) { picture = it.asImageBitmap() } }
        }
    }
    return picture
}
