package com.reau.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Whether REau was installed where it was not in use ([bornNew]), or over one that was, as its first start found it, before the terms of use are accepted; kept for good, or a new install would look like an update a moment
 * later. A new install records its trips from the accepting of the terms, which tell of it; an update is asked first. A file of its own, apart from the settings', which read an empty file as a new install.
 */
class InstallStore(private val prefs: SharedPreferences) {
    /** False also while there was no first look: then the rider is asked. */
    fun bornNew(): Boolean = prefs.getBoolean(KEY, false)

    /** The first look, once: [used] says whether the files of a used install are there ([PanelChoice.Install.used]), and is not asked again. */
    fun look(used: () -> Boolean) {
        if (!prefs.contains(KEY)) prefs.edit { putBoolean(KEY, !used()) }
    }

    companion object {
        const val FILE = "reau_install"
        private const val KEY = "born_new"

        fun open(context: Context) = InstallStore((context.applicationContext ?: context).getSharedPreferences(FILE, Context.MODE_PRIVATE))

        /** At the start of the app ([com.reau.app.REauApp]), before it writes anything of its own. */
        fun lookAtStart(context: Context) = open(context).look { PanelQuestionStore.installOf(context).used }

        /** A new install whose rider has accepted the terms: that is its answer to the recording of the trips. */
        fun answeredByBirth(context: Context): Boolean = open(context).bornNew() && !Terms.needsAcceptance(TermsStore.open(context).accepted())
    }
}
