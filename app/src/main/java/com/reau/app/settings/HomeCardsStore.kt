package com.reau.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.reau.app.update.UpdateAnswer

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

    /** The last good answer of the check for updates ([UpdateAnswer]), or null when none was kept. */
    fun updateAnswer(): UpdateAnswer? {
        val tag = prefs.getString(KEY_UPDATE_TAG, null)?.takeIf { it.isNotBlank() } ?: return null
        return UpdateAnswer(
            tag, prefs.getString(KEY_UPDATE_PAGE, null).orEmpty(), prefs.getString(KEY_UPDATE_COMMIT, null)?.takeIf { it.isNotBlank() },
            prefs.getLong(KEY_UPDATE_AT, 0L),
        )
    }

    /** Keeps [answer] in place of the last one, the four values together. */
    fun saveUpdateAnswer(answer: UpdateAnswer) = prefs.edit {
        putString(KEY_UPDATE_TAG, answer.tag)
        putString(KEY_UPDATE_PAGE, answer.pageUrl)
        putString(KEY_UPDATE_COMMIT, answer.commit.orEmpty())
        putLong(KEY_UPDATE_AT, answer.atMs)
    }

    /** The tag the rider dismissed the "New version" card for, or null: the card never shows for that version again, and shows for any other. */
    fun dismissedUpdate(): String? = prefs.getString(KEY_UPDATE_DISMISSED, null)?.takeIf { it.isNotBlank() }

    fun dismissUpdate(tag: String) = prefs.edit { putString(KEY_UPDATE_DISMISSED, tag) }

    companion object {
        const val FILE = "reau_home_cards"
        private const val KEY_FIRST_STEPS = "first_steps"
        private const val KEY_UPDATE_TAG = "update_tag"
        private const val KEY_UPDATE_PAGE = "update_page"
        private const val KEY_UPDATE_COMMIT = "update_commit"
        private const val KEY_UPDATE_AT = "update_at"
        private const val KEY_UPDATE_DISMISSED = "update_dismissed"

        fun open(context: Context): HomeCardsStore = HomeCardsStore(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    }
}
