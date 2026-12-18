package com.reau.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.reau.app.update.UpdateAnswer

/**
 * What the cards of the home screen remember: the state of the "First steps" card ([FirstSteps]), the last version whose "What's new" was seen ([WhatsNew]) and, for the
 * "new version" card, the last answer of the check for updates and the version the rider dismissed ([com.reau.app.update.UpdateAnswer]).
 *
 * It is a file of its own, apart from [SettingsStore]'s, on purpose: the settings file is written whole by every save of the settings screen (a copy of the settings held in memory
 * would erase what the daily job wrote behind it), and [SettingsStore] reads an empty file as "a new install" for its once-only steps, which a key written by a card must not change.
 */
class HomeCardsStore(private val prefs: SharedPreferences) {
    /** The state of the first steps card. */
    fun firstSteps(): FirstSteps.State = FirstSteps.fromStored(prefs.getString(KEY_FIRST_STEPS, null))

    fun setFirstSteps(state: FirstSteps.State) = prefs.edit { putString(KEY_FIRST_STEPS, state.name) }

    /**
     * The version ([WhatsNew.baseVersion]) whose "What's new" the rider has seen or dismissed, or null when none was kept (a new install that has not opened the app yet, or an update
     * from a version that kept none: [WhatsNew.seenAtOpen] tells them apart).
     */
    fun lastSeenVersion(): String? = prefs.getString(KEY_LAST_SEEN, null)?.takeIf { it.isNotBlank() }

    fun setLastSeenVersion(version: String) = prefs.edit { putString(KEY_LAST_SEEN, version) }

    /** The last good answer of the check for updates ([UpdateAnswer]), or null when none was kept. */
    fun updateAnswer(): UpdateAnswer? {
        val tag = prefs.getString(KEY_UPDATE_TAG, null)?.takeIf { it.isNotBlank() } ?: return null
        return UpdateAnswer(
            tag, prefs.getString(KEY_UPDATE_PAGE, null).orEmpty(), prefs.getString(KEY_UPDATE_COMMIT, null)?.takeIf { it.isNotBlank() },
            prefs.getLong(KEY_UPDATE_AT, 0L), prefs.getString(KEY_UPDATE_APK, null)?.takeIf { it.isNotBlank() },
            prefs.getString(KEY_UPDATE_ASKED_WITH, null)?.takeIf { it.isNotBlank() },
            if (prefs.contains(KEY_UPDATE_PUBLISHED_AT)) prefs.getLong(KEY_UPDATE_PUBLISHED_AT, 0L) else null,
            if (prefs.contains(KEY_UPDATE_COMMIT_AT)) prefs.getLong(KEY_UPDATE_COMMIT_AT, 0L).takeIf { it > 0L } else null,
        )
    }

    /** Keeps [answer] in place of the last one, the values together. */
    fun saveUpdateAnswer(answer: UpdateAnswer) = prefs.edit {
        putString(KEY_UPDATE_TAG, answer.tag)
        putString(KEY_UPDATE_PAGE, answer.pageUrl)
        putString(KEY_UPDATE_COMMIT, answer.commit.orEmpty())
        putLong(KEY_UPDATE_AT, answer.atMs)
        putString(KEY_UPDATE_APK, answer.apkUrl.orEmpty())
        putString(KEY_UPDATE_ASKED_WITH, answer.askedWith.orEmpty())
        // No instant (null: an answer kept by a version before) is no key, so the next answer leaves none of the last one behind.
        if (answer.publishedAtMs != null) putLong(KEY_UPDATE_PUBLISHED_AT, answer.publishedAtMs) else remove(KEY_UPDATE_PUBLISHED_AT)
        if (answer.commitAtMs != null) putLong(KEY_UPDATE_COMMIT_AT, answer.commitAtMs) else remove(KEY_UPDATE_COMMIT_AT)
    }

    /** The key ([com.reau.app.update.UpdateAnswer.key]: the tag, with the commit for a test version) the rider dismissed the "New version" card for, or null: the card never shows for that version again, and shows for any other. */
    fun dismissedUpdate(): String? = prefs.getString(KEY_UPDATE_DISMISSED, null)?.takeIf { it.isNotBlank() }

    fun dismissUpdate(key: String) = prefs.edit { putString(KEY_UPDATE_DISMISSED, key) }

    /**
     * Runs [onChange] each time the answer of the check for updates or the version dismissed is written, by whoever writes it: "Check now", the daily job (behind the screen,
     * with REau open on the home screen) or the card's own dismissing. Returns what ends the watch; the caller keeps the object for as long as it listens.
     */
    fun watch(onChange: () -> Unit): AutoCloseable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == null || key in UPDATE_KEYS) onChange() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return AutoCloseable { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    companion object {
        const val FILE = "reau_home_cards"
        private const val KEY_FIRST_STEPS = "first_steps"
        private const val KEY_LAST_SEEN = "last_seen_version"
        private const val KEY_UPDATE_TAG = "update_tag"
        private const val KEY_UPDATE_PAGE = "update_page"
        private const val KEY_UPDATE_COMMIT = "update_commit"
        private const val KEY_UPDATE_AT = "update_at"
        private const val KEY_UPDATE_APK = "update_apk"
        private const val KEY_UPDATE_ASKED_WITH = "update_asked_with"
        private const val KEY_UPDATE_PUBLISHED_AT = "update_published_at"
        private const val KEY_UPDATE_COMMIT_AT = "update_commit_at"
        private const val KEY_UPDATE_DISMISSED = "update_dismissed"
        private val UPDATE_KEYS = setOf(
            KEY_UPDATE_TAG, KEY_UPDATE_PAGE, KEY_UPDATE_COMMIT, KEY_UPDATE_AT, KEY_UPDATE_APK, KEY_UPDATE_ASKED_WITH, KEY_UPDATE_PUBLISHED_AT,
            KEY_UPDATE_COMMIT_AT, KEY_UPDATE_DISMISSED,
        )

        fun open(context: Context): HomeCardsStore = HomeCardsStore(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    }
}
