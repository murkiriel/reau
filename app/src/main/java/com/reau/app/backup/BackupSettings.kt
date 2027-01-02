package com.reau.app.backup

import android.annotation.SuppressLint
import android.content.SharedPreferences
import com.reau.app.dash.DashTrials
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore

/**
 * The settings in a backup: what is stored in [prefs], by the names of [BackupKeys], and back by way of the [SettingsStore] that [open] gives over preferences in memory, so that what comes from a file is read, brought up
 * to date and put within its limits as what this phone stores is. [dev]: this is the Dev build.
 */
internal class BackupSettings(private val prefs: SharedPreferences, private val dev: Boolean, private val open: (SharedPreferences) -> SettingsStore) {
    /** What goes in a backup. The address of a picture that a version of before kept is of this phone, and may say a name: it stays. */
    fun read(): Map<String, Any> = kept().filterNot(::isAddress)

    /** As they are, for [putBack]. */
    fun kept(): Map<String, Any> = stored(prefs)

    /**
     * Puts the settings of a file, [theirs], in place of this phone's, in one writing; one that the file does not have stays as it is here. [fromDev]: the Dev build made the file. [pictures]: there is a picture of the
     * rider's marked here, without which the wallpaper is the default one. False when it did not go to the disk.
     */
    fun write(theirs: Map<String, Any>, fromDev: Boolean, pictures: Boolean): Boolean {
        val new = usable(theirs, fromDev)
        if (new.isEmpty()) return true
        val places = BackupKeys.PLACES.filterKeys { it in new }.values.flatten().toSet()
        val memory = MapPrefs(kept().filterKeys { it !in places } + new)
        val store = open(memory)
        store.save(store.load())
        val now = stored(memory)
        val lost = now[BackupKeys.CARD] == REauSettings.OWN_CARD && !pictures
        return put(if (lost) now + (BackupKeys.CARD to REauSettings.DEFAULT_CARD) else now)
    }

    /** After a writing that failed: what was there ([before]) is there again, and in force. */
    fun putBack(before: Map<String, Any>) {
        put(before)
        open(prefs).load().let { DashTrials.apply(it.dashTrials.on, it.noTimeTrial, dev) }
    }

    /** What of a file is for this build. An experiment of the Dev build goes from a Dev to a Dev alone. */
    private fun usable(theirs: Map<String, Any>, fromDev: Boolean): Map<String, Any> {
        val unsaid = if (fromDev == dev) emptyMap() else BackupKeys.byBuild(fromDev)
        return theirs.filter { (name, value) ->
            BackupKeys.fits(name, value) && (dev && fromDev || name !in BackupKeys.DEV_ONLY) && unsaid[name] != value
        }.filterNot(::isAddress)
    }

    private fun isAddress(setting: Map.Entry<String, Any>) = setting.key == BackupKeys.CARD && setting.value !in CARDS

    private fun stored(from: SharedPreferences): Map<String, Any> = buildMap {
        for ((name, value) in from.all) if (value != null && BackupKeys.fits(name, value)) put(name, value)
    }

    @SuppressLint("ApplySharedPref", "UseKtx") // what is written is asked whether it was: the KTX edit does not say
    private fun put(values: Map<String, Any>): Boolean {
        val edit = prefs.edit()
        for (name in BackupKeys.ALL) if (name !in values) edit.remove(name)
        for ((name, value) in values) {
            when (value) {
                is Int -> edit.putInt(name, value)
                is Boolean -> edit.putBoolean(name, value)
                is String -> edit.putString(name, value)
            }
        }
        return edit.commit()
    }

    private companion object {
        /** The rider's own picture, the default one, and the legibility card. */
        val CARDS = setOf<Any>(REauSettings.OWN_CARD, REauSettings.DEFAULT_CARD, "")
    }
}
