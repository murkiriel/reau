package com.reau.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import com.reau.app.dash.DashPairing
import com.reau.app.settings.FirstSteps
import com.reau.app.settings.HomeCardsStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the main screen needs of the disk before it can be drawn right (B4): the rider's dash pairing (the preferences under an Android Keystore key, the heaviest of the opens), the
 * home cards' store and the state of the "First steps" card it holds. Read together, off the main thread ([readHomeLoad]): the screen draws nothing until it is in
 * ([rememberHomeLoad]), so nothing is drawn from a guess that the read then takes back (the "First steps" card, and the "What's new" card that waits for it, are never drawn and gone).
 */
internal class HomeLoad(val pairingStore: DashPairing, val homeCards: HomeCardsStore, val firstSteps: FirstSteps.State)

/**
 * Opens the stores with [openPairing] and [openCards] and reads the first steps' state, all on [dispatcher] (the I/O one in the app), not on the thread that asks. The pairing is also
 * [DashPairing.warm]ed there, so that its values, which the screen reads again at each recomposition and at each change, are in memory already when it takes them back on the main thread.
 * A read that fails (the Keystore, a preferences file) does not stop the screen: the warming is only lost (the values are then read, and fall back to their defaults, where they are used), and the
 * first steps' state is [FirstSteps.State.UNKNOWN] (the first look decides again), the same as a new install.
 */
internal suspend fun readHomeLoad(
    dispatcher: CoroutineDispatcher,
    openPairing: () -> DashPairing,
    openCards: () -> HomeCardsStore,
): HomeLoad = withContext(dispatcher) {
    val pairing = openPairing().also { runCatching { it.warm() } }
    val cards = openCards()
    HomeLoad(pairing, cards, runCatching { cards.firstSteps() }.getOrDefault(FirstSteps.State.UNKNOWN))
}

/** The [HomeLoad] of this install, or null until it is read (the screen draws nothing meanwhile). */
@Composable
internal fun rememberHomeLoad(context: Context): HomeLoad? {
    val load: State<HomeLoad?> = produceState<HomeLoad?>(null) {
        value = readHomeLoad(Dispatchers.IO, { DashPairing.open(context) }, { HomeCardsStore.open(context) })
    }
    return load.value
}
