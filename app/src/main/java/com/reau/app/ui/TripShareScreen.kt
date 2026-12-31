package com.reau.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import com.reau.app.trips.TripChoices
import com.reau.app.trips.TripDays
import com.reau.app.trips.TripEncoder
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripExport
import com.reau.app.trips.TripHeights
import com.reau.app.trips.TripHiding
import com.reau.app.trips.TripSent
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripStore
import com.reau.app.trips.TripView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Compartilhar ou salvar" of a trip, over its page, or of the several on show, over their list: one has a picture and a video, and all of them go in one GPX file. Each time it is opened the two ends are hidden, whatever was
 * picked the time before. Nothing leaves but at a tap on one of the buttons, and what leaves is what the page shows: a picture made with another choice is there no more once a new one is picked, and the GPX file is made at
 * the tap. The drawing starts flat or not as on the page of the trip ([view] is the angle left there), and changing it here changes nothing there.
 */
@Composable
internal fun TripShareScreen(trips: List<TripEntry>, numbers: TripNumbers, store: TripStore, view: TripView = TripView(), onBack: () -> Unit) {
    var hiding by rememberSaveable { mutableIntStateOf(HIDING) }
    var picked by rememberSaveable { mutableStateOf(TripFile.PICTURE) }
    val kind = if (trips.size == 1) picked else TripFile.GPX
    val meters = if (hiding == 0) 0 else numbers.nearby[hiding - 1].first
    val snackbar = remember { SnackbarHostState() }
    val out = rememberTripOut(teller(snackbar))
    var left by remember(trips, meters) { mutableIntStateOf(0) }
    val seen = trips.singleOrNull()?.let { trip ->
        rememberMade(trip, meters) {
            val reading = store.read(trip.id)
            val plan = store.cuts.plan(reading?.let { mapOf(trip.id to TripHiding.endsOf(it.points)) }.orEmpty(), meters)
            TripMade(reading?.let { TripSent.of(trip, it, plan.hiding) }, plan::keep)
        }
    }
    // Looked for before anything may leave: the buttons wait for it.
    val longStop = rememberLongStop(trips, seen, store, meters)
    val choice = rememberChoice(store, out)
    val video = rememberVideo(store, view, choice, out)
    val sheet = rememberSheet(seen, numbers, TripWanted(kind, choice, video.moving, view), hidden = meters > 0)
    video.sheet = sheet
    val writing = writingOf(store, trips, meters, sheet) { left = it }
    val sent = seen?.sent?.takeIf { seen.shape != null }
    val kept = sent?.takeIf { meters > 0 }?.let { keptOf(it, trips.single(), numbers) }
    val card = sent?.let { fileCardOf(it, numbers) }
    BackHandler(onBack = onBack)
    TripSharePage(
        TripShareUi(
            numbers, hiding, sheet?.preview, kept, nothing = seen != null && seen.shape == null, out.busy,
            several = trips.takeIf { it.size > 1 }?.let(TripDays::sumOf), left, video.percent, checking = longStop == null, longStop = longStop == true,
            smaller = video.smaller, kind = kind, file = card,
            look = TripShareLook(choice.solid, seen?.let { it.rises }, choice.light, video.moving, video.fullHd, choice.numbers(kind)),
        ),
        TripShareActions(
            onBack, { video.giveUp(); hiding = it },
            onSend = { if (it == TripFile.VIDEO) out.sendVideo(video.filming) else out.send(writing(it)) },
            onSave = { if (it == TripFile.VIDEO) out.saveVideo(video.filming) else out.save(writing(it)) },
            onCancel = out::cancel, onMoving = video::move, onFullHd = video::inFullHd,
            onKind = { picked = it }, onSolid = choice::threeD, onLight = choice::inLight, onNumbers = { choice.pick(kind, it) },
        ),
        snackbar,
    )
}

/** What is written when a file that is no video goes: the GPX of [trips], telling [onLeft] how many are not in it, or the picture on the page. */
private fun writingOf(store: TripStore, trips: List<TripEntry>, meters: Int, sheet: TripSheet?, onLeft: (Int) -> Unit): (TripFile) -> TripWriting = { file ->
    { bytes, alive ->
        when (file) {
            TripFile.GPX -> TripExport(store, meters, alive).write(trips, bytes).run {
                onLeft(if (fileName == null) 0 else left)
                fileName
            }
            TripFile.VIDEO -> null
            TripFile.PICTURE -> sheet?.preview?.let {
                // What it hides is written down before it leaves, or it does not leave.
                check(sheet.keep())
                check(it.image.compress(Bitmap.CompressFormat.PNG, QUALITY, bytes))
                it.fileName
            }
        }
    }
}

@Composable
private fun fileCardOf(sent: TripSent, numbers: TripNumbers): TripFileCard {
    val totals = sent.seen.totals
    val far = numbers.distance(totals.meters.toLong())
    return TripFileCard(sent.called, TripSent.fileName(listOf(sent.day), "gpx"), far, tripTime(totals.totalMs.toLong()))
}

/** Whether what would leave has a long stop in it; null while that is being looked for. */
@Composable
private fun rememberLongStop(trips: List<TripEntry>, seen: TripMade?, store: TripStore, meters: Int): Boolean? =
    if (trips.size == 1) seen?.longStop else rememberMade(trips, meters) { TripExport(store, meters, it).hasLongStop(trips) }

/** How far goes of the one [trip], as [sent], and how far the whole of it is. */
private fun keptOf(sent: TripSent, trip: TripEntry, numbers: TripNumbers): Pair<String, String> =
    numbers.distance(sent.seen.totals.meters.toLong()) to numbers.distance(trip.totals.meters.toLong())

/**
 * How the rider wants the picture and the video: the drawing flat or in three dimensions ([solid], which is as the page of the trip is until one is tapped here), dark or [light], and the numbers of each. All but the first are
 * remembered. Each new choice gives up what was made as it was before.
 */
private class TripChoiceOfPage(private val choices: TripChoices, private val drawn: MutableState<Boolean>, private val out: TripOut) {
    val solid: Boolean get() = drawn.value

    var light by mutableStateOf(choices.light)
        private set

    private var ofPicture by mutableStateOf(TripKpi.chosen(choices.pictureNumbers, video = false))
    private var ofVideo by mutableStateOf(TripKpi.chosen(choices.videoNumbers, video = true))

    fun numbers(kind: TripFile): List<TripKpi> = if (kind == TripFile.VIDEO) ofVideo else ofPicture

    fun threeD(on: Boolean) {
        out.cancel()
        drawn.value = on
    }

    fun inLight(on: Boolean) {
        out.cancel()
        choices.light = on
        light = on
    }

    /** With the default picked, nothing is kept: it is what there is until the rider picks otherwise. */
    fun pick(kind: TripFile, numbers: List<TripKpi>) {
        out.cancel()
        val kept = numbers.takeIf { it != TripKpi.DEFAULT }.orEmpty().map { it.tag }
        if (kind == TripFile.VIDEO) {
            choices.videoNumbers = kept
            ofVideo = numbers
        } else {
            choices.pictureNumbers = kept
            ofPicture = numbers
        }
    }
}

@Composable
private fun rememberChoice(store: TripStore, out: TripOut): TripChoiceOfPage {
    val drawn = rememberSaveable { mutableStateOf(store.choices.solid) }
    return remember(store, out) { TripChoiceOfPage(store.choices, drawn, out) }
}

/** The video of the page: [filming] makes it with the film of [sheet] as [wished] is then, and says on the way how far it is ([percent], null while none is being made). */
private class TripVideoOfPage(private val store: TripStore, private val wished: (moving: Boolean, fullHd: Boolean) -> TripFilmWish, private val out: TripOut) {
    var sheet: TripSheet? = null

    var percent by mutableStateOf<Int?>(null)
        private set

    var moving by mutableStateOf(store.choices.moving)
        private set
    var fullHd by mutableStateOf(store.choices.fullHd)
        private set

    /** The size of the last video made when it came out smaller than wished, as it is said; null when it did not. */
    var smaller by mutableStateOf<String?>(null)
        private set

    fun move(on: Boolean) {
        giveUp()
        store.choices.moving = on
        moving = on
    }

    fun inFullHd(on: Boolean) {
        giveUp()
        store.choices.fullHd = on
        fullHd = on
    }

    val filming: TripFilming = { file, goOn ->
        percent = 0
        smaller = null
        try {
            sheet?.let { of ->
                check(of.keep())
                of.film.make(file, wished(moving, fullHd), goOn) { percent = it }
                    ?.also { made -> smaller = made.smaller?.let { "$it×${it * TripEncoder.HIGH / TripEncoder.WIDE}" } }?.name
            }
        } finally {
            percent = null
        }
    }

    /** A file being made, or waiting to go, with other choices than the ones on the page is given up, also when it is no video: it could show what is now to be hidden. */
    fun giveUp() = out.cancel().also { smaller = null }
}

@Composable
private fun rememberVideo(store: TripStore, view: TripView, choice: TripChoiceOfPage, out: TripOut): TripVideoOfPage {
    val seen by rememberUpdatedState(view)
    return remember(store, out, choice) {
        TripVideoOfPage(store, { moving, fullHd -> TripFilmWish(choice.solid, seen, moving, fullHd, choice.light) }, out)
    }
}

/**
 * What may be seen of a trip, [sent], its drawing, and whether there is a long stop in it; null when that is nothing. [keep] writes down what is hidden of it ([com.reau.app.trips.TripHidingPlan.keep]).
 */
private class TripMade(val sent: TripSent?, val keep: () -> Boolean) {
    val shape = sent?.let { TripShape.ofParts(it.seen.parts) }
    val longStop = sent?.seen?.hasLongStop() == true

    /** There are altitudes enough to draw it in three dimensions. */
    val rises = shape != null && sent?.let { TripHeights.ofParts(it.seen.parts) } != null
}

/**
 * What [make] makes out of [keys], off the main thread: null until it is there, and again as soon as one of them is another. What was made out of the ones before is never taken for it, and what [make] is given throws
 * when nobody waits for it any more.
 */
@Composable
private fun <T : Any> rememberMade(vararg keys: Any?, make: (alive: () -> Unit) -> T): T? {
    var made by remember(*keys) { mutableStateOf<T?>(null) }
    LaunchedEffect(*keys) { made = withContext(Dispatchers.IO) { make { ensureActive() } } }
    return made
}

/** What the page is to show and have ready: the [kind] on show, the rider's [choice], whether the video's camera moves, and the angle of the page of the trip. */
private class TripWanted(val kind: TripFile, val choice: TripChoiceOfPage, val moving: Boolean, val view: TripView)

/**
 * The [preview] of the kind on show (the picture itself, or a still of the video; null while it is being made), what makes the video of what is seen of a trip, and what is done before either leaves ([TripMade.keep]).
 */
private class TripSheet(val preview: TripPicture?, val film: TripFilm, val keep: () -> Boolean)

/** Null while the trip is being read, and when nothing of it is left to be seen. */
@Composable
private fun rememberSheet(seen: TripMade?, numbers: TripNumbers, wanted: TripWanted, hidden: Boolean): TripSheet? {
    val sent = seen?.sent
    val shape = seen?.shape
    if (sent == null || shape == null) return null
    val context = LocalContext.current
    val locale = displayLocale()
    val filmed = tripCardWords(sent, numbers, wanted.choice.numbers(TripFile.VIDEO), hidden)
    val film = TripFilm(context, TripFilmStory(sent, shape, filmed, numbers, locale)) { ProjectionService.projection.value.phase != Phase.STOPPED }
    val solid = wanted.choice.solid
    val light = wanted.choice.light
    val view = wanted.view
    val preview = when (wanted.kind) {
        TripFile.PICTURE -> {
            val listed = wanted.choice.numbers(TripFile.PICTURE)
            val words = tripCardWords(sent, numbers, listed, hidden)
            rememberMade(sent, numbers, listed, locale, solid, view, light) {
                // Seen from the angle left on the page of the trip.
                val heights = TripHeights.ofParts(sent.seen.parts)?.takeIf { solid }
                val wish = TripFilmWish(solid = true, view, moving = false)
                val standing = heights?.let { tripFilmSolid(sent, shape, it, wish) { times -> context.getString(R.string.trip_solid_taller, times) } }
                val card = TripCard(shape, words, numbers, locale, TripCardLook(standing))
                TripPicture(TripPainter.picture(context, card, TripPaper.of(light)), words.said, TripSent.fileName(listOf(sent.day), "png"))
            }
        }
        TripFile.VIDEO -> rememberMade(sent, numbers, filmed.tags, locale, solid, view, light, wanted.moving) {
            Optional(film.still(TripFilmWish(solid, view, wanted.moving, light = light))?.let { TripPicture(it, filmed.said, "") })
        }?.value
        TripFile.GPX -> null
    }
    return TripSheet(preview, film, seen.keep)
}

/** What [rememberMade] is given for what may come to nothing: a video of a trip with no ride to see has no still. */
private class Optional<T>(val value: T?)

/** Says in the [snackbar] how it went. */
@Composable
internal fun teller(snackbar: SnackbarHostState): (TripOutcome) -> Unit {
    val scope = rememberCoroutineScope()
    val words = mapOf(
        TripOutcome.SAVED to stringResource(R.string.trip_saved), TripOutcome.NOTHING to stringResource(R.string.trip_hide_nothing),
        TripOutcome.FAILED to stringResource(R.string.trip_out_failed), TripOutcome.NO_VIDEO to stringResource(R.string.trip_video_failed),
    )
    return { outcome -> scope.launch { snackbar.showSnackbar(words.getValue(outcome)) } }
}

/** The second of the distances that there are to pick from: 500 m, or 0.3 mi. */
private const val HIDING = 2

/** A PNG loses nothing: it has no quality to choose. */
private const val QUALITY = 100
