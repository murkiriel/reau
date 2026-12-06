package com.reau.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * What the cards of the home screen remember: the state of the "First steps" card ([FirstSteps]) and, for the "new version" card, the last answer of the check for updates and the
 * version the rider dismissed ([com.reau.app.update.UpdateAnswer]).
 *
 * It is a file of its own, apart from [SettingsStore]'s, on purpose: the settings file is written whole by every save of the settings screen (a copy of the settings held in memory
 * would erase what the daily job wrote behind it), and [SettingsStore] reads an empty file as "a new install" for its once-only steps, which a key written by a card must not change.
 */
class HomeCardsStore(private val prefs: SharedPreferences) {
    /** The state of the first steps card. */
    fun firstSteps(): FirstSteps.State = FirstSteps.fromStored(prefs.getString(KEY_FIRST_STEPS, null))

    fun setFirstSteps(state: FirstSteps.State) = prefs.edit { putString(KEY_FIRST_STEPS, state.name) }

    companion object {
        const val FILE = "reau_home_cards"
        private const val KEY_FIRST_STEPS = "first_steps"

        fun open(context: Context): HomeCardsStore = HomeCardsStore(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    }
}
