package com.reau.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.reau.app.dash.DashPairing
import com.reau.app.settings.FirstSteps
import com.reau.app.settings.HomeCardsStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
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

/**
 * The [HomeLoad] read ahead by the application, off the main thread, while the activity is still being made (profile of the cold start of 10/12/2026: the first composition came out
 * empty, because the read began only after it, and the screen's content waited for a second frame, 85 to 110 ms later). [REauApp] starts it ([preload]) on its own thread;
 * the first composition of the screen takes it ([take]) when it is in, and when it is not (the read is still going, or the activity is made again later in the process) the screen reads as before ([rememberHomeLoad]).
 *
 * It is taken once: what [HomeLoad.firstSteps] holds is the state at the time of the read, and an activity made again, later in the same process, must read the state as it is then.
 */
internal object HomePreload {
    private var ahead: HomeLoad? = null

    /** Whether [take] was asked already, even in vain: a read that ends after that is of no use to anyone (the activity went on without it) and must not wait for a later activity, with the state of the start. */
    private var asked = false

    /** Reads the [HomeLoad] on the calling thread (a thread that is not the main one) and keeps it for [take], unless [take] was asked before the read ended. */
    fun preload(context: Context) {
        val app = context.applicationContext
        preloadWith { runBlocking { readHomeLoad(Dispatchers.Unconfined, { DashPairing.open(app) }, { HomeCardsStore.open(app) }) } }
    }

    /** [preload] with the read given, so a test can put [take] in the middle of it. */
    internal fun preloadWith(read: () -> HomeLoad) {
        val load = read()
        synchronized(this) { if (!asked) ahead = load }
    }

    /** The load read ahead, once: null when it is not in yet (and then it never will be: the read that ends later is dropped) or was taken already. Never waits for the read, only for the short hand-over. */
    fun take(): HomeLoad? = synchronized(this) {
        asked = true
        ahead.also { ahead = null }
    }

    /** Test-only: the state of a process that was never asked. */
    internal fun testOnlyReset() = synchronized(this) {
        ahead = null
        asked = false
    }
}

/** The [HomeLoad] of this install, or null until it is read (the screen draws nothing meanwhile); already there at the first composition when [HomePreload] had it in time. */
@Composable
internal fun rememberHomeLoad(context: Context): HomeLoad? {
    val first = remember { HomePreload.take() }
    val load: State<HomeLoad?> = produceState<HomeLoad?>(initialValue = first) {
        if (value == null) value = readHomeLoad(Dispatchers.IO, { DashPairing.open(context) }, { HomeCardsStore.open(context) })
    }
    return load.value
}
