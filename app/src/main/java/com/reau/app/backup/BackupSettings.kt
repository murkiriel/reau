package com.reau.app.backup

import android.annotation.SuppressLint
import android.content.SharedPreferences
import com.reau.app.dash.DashTrials
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore

/**
 * The settings in a backup: what is stored in [prefs], by the names of [BackupKeys], and back by way of the [SettingsStore] that [open] gives over preferences in memory, so that what comes from a file is read, brought up
 * to date and put within its limits as what this phone stores is. [dev]: this is the Dev build. [mediaTek] as in [BackupTravel].
 */
internal class BackupSettings(
    private val prefs: SharedPreferences, private val dev: Boolean, private val mediaTek: () -> Boolean = { false },
    private val open: (SharedPreferences) -> SettingsStore,
) {
    /** What goes in a backup. The address of a picture that a version of before kept is of this phone, and may say a name: it stays. */
    fun read(): Map<String, Any> = kept().filterKeys(BackupTravel::leaves).filterNot(::isAddress)

    /** As they are, for [putBack]. */
    fun kept(): Map<String, Any> = stored(prefs)

    /**
     * Puts the settings of a file, [theirs], in place of this phone's, in one writing; one that the file does not have stays as it is here. [fromDev]: the Dev build made the file. [pictures]: there is a picture of the
     * rider's marked here, without which the wallpaper is the default one. [places]: where a motorcycle was left is kept here, which only this phone's own settings may have forgotten: with a file that would, whether the
     * trips and the places are kept stays as it is here. False when it did not go to the disk.
     */
    fun write(theirs: Map<String, Any>, fromDev: Boolean, pictures: Boolean, places: Boolean): Boolean {
        val new = usable(theirs, fromDev)
        val forgets = places && !open(merged(new)).load().keepsParked
        val memory = merged(if (forgets) new - OF_PLACES else new)
        val store = open(memory)
        store.save(store.load())
        val now = stored(memory)
        val lost = now[BackupKeys.CARD] == REauSettings.OWN_CARD && !pictures
        return put(if (lost) now + (BackupKeys.CARD to REauSettings.DEFAULT_CARD) else now)
    }

    /** Whether the trips are not recorded here, and would be with the settings of a file. Nothing changes. */
    fun turnsTripsOn(theirs: Map<String, Any>, fromDev: Boolean): Boolean =
        open(merged(usable(theirs, fromDev))).load().recordsTrips && !open(MapPrefs(kept())).load().recordsTrips

    /** This phone's settings in memory, with the [new] ones over them. */
    private fun merged(new: Map<String, Any>): MapPrefs {
        val crops = BackupKeys.PLACES.filterKeys { it in new }.values.flatten().toSet()
        return MapPrefs(kept().filterKeys { it !in crops } + new)
    }

    /** After a writing that failed: what was there ([before]) is there again, and in force. False when it did not go to the disk. */
    fun putBack(before: Map<String, Any>): Boolean {
        val whole = put(before)
        open(prefs).load().let { DashTrials.apply(it.dashTrials.on, it.noTimeTrial, dev) }
        return whole
    }

    /** What of a file is for this build. An experiment of the Dev build goes from a Dev to a Dev alone. */
    private fun usable(theirs: Map<String, Any>, fromDev: Boolean): Map<String, Any> {
        val unsaid = if (fromDev == dev) emptyMap() else BackupKeys.byBuild(fromDev)
        return theirs.filter { (name, value) ->
            BackupKeys.fits(name, value) && (dev && fromDev || name !in BackupKeys.DEV_ONLY) && unsaid[name] != value &&
                BackupTravel.comesIn(name, mediaTek)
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

        /** What says whether the places are kept. */
        val OF_PLACES = setOf("trip_history", "trip_history_answered", "parked_place")
    }
}
