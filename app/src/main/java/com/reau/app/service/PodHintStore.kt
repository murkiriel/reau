package com.reau.app.service

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * The count behind the Tripper Pod's one-time tip on its full screen ("small keys? the key with a box and an arrow opens the phone's keyboard"): it is shown on the first [OPENINGS] openings of the screen
 * and never after, and "Got it" turns it off for good. Not a setting of the rider's: it is only the memory of how many times the tip had its turn.
 */
internal class PodHintStore(private val prefs: SharedPreferences) {
    /** True when the tip is turned off for good ("Got it") or has had all its turns. */
    val over: Boolean get() = prefs.getBoolean(KEY_OFF, false) || prefs.getInt(KEY_OPENED, 0) >= OPENINGS

    /** Called once at each opening of the screen: counts it and says whether the tip shows in it. */
    fun takeTurn(): Boolean {
        if (over) return false
        prefs.edit { putInt(KEY_OPENED, prefs.getInt(KEY_OPENED, 0) + 1) }
        return true
    }

    /** "Got it": the tip is never shown again. */
    fun turnOff() = prefs.edit { putBoolean(KEY_OFF, true) }

    companion object {
        /** The openings of the full screen in which the tip shows. */
        const val OPENINGS = 3

        /** How long the tip stays by itself, in milliseconds. */
        const val SHOWN_MS = 6_000L

        private const val KEY_OPENED = "opened"
        private const val KEY_OFF = "off"

        fun open(context: Context): PodHintStore = PodHintStore(context.applicationContext.getSharedPreferences("pod_hint", Context.MODE_PRIVATE))
    }
}
