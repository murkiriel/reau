@file:Suppress("MatchingDeclarationName")

package com.reau.app.ui

import android.content.Context
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.Nav
import com.reau.app.PodAutoOpenFor
import com.reau.app.R
import com.reau.app.SettingsPage
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripOffer
import com.reau.app.trips.TripOpen
import com.reau.app.trips.TripOpenIntent
import com.reau.app.trips.TripOpener
import com.reau.app.trips.TripOpening
import com.reau.app.trips.TripRefusal
import com.reau.app.trips.TripTaken
import com.reau.app.trips.TripWatch
import com.reau.app.trips.ask
import com.reau.app.trips.takeIn
import com.reau.app.ui.season.rememberToday
import kotlinx.coroutines.launch

/** What is to be done with the file that was asked for, or that was read, with the terms of use accepted or not and REau on or off. */
internal enum class TripGate { WAIT, BUSY, READ, REFUSE, SHOW }

internal fun tripGate(opening: TripOpening, termsAccepted: Boolean, off: Boolean): TripGate = when {
    // Nothing of a file is read before the terms of use are accepted.
    !termsAccepted -> TripGate.WAIT
    // Never over the picture on the panel, nor over a projection under way: the file is let go of, and the rider told.
    !off -> TripGate.BUSY
    opening is TripOpening.Asked -> TripGate.READ
    opening is TripOpening.Read && opening.opened.refused != null -> TripGate.REFUSE
    else -> TripGate.SHOW
}

/** What is done about [now] with no page to show for it: it is read, or let go of with its reason said. [leave] ends REau when it was started for the file alone. */
internal fun TripOpener.step(now: TripOpening, termsAccepted: Boolean, off: Boolean, say: (Int) -> Unit, leave: () -> Unit) {
    when (tripGate(now, termsAccepted, off)) {
        TripGate.BUSY -> {
            say(R.string.trip_open_busy)
            close()
        }
        TripGate.READ -> read()
        TripGate.REFUSE -> {
            (now as? TripOpening.Read)?.opened?.refused?.let { say(refusalSaid(it)) }
            close()
            if (now.leaves) leave()
        }
        TripGate.WAIT, TripGate.SHOW -> Unit
    }
}

/** The page of the file that was opened, when it is to cover the screen; null otherwise. [off]: REau is not projecting. */
@Composable
internal fun rememberTripOpening(termsAccepted: Boolean, off: Boolean, leave: () -> Unit): TripOpening? {
    val opening by TripOpen.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(opening, termsAccepted, off) {
        opening?.let { TripOpen.step(it, termsAccepted, off, { words -> say(context, words) }, leave) }
    }
    return opening?.takeIf { tripGate(it, termsAccepted, off).let { gate -> gate == TripGate.READ || gate == TripGate.SHOW } }
}

/**
 * Takes the file that [activity] was handed by REau's entry ([TripOpenIntent.handed]): as it starts, and each time it is brought up while it is there. [first]: it did not come back from being closed by the system, so
 * that with a file it was started for that file alone. [before] is done when there is one.
 */
internal fun watchForGpx(activity: ComponentActivity, first: Boolean, before: () -> Unit) {
    fun take(leaves: Boolean) {
        val file = TripOpenIntent.handed.take() ?: return
        before()
        TripOpen.ask(activity, file, leaves)
    }
    take(leaves = first)
    activity.addOnNewIntentListener { take(leaves = false) }
}

/**
 * [under], the app's own screens, with the page of an opened file drawn over them when there is one. They stay as they are underneath, with what they were doing, and are out of reach meanwhile: no touch goes through
 * the page, and a screen reader is told nothing of them.
 */
@Composable
internal fun TripOpenOver(termsAccepted: Boolean, projection: Projection, settings: REauSettings, nav: Nav, leave: () -> Unit, under: @Composable () -> Unit) {
    val opened = rememberTripOpening(termsAccepted, projection.phase == Phase.STOPPED, leave)
    val focus = LocalFocusManager.current
    LaunchedEffect(opened != null) { if (opened != null) focus.clearFocus() }
    Box(if (opened != null) Modifier.clearAndSetSemantics {} else Modifier, propagateMinConstraints = true) { under() }
    PodAutoOpenFor(projection, nav)
    // Over them: the page's own ground (AppTheme's Surface) lets no touch through to what is behind it.
    if (opened != null) TripOpenHost(opened, settings, onImported = { nav.page = SettingsPage.TRIPS }, leave)
}

/** The page of the [opening], with what its buttons do: [onImported] shows the trips once some are kept, [leave] ends REau when it was started for the file alone. */
@Composable
internal fun TripOpenHost(opening: TripOpening, settings: REauSettings, onImported: () -> Unit, leave: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val numbers = rememberTripNumbers(settings.podDistanceUnit, settings.tripperPodInUse())
    var keeping by remember(opening) { mutableStateOf(false) }
    val close = {
        TripOpen.close()
        if (opening.leaves) leave()
    }
    val keep = { offers: List<TripOffer> ->
        keeping = true
        scope.launch {
            var taken = TripTaken(0, 0, offers.size)
            TripWatch.change(context) { store -> store.takeIn(offers).also { taken = it }.failed == 0 }
            say(context, takenSaid(taken))
            // With nothing kept the page stays, to try again. Another file asked meanwhile is not closed with this one.
            if (taken.added + taken.had == 0) {
                keeping = false
            } else if (TripOpen.done(opening)) {
                onImported()
            }
        }
        Unit
    }
    TripOpenPage(TripOpenUi((opening as? TripOpening.Read)?.opened, numbers, rememberToday().toEpochDay(), keeping), close, keep)
}

internal fun takenSaid(taken: TripTaken): Int = when {
    taken.failed > 0 -> R.string.trip_open_failed
    taken.added > 0 -> R.string.trip_open_done
    else -> R.string.trip_open_had
}

internal fun refusalSaid(why: TripRefusal): Int = when (why) {
    TripRefusal.NOT_GPX -> R.string.trip_open_not_gpx
    TripRefusal.BROKEN -> R.string.trip_open_broken
    TripRefusal.TOO_LARGE -> R.string.trip_open_large
    TripRefusal.POINTS_ONLY -> R.string.trip_open_points
    TripRefusal.NO_PATH -> R.string.trip_open_no_path
    TripRefusal.SHORT -> R.string.trip_open_short
    TripRefusal.UNREADABLE -> R.string.trip_open_unreadable
}

private fun say(context: Context, words: Int) = Toast.makeText(context.applicationContext, words, Toast.LENGTH_LONG).show()
