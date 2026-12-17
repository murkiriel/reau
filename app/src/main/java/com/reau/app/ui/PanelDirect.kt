package com.reau.app.ui

import android.content.Context
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.PanelOpening
import com.reau.app.settings.PanelQuestionStore
import com.reau.app.settings.TermsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * From the terms straight to the question of the panel (the owner's report of 17/12/2026, a clean install of the Dev build: the main screen blinked between them). While the terms are on the screen the
 * question's file is read ([readOpeningDue]); the accepting of them ([accept]) puts the question up in the very frame in which they go, and while it is up the main screen is not drawn at all ([coversScreen]):
 * the question is the screen's own content, not a window over the main screen. The question of a later opening, or of a Ligar, stays a window ([PanelAsk]).
 */
internal object PanelDirect {
    /**
     * Read while the terms are on the screen (the rider takes a while to read them): whether the question of the opening will be due when they are accepted, so that [accept] can put it on the screen in the
     * very frame in which the terms go, with no look at the main screen between them. A build without the choice answers `false` before it opens any file; a read that fails leaves it unknown (`null`).
     */
    suspend fun readOpeningDue(context: Context) {
        if (!PanelChoice.enabled()) { openingDue = false; return }
        openingDue = withContext(Dispatchers.IO) { dueAtAccept(context) }
    }

    private fun dueAtAccept(context: Context): Boolean? =
        runCatching { PanelOpening.mustAsk(PanelQuestionStore.open(context).question(), termsAccepted = true) }.getOrNull()

    /**
     * The rider accepted the terms: they are kept ([TermsStore.accept]) and the question of the opening goes up now, at once, if the read made while they were shown found it due ([PanelOpening.raisedAtAccept]);
     * the screen then draws it in the place of the main screen, in the frame in which the terms go.
     */
    fun accept(terms: TermsStore) {
        terms.accept()
        if (!PanelOpening.raisedAtAccept(openingDue)) return
        raisedAtAccept = true
        PanelAsk.closedUnanswered = false
        atAccept.value = true
        PanelAsk.asking.value = true
    }

    /** What was read and raised at the accept goes with the screen that read it ([PanelAskHost]'s disposal). */
    fun forgetOpening() {
        openingDue = null
        raisedAtAccept = false
        atAccept.value = false
    }

    /** Whether the question of the opening is drawn as the screen's own content, in the place of the main screen ([PanelOpening.coversScreen]). */
    fun coversScreen(termsAccepted: Boolean): Boolean = PanelOpening.coversScreen(PanelAsk.asking.value, atAccept.value, termsAccepted)

    /** The question was raised by the accepting of the terms (not by a later opening or a Ligar): it is the screen's content, not a window. */
    val atAccept = androidx.compose.runtime.mutableStateOf(false)

    /** What [readOpeningDue] found while the terms were shown; `null` until it comes in. */
    @Volatile var openingDue: Boolean? = null

    /** [accept] raised the question: the look for it after the terms ([PanelAsk.atOpening]) has nothing left to do (and must not ask again a question the rider just closed). */
    @Volatile var raisedAtAccept = false
}
