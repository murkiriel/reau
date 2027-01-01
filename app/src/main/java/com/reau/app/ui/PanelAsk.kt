package com.reau.app.ui

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.reau.app.dash.DashPairing
import com.reau.app.data.RideDiagnostics
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.PanelOpening
import com.reau.app.settings.PanelQuestionStore
import com.reau.app.settings.PanelType
import com.reau.app.settings.SettingsStore
import com.reau.app.settings.TermsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the app does with the choice of the panel's type (the owner's decisions of 11/12 and 17/12/2026), out of the activity: the question right after the terms of a clean install ([atOpening]), what a
 * Ligar reads before it starts ([start]) and how the answer is kept ([choose]). Files and the Keystore are read here, so [beforeStart] is called off the main thread.
 *
 * The order of a clean install's first opening: the terms (nothing else is on the screen), then this question, then (only after it is answered or closed, and only for the Dash, which is the one with a Wi-Fi to find)
 * Android's location window for the dash's Wi-Fi list ([DashSearch], held back by [searchWaits]), and the main screen with its First steps card under all of it.
 */
internal object PanelAsk {
    /** What a Ligar reads first ([PanelChoice.beforeStart]), from the files of this install; off the main thread. */
    fun beforeStart(context: Context, card: Boolean): Pair<Boolean, Boolean> = PanelChoice.beforeStart(
        card, { DashPairing.open(context).ssid.isNotBlank() }, { SettingsStore.open(context).load() }, { PanelQuestionStore.open(context).question() },
    )

    /**
     * A Ligar's first step, out of the activity: what it reads (off the main thread: the pairing is under a Keystore key, the rest are files), then, on the caller's thread, the question when it
     * is due ([asking] goes up and the Ligar waits for the answer, [choose]) or [go], which carries on with whether the dash's name is known. [ran] runs first, whatever follows.
     */
    fun start(context: Context, scope: CoroutineScope, card: Boolean, ran: () -> Unit, go: (nameKnown: Boolean) -> Unit) {
        scope.launch {
            val (nameKnown, ask) = withContext(Dispatchers.IO) { beforeStart(context, card) }
            ran()
            if (ask) { ligarWaits = true; asking.value = true } else go(nameKnown)
        }
    }

    /**
     * The question right after the terms (and at each opening that finds it still unanswered): read off the main thread, then put on the screen when [PanelOpening.mustAsk]. A Ligar that
     * asks meanwhile is not lost: it only sets [ligarWaits] on the same question.
     */
    suspend fun atOpening(context: Context, termsAccepted: Boolean) {
        if (PanelDirect.raisedAtAccept) return
        val due = withContext(Dispatchers.IO) { PanelOpening.mustAsk(PanelQuestionStore.open(context).question(), termsAccepted) }
        if (due) {
            closedUnanswered = false
            asking.value = true
        }
    }

    /**
     * Whether the dash's Wi-Fi search waits for the question of the opening ([PanelOpening.searchWaitsRead]); read off the main thread. A question already closed in this run answers `false`
     * without opening the files of the question or of the terms, and a failed read counts as "does not wait".
     */
    fun searchWaits(context: Context): Boolean = PanelOpening.searchWaitsRead(
        question = { PanelQuestionStore.open(context).question() },
        termsAccepted = { !com.reau.app.settings.Terms.needsAcceptance(TermsStore.open(context).accepted()) },
        dismissedNow = closedUnanswered,
    )

    /** Whether the question of the panel's type is on the screen (right after the terms of a clean install, or at the first Ligar). */
    val asking = mutableStateOf(false)

    /** A Ligar is waiting for the answer: the answer starts it. Without it the question was the opening's, and the answer only closes it. */
    @Volatile var ligarWaits = false

    /**
     * The question was closed without an answer in this run: the dash's Wi-Fi search no longer waits for it (it asks again at the next opening). It is process-wide state, so it is cleared when the screen that
     * closed the question goes ([PanelAskHost]'s disposal), not only when the next opening asks again ([atOpening]): the next activity of the same process may decide the search in its onResume before that.
     */
    @Volatile var closedUnanswered = false

    /** The rider left the question with back: nothing is kept, and the Ligar that asked (if any) does not start. */
    fun dismiss() {
        ligarWaits = false
        closedUnanswered = true
        asking.value = false
        PanelDirect.atAccept.value = false
    }

    /**
     * The rider's answer: the type is saved in the settings and the question is marked as answered, so it never comes back; the question is closed and [then] goes on, told whether a Ligar was waiting (it
     * starts in the chosen mode; after the opening's question nothing starts). The change is told in the ride log like any other.
     */
    fun choose(context: Context, type: PanelType, then: (ligarWaited: Boolean) -> Unit) {
        val store = SettingsStore.open(context)
        val before = store.load()
        store.save(PanelChoice.withType(before, type))
        PanelQuestionStore.open(context).answered()
        val now = store.load()
        before.changesTo(now).forEach { RideDiagnostics.log("ui", "setting $it") }
        com.reau.app.bikes.BikeWatch.panelChosen(context, before, now)
        val ligar = ligarWaits
        ligarWaits = false
        RideDiagnostics.log("ui", "the rider chose the panel's type in the question ${if (ligar) "of the first Ligar" else "after the terms"}: $type")
        asking.value = false
        PanelDirect.atAccept.value = false
        then(ligar)
    }
}
