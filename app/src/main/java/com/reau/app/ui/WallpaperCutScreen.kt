@file:Suppress("TooManyFunctions") // a screen of small composables, one for each group of controls

package com.reau.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.reau.app.R
import com.reau.app.card.PendingCut
import com.reau.app.card.WallpaperConversion
import com.reau.app.card.WallpaperFit
import com.reau.app.card.WallpaperFrame
import com.reau.app.card.WallpaperImaging
import com.reau.app.card.WallpaperKind
import com.reau.app.card.WallpaperParams
import com.reau.app.card.WallpaperStore
import com.reau.app.card.WallpaperTransform
import com.reau.app.card.WallpaperTrim
import com.reau.app.card.motion.MotionCut
import com.reau.app.card.motion.MotionLimits
import com.reau.app.data.RideDiagnostics
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.REauTopBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import java.util.Locale

private const val STRIP = 8
private val StripHeight = 48.dp
private const val STRIP_SIDE = 160
private const val STEP_MS = 1_000L

/** How long the handle rests before the picture under the framing is read again. */
private const val SETTLE_MS = 150L

private val CutParamsSaver = Saver<WallpaperParams?, String>(
    save = { it?.serialized().orEmpty() }, restore = { line -> line.takeIf { it.isNotEmpty() }?.let(WallpaperParams::parse) },
)

/** What the cut's screen is choosing: the piece of the video, the picture at its start and how it is framed. All of it survives a turn of the phone. */
@Suppress("LongParameterList") // one value and one setter for each thing being chosen
private class CutChoice(
    val store: WallpaperStore,
    val trim: WallpaperTrim,
    val onTrim: (WallpaperTrim) -> Unit,
    /** Null until the first picture tells the video's shape. */
    val params: WallpaperParams?,
    val onParams: (WallpaperParams) -> Unit,
    val picked: WallpaperFit?,
    val onPicked: (WallpaperFit?) -> Unit,
    val picture: Bitmap?,
    val unreadable: Boolean,
) {
    /** The picture's size after the framing's turns; null until there is a picture and a framing. */
    val size: WallpaperFrame.Size?
        get() = params?.let { p -> picture?.let { WallpaperTransform.turnedSize(it.width, it.height, p.turns) } }
}

/**
 * "Recortar o vídeo": what a video or a GIF just chosen ([cut]) asks before it is converted, which is the piece of it (up to a minute, [WallpaperTrim]) and how it is framed, with the same
 * gestures, shortcuts and mask as the photo's editor, over the picture at the start of the piece. It opens covering the frame, since a phone's video seldom has its shape. "Usar" converts,
 * with the progress and a way to give it up; going back discards the video.
 */
@Composable
internal fun WallpaperCutScreen(cut: PendingCut, actions: SettingsActions) {
    val choice = rememberCutChoice(cut)
    val converting = WallpaperConversion.percent.collectAsStateWithLifecycle().value
    val playback = rememberCutPlayback(choice, converting != null)
    // The watching stops before the video goes.
    val discard = {
        playback.stop()
        actions.onCutDiscard()
    }
    BackHandler(onBack = discard)
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            CutTopBar(choice, WallpaperKind.ofMime(cut.probe.mime), converting == null, discard)
            CutWindow(choice, playback.picture, converting == null, Modifier.fillMaxWidth().weight(1f).heightIn(min = 160.dp))
            if (converting == null) PlayButton(playback, choice.picture != null, Modifier.align(Alignment.CenterHorizontally))
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false).navigationBarsPadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (converting != null) Converting(converting) else CutControls(choice, actions, playback::stop, discard)
            }
        }
    }
}

/** Whether the piece is being watched, and the picture of it on the screen now. */
private class CutPlayback {
    var playing by mutableStateOf(false)
    var frame by mutableStateOf<Bitmap?>(null)

    /** The picture to show in place of the still one, while watching. */
    val picture: Bitmap? get() = frame.takeIf { playing }

    fun stop() {
        playing = false
    }
}

/**
 * The watching of the chosen piece, round after round ([WallpaperImaging.playStaged]). It ends by [CutPlayback.stop], when a conversion begins, when the app is left and with the screen; a
 * reading that fails goes back to the still picture and only the failure's class is logged. The rider asked for it, so it plays with the system's animations off too.
 */
@Composable
private fun rememberCutPlayback(choice: CutChoice, converting: Boolean): CutPlayback {
    val playback = remember(choice.store.stagedFile.path) { CutPlayback() }
    if (converting && playback.playing) SideEffect { playback.stop() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, playback) {
        val watcher = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) playback.stop() }
        lifecycle.addObserver(watcher)
        onDispose { lifecycle.removeObserver(watcher) }
    }
    val piece = choice.trim.cut()
    LaunchedEffect(playback, playback.playing, piece, lifecycle) {
        playback.frame = null
        // By the lifecycle and not only by the state: with the app left, nothing is composed again to end this.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { if (playback.playing) watch(choice.store, piece, playback) }
    }
    return playback
}

/** The reading itself, off the main thread, until the coroutine or the watching ends. */
@Suppress("TooGenericExceptionCaught") // whatever a file or a decoder throws goes back to the still picture
private suspend fun watch(store: WallpaperStore, piece: MotionCut, playback: CutPlayback) {
    try {
        withContext(Dispatchers.IO) {
            val job = coroutineContext.job
            WallpaperImaging.playStaged(store, piece, { !job.isActive || !playback.playing }) { playback.frame = it }
        }
    } catch (_: CancellationException) {
        currentCoroutineContext().ensureActive()
    } catch (e: Exception) {
        RideDiagnostics.log("wallpaper", "the piece could not be watched (${(e.cause ?: e).javaClass.simpleName})")
        playback.stop()
    } catch (e: OutOfMemoryError) {
        RideDiagnostics.log("wallpaper", "the piece could not be watched (${e.javaClass.simpleName})")
        playback.stop()
    }
}

/** Play and pause, below the window so it takes nothing from the gestures that move and zoom the picture. */
@Composable
private fun PlayButton(playback: CutPlayback, enabled: Boolean, modifier: Modifier) {
    val playing = playback.playing
    IconButton({ playback.playing = !playing }, modifier.size(48.dp).testTag("wallpaper_cut_play"), enabled = enabled) {
        MsIcon(
            if (playing) R.drawable.ic_ms_pause else R.drawable.ic_ms_play_arrow, 32.dp, LocalContentColor.current,
            description = stringResource(if (playing) R.string.wallpaper_cut_pause else R.string.wallpaper_cut_play),
        )
    }
}

@Composable
private fun rememberCutChoice(cut: PendingCut): CutChoice {
    val context = LocalContext.current
    val store = remember(cut.id) { WallpaperImaging.galleryOf(context).store(cut.id) }
    val total = cut.probe.durationMs
    // A video cut again opens with what was chosen the last time.
    val before = cut.before
    val whole = before?.let { WallpaperTrim.restored(total, it.startMs, it.lengthMs) } ?: WallpaperTrim.of(total)
    var start by rememberSaveable(cut.id) { mutableLongStateOf(whole.startMs) }
    var end by rememberSaveable(cut.id) { mutableLongStateOf(whole.endMs) }
    var params by rememberSaveable(cut.id, stateSaver = CutParamsSaver) { mutableStateOf<WallpaperParams?>(null) }
    var picked by rememberSaveable(cut.id, stateSaver = FitSaver) { mutableStateOf<WallpaperFit?>(WallpaperFit.COVER.takeIf { before == null }) }
    var picture by remember(cut.id) { mutableStateOf<Bitmap?>(null) }
    var unreadable by remember(cut.id) { mutableStateOf(false) }
    LaunchedEffect(cut.id, start) {
        delay(SETTLE_MS)
        val read = withContext(Dispatchers.IO) { WallpaperImaging.stagedPicture(store, start, MotionLimits.MAX_SIDE) }
        if (read != null) picture = read
        unreadable = picture == null
    }
    val shown = picture
    // The framing begins as soon as the first picture tells the video's shape.
    SideEffect {
        if (params == null && shown != null) params = before?.let { kept(shown, it.params) } ?: covering(shown, WallpaperParams.DEFAULT)
    }
    val onTrim: (WallpaperTrim) -> Unit = {
        start = it.startMs
        end = it.endMs
    }
    return CutChoice(store, WallpaperTrim(start, end, total), onTrim, params, { params = it }, picked, { picked = it }, shown, unreadable)
}

@Composable
private fun CutTopBar(choice: CutChoice, kind: WallpaperKind, enabled: Boolean, onBack: () -> Unit) {
    REauTopBar(stringResource(WallpaperWords.cutTitle(kind)), onBack, titleTag = "wallpaper_cut_title", backTag = "wallpaper_cut_back") {
        val params = choice.params
        val picture = choice.picture
        if (picture != null && params != null && enabled) {
            val turn = { choice.onParams(WallpaperTransform.turned(params, picture.width, picture.height)) }
            IconButton(turn, Modifier.heightIn(min = 48.dp).testTag("wallpaper_cut_turn")) {
                MsIcon(R.drawable.ic_ms_rotate_right, 24.dp, LocalContentColor.current, description = stringResource(R.string.wallpaper_turn))
            }
        }
    }
}

/** The picture under the dash's window and mask, moved and pinched while [enabled]. */
@Composable
private fun CutWindow(choice: CutChoice, playing: Bitmap?, enabled: Boolean, modifier: Modifier) {
    // While watching, the piece's picture goes in the still one's place: same framing, same mask (the framing is told in the still one's size).
    val shown = playing ?: choice.picture
    val image = remember(shown) { shown?.asImageBitmap() }
    val params = choice.params
    val size = choice.size
    Box(modifier, contentAlignment = Alignment.Center) {
        if (image != null && params != null && size != null) {
            PhotoWindow(image, params, size.w, size.h) { if (enabled) choice.onParams(it) }
        } else {
            Text(stringResource(if (choice.unreadable) R.string.wallpaper_cut_unreadable else R.string.wallpaper_cut_loading), Modifier.padding(24.dp))
        }
    }
}

@Composable
private fun Converting(percent: Int) {
    Text(stringResource(R.string.wallpaper_converting, percent), Modifier.testTag("wallpaper_cut_converting"))
    OutlinedButton({ WallpaperConversion.cancel() }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wallpaper_cut_stop")) {
        Text(stringResource(R.string.action_cancel))
    }
}

@Composable
private fun CutControls(choice: CutChoice, actions: SettingsActions, stopWatching: () -> Unit, discard: () -> Unit) {
    val onTrim: (WallpaperTrim) -> Unit = {
        stopWatching()
        choice.onTrim(it)
    }
    TrimControls(choice.store.stagedFile.path, choice.trim, onTrim) { at -> WallpaperImaging.stagedPicture(choice.store, at, STRIP_SIDE) }
    FramingControls(choice)
    Text(stringResource(R.string.wallpaper_cut_note), style = MaterialTheme.typography.bodySmall)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(discard, Modifier.weight(1f).heightIn(min = 48.dp).testTag("wallpaper_cut_cancel")) {
            Text(stringResource(R.string.action_cancel))
        }
        val params = choice.params
        Button(
            {
                params?.let {
                    stopWatching()
                    actions.onCutConfirm(choice.trim.cut(), it)
                }
            },
            Modifier.weight(1f).heightIn(min = 48.dp).testTag("wallpaper_cut_use"), enabled = params != null,
        ) { Text(stringResource(R.string.wallpaper_cut_use)) }
    }
}

@Composable
private fun FramingControls(choice: CutChoice) {
    val params = choice.params ?: return
    val size = choice.size ?: return
    val picture = choice.picture ?: return
    FitRow(params, choice.picked, size.w, size.h) { fit ->
        val touch = WallpaperTransform.touched(params, fit, size.w, size.h)
        choice.onPicked(touch.picked)
        choice.onParams(touch.params)
    }
    ZoomRow(params, size.w, size.h, choice.onParams)
    ResetButton {
        choice.onPicked(WallpaperFit.COVER)
        choice.onParams(covering(picture, WallpaperParams.DEFAULT.copy(turns = params.turns)))
    }
}

/** The framing of the last time on [picture] as it is now (the original may have changed): inside its limits. */
private fun kept(picture: Bitmap, params: WallpaperParams): WallpaperParams {
    val size = WallpaperTransform.turnedSize(picture.width, picture.height, params.turns)
    return WallpaperTransform.clamp(params, size.w, size.h)
}

/** [params] with [picture] covering the frame. */
private fun covering(picture: Bitmap, params: WallpaperParams): WallpaperParams {
    val size = WallpaperTransform.turnedSize(picture.width, picture.height, params.turns)
    return WallpaperTransform.fitted(params, WallpaperFit.COVER, size.w, size.h)
}

/** The piece of the video: its strip of small pictures, the two handles, the moving of the whole piece, and steps of a second, which a screen reader can use. */
@Composable
private fun TrimControls(source: String, trim: WallpaperTrim, onTrim: (WallpaperTrim) -> Unit, pictureAt: (Long) -> Bitmap?) {
    // A video that does not say its length is taken from its beginning: there is no piece to tell.
    if (trim.totalMs <= 0L) return
    val length = stringResource(
        R.string.wallpaper_cut_length, clockText(trim.startMs), clockText(trim.endMs), ((trim.lengthMs + STEP_MS / 2) / STEP_MS).toInt(),
    )
    Text(length, Modifier.testTag("wallpaper_cut_length"), style = MaterialTheme.typography.titleSmall)
    if (!trim.choosable) return
    val strip by produceState(emptyList<Bitmap?>(), source) {
        for (i in 0 until STRIP) {
            val at = trim.totalMs * (2 * i + 1) / (2 * STRIP)
            value = value + withContext(Dispatchers.IO) { pictureAt(at) }
        }
    }
    Row(Modifier.fillMaxWidth().height(StripHeight).background(Color.Black).testTag("wallpaper_cut_strip")) {
        for (i in 0 until STRIP) {
            Box(Modifier.weight(1f).height(StripHeight)) {
                strip.getOrNull(i)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
        }
    }
    // The ends of both bars are at the screen's edge, where the phone's back gesture would take the drag and discard the video.
    val handles = stringResource(R.string.wallpaper_cut_range)
    RangeSlider(
        trim.startMs.toFloat()..trim.endMs.toFloat(),
        { onTrim(trim.ranged(it.start.toLong(), it.endInclusive.toLong())) },
        Modifier.systemGestureExclusion().semantics { contentDescription = handles }.testTag("wallpaper_cut_range"),
        valueRange = 0f..trim.totalMs.toFloat(),
    )
    TrimSteps(R.string.wallpaper_cut_start, R.string.wallpaper_cut_start_earlier, R.string.wallpaper_cut_start_later, "wallpaper_cut_start") {
        onTrim(trim.withStart(trim.startMs + it))
    }
    TrimSteps(R.string.wallpaper_cut_end, R.string.wallpaper_cut_end_earlier, R.string.wallpaper_cut_end_later, "wallpaper_cut_end") {
        onTrim(trim.withEnd(trim.endMs + it))
    }
    if (trim.lengthMs < trim.totalMs) {
        val move = stringResource(R.string.wallpaper_cut_move)
        Text(move, style = MaterialTheme.typography.bodySmall)
        Slider(
            trim.startMs.toFloat(), { onTrim(trim.movedTo(it.toLong())) },
            Modifier.systemGestureExclusion().semantics { contentDescription = move }.testTag("wallpaper_cut_move"),
            valueRange = 0f..(trim.totalMs - trim.lengthMs).toFloat(),
        )
    }
}

@Composable
private fun TrimSteps(label: Int, earlier: Int, later: Int, tag: String, onStep: (Long) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        IconButton({ onStep(-STEP_MS) }, Modifier.heightIn(min = 48.dp).testTag("${tag}_earlier")) {
            MsIcon(R.drawable.ic_ms_remove, 24.dp, MaterialTheme.colorScheme.onSurface, description = stringResource(earlier))
        }
        IconButton({ onStep(STEP_MS) }, Modifier.heightIn(min = 48.dp).testTag("${tag}_later")) {
            MsIcon(R.drawable.ic_ms_add, 24.dp, MaterialTheme.colorScheme.onSurface, description = stringResource(later))
        }
    }
}

/** [ms] as minutes and seconds of the video ("1:05"). */
private fun clockText(ms: Long): String {
    val seconds = ms / STEP_MS
    return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
}
