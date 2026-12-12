package com.reau.app.ui

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.reau.app.dash.DashPairing
import com.reau.app.data.RideDiagnostics
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.PanelQuestionStore
import com.reau.app.settings.PanelType
import com.reau.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What a Ligar does with the choice of the panel's type (the owner's decision of 11/12/2026), out of the activity: what it reads before it starts and how it keeps the answer of the question of the
 * first Ligar. Files and the Keystore are read here, so [beforeStart] is called off the main thread.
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
            if (ask) asking.value = true else go(nameKnown)
        }
    }

    /** Whether the question of the panel's type is on the screen (the first Ligar of a clean install, Dev build only). */
    val asking = mutableStateOf(false)

    /**
     * The rider's answer: the type is saved in the settings and the question is marked as answered, so it never comes back; the question is closed and [then] goes on (the Ligar that asked starts in the
     * chosen mode). The change is told in the ride log like any other.
     */
    fun choose(context: Context, type: PanelType, then: () -> Unit) {
        val store = SettingsStore.open(context)
        val before = store.load()
        store.save(PanelChoice.withType(before, type))
        PanelQuestionStore.open(context).answered()
        before.changesTo(store.load()).forEach { RideDiagnostics.log("ui", "setting $it") }
        RideDiagnostics.log("ui", "the rider chose the panel's type in the question of the first Ligar: $type")
        asking.value = false
        then()
    }
}
