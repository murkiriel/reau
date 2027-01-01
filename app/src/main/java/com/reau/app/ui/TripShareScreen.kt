package com.reau.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import com.reau.app.trips.TripEncoder
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripExport
import com.reau.app.trips.TripHeights
import com.reau.app.trips.TripHiding
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripSent
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripStore
import com.reau.app.trips.TripView
import com.reau.app.trips.marksOf
import com.reau.app.trips.nearPins
import kotlinx.coroutines.launch

/**
 * "Compartilhar ou salvar" of a trip, over its page: a picture, a video or a GPX file. Each time it is opened the two ends are hidden, whatever was picked the time before. Nothing leaves but at a tap on one of the buttons, and what
 * leaves is what the page shows: a picture made with another choice is there no more once a new one is picked, and the GPX file is made at the tap. The drawing starts flat or not as on the page of the trip ([view] is the angle left
 * there), and changing it here changes nothing there. [signs] are the points of attention of the ride log, none where it may not be shown ([shownSigns]); the places marked go only where they are shown
 * ([placesShown]), the waypoints of the trip everywhere. The switches are of the picture and the video alone: the GPX file is as it was.
 */
@Composable
internal fun TripShareScreen(
    trip: TripEntry, numbers: TripNumbers, store: TripStore, view: TripView = TripView(), signs: List<TripPoint> = emptyList(),
    placesShown: Boolean = com.reau.app.BuildConfig.DEBUG, onBack: () -> Unit,
) {
    var hiding by rememberSaveable { mutableIntStateOf(HIDING) }
    var kind by rememberSaveable { mutableStateOf(TripFile.PICTURE) }
    val meters = if (hiding == 0) 0 else numbers.nearby[hiding - 1].first
    val snackbar = remember { SnackbarHostState() }
    val out = rememberTripOut(teller(snackbar))
    val seen = rememberMade(trip, meters) {
        val reading = store.read(trip.id)
        val plan = store.cuts.plan(reading?.let { mapOf(trip.id to TripHiding.endsOf(it.points)) }.orEmpty(), meters)
        val marks = if (placesShown) store.marksOf(trip.id) else emptyList()
        TripMade(trip.id, reading?.let { TripSent.of(trip, it, plan.hiding, marks, store.pins.of(trip.id)) }, plan::keep)
    }
    // Looked for before anything may leave: the buttons wait for it.
    val longStop = seen?.longStop
    val choice = rememberChoice(store)
    val video = rememberVideo(store, view, choice, out)
    val toShare = remember(seen, signs, choice.places, choice.signs) {
        TripToShare(TripBeside(seen?.sent?.shown(signs).orEmpty(), seen?.places.orEmpty()), choice.places, choice.signs)
    }
    val sheet = rememberSheet(seen, numbers, TripWanted(kind, choice, video.moving, view, toShare.beside), hidden = meters > 0)
    video.sheet = sheet
    val writing = writingOf(store, trip, meters, sheet, tripPlaceNames(LocalContext.current))
    val sent = seen?.sent?.takeIf { seen.shape != null }
    val kept = sent?.takeIf { meters > 0 }?.let { keptOf(it, trip, numbers) }
    val say = tripSay()
    val card = sent?.let { fileCardOf(it, numbers, say.time) }
    // A tap on what is already picked gives nothing up.
    fun changed(did: Boolean) {
        if (did) video.giveUp()
    }
    BackHandler(onBack = onBack)
    TripSharePage(
        TripShareUi(
            numbers, hiding, sheet?.preview, kept, nothing = seen != null && seen.shape == null, out.busy,
            video.percent, checking = longStop == null, longStop = longStop == true,
            smaller = video.smaller, kind = kind, file = card,
            look = TripShareLook(
                choice.solid, seen?.let { it.rises }, choice.light, video.moving, video.fullHd, listedOf(trip.untimed, choice, kind),
                toShare.places, toShare.signs,
            ),
            untimed = trip.untimed,
        ),
        TripShareActions(
            onBack, { changed(it != hiding); hiding = it },
            onSend = { if (it == TripFile.VIDEO) out.sendVideo(video.filming) else out.send(writing(it)) },
            onSave = { if (it == TripFile.VIDEO) out.saveVideo(video.filming) else out.save(writing(it)) },
            onCancel = out::cancel, onMoving = video::move, onFullHd = video::inFullHd,
            onKind = { kind = it }, onSolid = { changed(choice.threeD(it, seen?.rises == true)) }, onLight = { changed(choice.inLight(it)) },
            onNumbers = { changed(choice.pick(kind, it)) }, onPlaces = { changed(choice.showPlaces(it)) }, onSigns = { changed(choice.showSigns(it)) },
        ),
        snackbar,
    )
}

/** What is written when a file that is no video goes: the GPX of [trip], or the picture on the page. */
private fun writingOf(store: TripStore, trip: TripEntry, meters: Int, sheet: TripSheet?, placeName: ((Int) -> String)?): (TripFile) -> TripWriting = { file ->
    { bytes, alive ->
        when (file) {
            TripFile.GPX -> TripExport(store, meters, placeName, alive).write(trip, bytes).fileName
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

internal fun fileCardOf(sent: TripSent, numbers: TripNumbers, time: (Long) -> String): TripFileCard {
    val totals = sent.seen.totals
    val far = numbers.distance(totals.meters.toLong())
    return TripFileCard(sent.called, TripSent.fileName(listOf(sent.day), "gpx"), far, if (sent.untimed) "" else time(totals.totalMs.toLong()))
}

/** The numbers of a picture or a video: those the rider picked, or, of a trip with no times, the ones it has. */
internal fun listedOf(untimed: Boolean, choice: TripChoiceOfPage, kind: TripFile): List<TripKpi> = if (untimed) TripKpi.UNTIMED else choice.numbers(kind)

/** How far goes of the one [trip], as [sent], and how far the whole of it is. */
private fun keptOf(sent: TripSent, trip: TripEntry, numbers: TripNumbers): Pair<String, String> =
    numbers.distance(sent.seen.totals.meters.toLong()) to numbers.distance(trip.totals.meters.toLong())

@Composable
private fun rememberChoice(store: TripStore): TripChoiceOfPage {
    val drawn = rememberSaveable { mutableStateOf(store.choices.solid) }
    return remember(store) { TripChoiceOfPage(store.choices, drawn) }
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
private class TripMade(id: Long, val sent: TripSent?, val keep: () -> Boolean) {
    /** The flags that may be seen: the places marked and the waypoints near what is seen of the way. */
    val places: List<TripPoint> = sent?.let { of -> of.places.map { it.point((it.atMs - id).toInt()) } + nearPins(of.seen.parts.flatten(), of.pins) }.orEmpty()

    val shape = sent?.let { TripShape.ofParts(it.seen.parts) }
    val longStop = sent?.seen?.hasLongStop() == true

    /** There are altitudes enough to draw it in three dimensions. */
    val rises = shape != null && sent?.let { TripHeights.ofParts(it.seen.parts) } != null
}

/** What the page is to show and have ready: the [kind] on show, the rider's [choice], whether the video's camera moves, and the angle of the page of the trip. */
private class TripWanted(
    val kind: TripFile, val choice: TripChoiceOfPage, val moving: Boolean, val view: TripView, val beside: TripBeside,
)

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
    val resources = LocalResources.current
    val locale = displayLocale()
    val filmed = tripCardWords(sent, numbers, listedOf(sent.untimed, wanted.choice, TripFile.VIDEO), hidden)
    val story = TripFilmStory(sent, shape, filmed, numbers, locale, wanted.beside)
    val film = TripFilm(context, story) { ProjectionService.projection.value.phase != Phase.STOPPED }
    val solid = wanted.choice.solid
    val light = wanted.choice.light
    val view = wanted.view
    val preview = when (wanted.kind) {
        TripFile.PICTURE -> {
            val listed = listedOf(sent.untimed, wanted.choice, TripFile.PICTURE)
            val words = tripCardWords(sent, numbers, listed, hidden)
            rememberDrawn(sent, numbers, listed, locale, solid, view, light, wanted.beside) { alive ->
                // Seen from the angle left on the page of the trip.
                val heights = TripHeights.ofParts(sent.seen.parts)?.takeIf { solid }
                val wish = TripFilmWish(solid = true, view, moving = false, beside = wanted.beside)
                alive()
                val standing = heights?.let { tripFilmSolid(sent, shape, it, wish) { times -> resources.getString(R.string.trip_solid_taller, times) } }
                alive()
                val card = TripCard(shape, words, numbers, locale, TripCardLook(standing, beside = wanted.beside))
                TripPicture(TripPainter.picture(context, card, TripPaper.of(light)), words.said, TripSent.fileName(listOf(sent.day), "png"))
            }
        }
        TripFile.VIDEO -> rememberDrawn(sent, numbers, filmed.tags, locale, solid, view, light, wanted.moving, wanted.beside) { alive ->
            Optional(film.still(TripFilmWish(solid, view, wanted.moving, light = light), alive)?.let { TripPicture(it, filmed.said, "") })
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
