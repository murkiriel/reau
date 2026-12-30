package com.reau.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
 * "Compartilhar ou salvar" of a trip, over its page, or of the several on show, over their list: one has a picture, and all of them go in one GPX file. Each time it is opened the two ends are hidden, whatever was picked the time before. Nothing leaves but at a tap on one of the buttons, and what leaves is what the
 * page shows: a picture made with another distance is there no more once a new one is picked, and the GPX file is made at the tap.
 */
@Composable
internal fun TripShareScreen(trips: List<TripEntry>, numbers: TripNumbers, store: TripStore, view: TripView = TripView(), onBack: () -> Unit) {
    var hiding by rememberSaveable { mutableIntStateOf(HIDING) }
    var speeds by rememberSaveable { mutableStateOf(true) }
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
    val sheet = rememberSheet(seen, numbers, speeds, hidden = meters > 0)
    val picture = sheet?.picture
    val video = rememberVideo(sheet, store, view, out)
    fun writing(file: TripFile): TripWriting = { bytes, alive ->
        when (file) {
            TripFile.GPX -> TripExport(store, meters, alive).write(trips, bytes).run {
                left = if (fileName == null) 0 else this.left
                fileName
            }
            TripFile.VIDEO -> null
            TripFile.PICTURE -> picture?.let {
                // What it hides is written down before it leaves, or it does not leave.
                check(sheet.keep())
                check(it.image.compress(Bitmap.CompressFormat.PNG, QUALITY, bytes))
                it.fileName
            }
        }
    }
    val kept = seen?.sent?.takeIf { meters > 0 }?.let { keptOf(it, trips.single(), numbers) }
    BackHandler(onBack = onBack)
    TripSharePage(
        TripShareUi(
            numbers, hiding, speeds, picture, kept, nothing = seen != null && seen.shape == null, out.busy,
            several = trips.takeIf { it.size > 1 }?.let(TripDays::sumOf), left, video.percent, checking = longStop == null, longStop = longStop == true,
            moving = video.camera(seen), fullHd = video.fullHd, smaller = video.smaller,
        ),
        TripShareActions(
            onBack, { video.giveUp(); hiding = it }, { video.giveUp(); speeds = it },
            onSend = { if (it == TripFile.VIDEO) out.sendVideo(video.filming) else out.send(writing(it)) },
            onSave = { if (it == TripFile.VIDEO) out.saveVideo(video.filming) else out.save(writing(it)) },
            onCancel = out::cancel, onMoving = video::move, onFullHd = video::inFullHd,
        ),
        snackbar,
    )
}

/** Whether what would leave has a long stop in it; null while that is being looked for. */
@Composable
private fun rememberLongStop(trips: List<TripEntry>, seen: TripMade?, store: TripStore, meters: Int): Boolean? =
    if (trips.size == 1) seen?.longStop else rememberMade(trips, meters) { TripExport(store, meters, it).hasLongStop(trips) }

/** How far goes of the one [trip], as [sent], and how far the whole of it is. */
private fun keptOf(sent: TripSent, trip: TripEntry, numbers: TripNumbers): Pair<String, String> =
    numbers.distance(sent.seen.totals.meters.toLong()) to numbers.distance(trip.totals.meters.toLong())

/** The video of the page: [filming] makes it with the film of [sheet] as the choices are now, and says on the way how far it is ([percent], null while none is being made). */
private class TripVideoOfPage(private val sheet: () -> TripSheet?, private val store: TripStore, private val view: () -> TripView, private val out: TripOut) {
    var percent by mutableStateOf<Int?>(null)
        private set

    /** The paths were chosen in three dimensions, on the page of the trip. */
    val solid = store.choices.solid

    var moving by mutableStateOf(store.choices.moving)
        private set
    var fullHd by mutableStateOf(store.choices.fullHd)
        private set

    /** The size of the last video made when it came out smaller than wished, as it is said; null when it did not. */
    var smaller by mutableStateOf<String?>(null)
        private set

    /** What the camera's switch shows; null when it has no place: the video is flat. */
    fun camera(seen: TripMade?): Boolean? = moving.takeIf { solid && seen?.rises == true }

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
            sheet()?.let { of ->
                check(of.keep())
                of.film.make(file, TripFilmWish(store.choices.solid, view(), moving, fullHd), goOn) { percent = it }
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
private fun rememberVideo(sheet: TripSheet?, store: TripStore, view: TripView, out: TripOut): TripVideoOfPage {
    val latest by rememberUpdatedState(sheet)
    val seen by rememberUpdatedState(view)
    return remember(store, out) { TripVideoOfPage({ latest }, store, { seen }, out) }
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

/** The [picture] of what is seen of a trip, null while it is being made, what makes its video, and what is done before either leaves ([TripMade.keep]). */
private class TripSheet(val picture: TripPicture?, val film: TripFilm, val keep: () -> Boolean)

/** Null while the trip is being read, and when nothing of it is left to be seen. */
@Composable
private fun rememberSheet(seen: TripMade?, numbers: TripNumbers, speeds: Boolean, hidden: Boolean): TripSheet? {
    val sent = seen?.sent
    val shape = seen?.shape
    if (sent == null || shape == null) return null
    val context = LocalContext.current
    val locale = displayLocale()
    val words = tripCardWords(sent, numbers, speeds, hidden)
    val picture = rememberMade(sent, numbers, speeds, locale) {
        TripPicture(TripPainter.picture(context, TripCard(shape, words, numbers, locale)), words.said, TripSent.fileName(listOf(sent.day), "png"))
    }
    val story = TripFilmStory(sent, shape, words, numbers, locale, stringResource(R.string.trip_altitude))
    return TripSheet(picture, TripFilm(context, story) { ProjectionService.projection.value.phase != Phase.STOPPED }, seen.keep)
}

/** What is written on the picture of [sent]: its days, hours and numbers are those of what is seen of it. */
@Composable
internal fun tripCardWords(sent: TripSent, numbers: TripNumbers, speeds: Boolean, hidden: Boolean): TripCardWords {
    val day = tripDate(sent.startMs, sent.startOffsetMin)
    val hours = "${tripHour(sent.startMs, sent.startOffsetMin)} – ${tripHour(sent.endMs, sent.endOffsetMin)}"
    val shown = tripFigures(sent.seen.totals, numbers).filter { it.tag in SHOWN || speeds && it.tag in SPEEDS }
    val figures = shown.map { (it.text ?: tripTime((it.ms ?: 0).toLong())) to stringResource(it.label) }
    val tags = shown.map { it.tag }
    val marks = TripCardWords.Marks(
        stringResource(R.string.trip_start), stringResource(R.string.trip_end), stringResource(R.string.trip_no_signal), stringResource(R.string.trip_north),
    )
    val said = if (hidden) stringResource(R.string.trip_hidden) else null
    val (name, under) = if (sent.called.isEmpty()) day to hours else sent.called to "$day · $hours"
    return TripCardWords(name, under, figures, marks, said, tags)
}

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

/** The numbers of a trip that its picture has, by [TripFigure.tag]: what it was, and not how it was standing. */
private val SHOWN = setOf("trip_distance", "trip_total_time", "trip_moving", "trip_climb")
private val SPEEDS = setOf("trip_average_moving", "trip_top")
