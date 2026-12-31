package com.reau.app.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.reau.app.data.LockModeNotice
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import com.reau.app.trips.TripOpen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long after an opening the main screen is looked at: what an opening raises by itself (a permission's window, a notice) is up by then. */
private const val SETTLE_MS = 1_500L

/**
 * The screen's side of [DonatePrompt]: it follows the activity's starts and stops, is told of the rider's touches and of the main screen being on show ([OnMainScreen]), and looks once, shortly
 * after an opening at which the sheet is due. If the main screen is not on show and [free] then, or the rider already touched it, left it or came by the shortcut or the tile, nothing opens and
 * the sheet stays owed for the next opening: it never opens in the middle of use. What is kept ([Book]) stays on the phone and goes to no log.
 */
internal class DonateAutoOpen(
    private val book: () -> Book,
    private val free: (mainScreen: Boolean) -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val settle: suspend () -> Unit = { delay(SETTLE_MS) },
) : DefaultLifecycleObserver {
    /** Changes with whatever makes a pending look worth nothing. */
    private var turn = 0
    private var appWasClosed = false
    private var byShortcut = false
    private var mainScreen = false

    /** The activity was made: with no saved state, the app was closed before. */
    fun created(withNoSavedState: Boolean): DonateAutoOpen {
        appWasClosed = withNoSavedState
        return this
    }

    override fun onStart(owner: LifecycleOwner) = started(owner.lifecycleScope)

    /** The main screen came to the front: the opening, if it is one, is counted off the main thread, and looked at if the sheet is due. */
    fun started(scope: CoroutineScope) {
        val closed = appWasClosed
        appWasClosed = false
        val now = clock()
        val mine = ++turn
        scope.launch {
            if (!withContext(io) { book().count(closed, now) }) return@launch
            settle()
            if (mine != turn || byShortcut || !free(mainScreen)) return@launch
            book().shown(clock())
            raised.value = true
        }
    }

    /** The opening came by the shortcut or the tile, which switch the projection on: nothing opens over it, until the screen is left. */
    fun shortcut() {
        byShortcut = true
    }

    fun touched() {
        turn++
    }

    override fun onStop(owner: LifecycleOwner) = stopped()

    fun stopped() {
        turn++
        byShortcut = false
        raised.value = false
        book().left(clock())
    }

    /** Put in the composition of the main screen: it is on show while this is. */
    @Composable
    fun OnMainScreen() {
        DisposableEffect(this) {
            shown(true)
            onDispose { shown(false) }
        }
    }

    fun shown(onShow: Boolean) {
        mainScreen = onShow
    }

    /** What is kept, in a file of its own ([PanelAsk]'s first look reads the others to tell a new install). Times are the phone's clock in epoch ms. */
    class Book(private val prefs: SharedPreferences) {
        fun state() = DonatePrompt.State(prefs.getInt(OPENINGS, 0), prefs.getLong(SHOWN_AT, 0L))

        /** Counts this coming to the front if it is an opening; whether the sheet is due at it. */
        fun count(appWasClosed: Boolean, nowMs: Long): Boolean {
            if (!DonatePrompt.isOpening(appWasClosed, prefs.getLong(LEFT_AT, 0L), nowMs)) return false
            val now = DonatePrompt.opened(state(), nowMs)
            keep(now)
            return DonatePrompt.due(now, nowMs)
        }

        fun shown(nowMs: Long) = keep(DonatePrompt.shown(nowMs))

        fun left(nowMs: Long) = prefs.edit { putLong(LEFT_AT, nowMs) }

        private fun keep(state: DonatePrompt.State) = prefs.edit {
            putInt(OPENINGS, state.openings)
            putLong(SHOWN_AT, state.shownAtMs)
        }

        companion object {
            private const val NAME = "reau_donate_prompt"
            private const val OPENINGS = "openings"
            private const val SHOWN_AT = "shown_at"
            private const val LEFT_AT = "left_at"

            fun open(context: Context) = Book((context.applicationContext ?: context).getSharedPreferences(NAME, Context.MODE_PRIVATE))
        }
    }

    companion object {
        /** The sheet is to open by itself now: [DonateAction] takes it, opens and puts it back to false. */
        val raised = mutableStateOf(false)
    }
}

/**
 * The [DonateAutoOpen] of [activity], which alone knows whether a Ligar is on its way ([starting]) and whether the phone or REau's lock mode has the screen ([locked]); the rest of what is on
 * the screen ([DonatePrompt.free]) is read at the look.
 */
internal fun donateAutoOf(activity: ComponentActivity, starting: () -> Boolean, locked: () -> Boolean) = DonateAutoOpen(
    { DonateAutoOpen.Book.open(activity) },
    { mainScreen ->
        val projection = ProjectionService.projection.value
        DonatePrompt.free(
            DonatePrompt.Screen(
                resumed = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED), mainScreen = mainScreen,
                panelAsking = PanelAsk.asking.value, lockNotice = LockModeNotice.pending.value != null,
                // The page of a file that was opened (TripOpenOver) is drawn over the main screen, and the sheet would be over it.
                overlayOpen = OpenWindows.any || TripOpen.state.value != null,
                projectionStopped = projection.phase == Phase.STOPPED && !projection.stopping, starting = starting(), locked = locked(),
            ),
        )
    },
)
