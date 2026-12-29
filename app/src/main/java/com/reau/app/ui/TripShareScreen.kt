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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.trips.TripDays
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripExport
import com.reau.app.trips.TripHiding
import com.reau.app.trips.TripSent
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Compartilhar ou salvar" of a trip, over its page, or of the several on show, over their list: one has a picture, and all of them go in one GPX file. Each time it is opened the two ends are hidden, whatever was picked the time before. Nothing leaves but at a tap on one of the buttons, and what leaves is what the
 * page shows: a picture made with another distance is there no more once a new one is picked, and the GPX file is made at the tap.
 */
@Composable
internal fun TripShareScreen(trips: List<TripEntry>, numbers: TripNumbers, store: TripStore, onBack: () -> Unit) {
    var hiding by rememberSaveable { mutableIntStateOf(HIDING) }
    var speeds by rememberSaveable { mutableStateOf(true) }
    val meters = if (hiding == 0) 0 else numbers.nearby[hiding - 1].first
    val snackbar = remember { SnackbarHostState() }
    val out = rememberTripOut(teller(snackbar))
    var left by remember(trips, meters) { mutableIntStateOf(0) }
    val seen = trips.singleOrNull()?.let { trip ->
        rememberMade(trip, meters) { TripMade(store.read(trip.id)?.let { TripSent.of(trip, it, TripHiding(TripHiding.endsOf(it.points), meters)) }) }
    }
    val picture = if (seen?.sent != null && seen.shape != null) rememberPicture(seen.sent, seen.shape, numbers, speeds, hidden = meters > 0) else null
    fun writing(file: TripFile): TripWriting = { bytes, alive ->
        when (file) {
            TripFile.GPX -> TripExport(store, meters, alive).write(trips, bytes).run {
                left = if (fileName == null) 0 else this.left
                fileName
            }
            TripFile.PICTURE -> picture?.let {
                check(it.image.compress(Bitmap.CompressFormat.PNG, QUALITY, bytes))
                it.fileName
            }
        }
    }
    BackHandler(onBack = onBack)
    TripSharePage(
        TripShareUi(
            numbers, hiding, speeds, picture, nothing = seen != null && seen.shape == null, out.busy,
            several = if (trips.size == 1) null else TripDays.sumOf(trips), left,
        ),
        TripShareActions(onBack, { hiding = it }, { speeds = it }, onSend = { out.send(writing(it)) }, onSave = { out.save(writing(it)) }),
        snackbar,
    )
}

/** What may be seen of a trip, [sent], and its drawing; null when that is nothing. */
private class TripMade(val sent: TripSent?) {
    val shape = sent?.let { TripShape.ofParts(it.seen.parts) }
}

/** What [make] makes out of [keys], off the main thread: null until it is there, and again as soon as one of them is another. What was made out of the ones before is never taken for it. */
@Composable
private fun <T : Any> rememberMade(vararg keys: Any?, make: () -> T): T? {
    var made by remember(*keys) { mutableStateOf<T?>(null) }
    LaunchedEffect(*keys) { made = withContext(Dispatchers.IO) { make() } }
    return made
}

@Composable
private fun rememberPicture(sent: TripSent, shape: TripShape, numbers: TripNumbers, speeds: Boolean, hidden: Boolean): TripPicture? {
    val context = LocalContext.current
    val locale = displayLocale()
    val words = tripCardWords(sent, numbers, speeds, hidden)
    return rememberMade(sent, numbers, speeds, locale) {
        TripPicture(TripPainter.picture(context, TripCard(shape, words, numbers, locale)), words.said, TripSent.fileName(listOf(sent.day), "png"))
    }
}

/** What is written on the picture of [sent]: its days, hours and numbers are those of what is seen of it. */
@Composable
internal fun tripCardWords(sent: TripSent, numbers: TripNumbers, speeds: Boolean, hidden: Boolean): TripCardWords {
    val day = tripDate(sent.startMs, sent.startOffsetMin)
    val hours = "${tripHour(sent.startMs, sent.startOffsetMin)} – ${tripHour(sent.endMs, sent.endOffsetMin)}"
    val figures = tripFigures(sent.seen.totals, numbers).filter { it.tag in SHOWN || speeds && it.tag in SPEEDS }
        .map { (it.text ?: tripTime((it.ms ?: 0).toLong())) to stringResource(it.label) }
    val marks = TripCardWords.Marks(
        stringResource(R.string.trip_start), stringResource(R.string.trip_end), stringResource(R.string.trip_no_signal), stringResource(R.string.trip_north),
    )
    val said = if (hidden) stringResource(R.string.trip_hidden) else null
    return if (sent.called.isEmpty()) TripCardWords(day, hours, figures, marks, said) else TripCardWords(sent.called, "$day · $hours", figures, marks, said)
}

/** Says in the [snackbar] how it went. */
@Composable
internal fun teller(snackbar: SnackbarHostState): (TripOutcome) -> Unit {
    val scope = rememberCoroutineScope()
    val words = mapOf(
        TripOutcome.SAVED to stringResource(R.string.trip_saved), TripOutcome.NOTHING to stringResource(R.string.trip_hide_nothing),
        TripOutcome.FAILED to stringResource(R.string.trip_out_failed),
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
