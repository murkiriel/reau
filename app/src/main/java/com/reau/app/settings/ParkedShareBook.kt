package com.reau.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Whether the one place of "Onde estacionei" that an earlier version kept was given to its panel ([com.reau.app.trips.shareOutParked]). A yes or a no, and nothing of the place. */
internal class ParkedShareBook(private val prefs: SharedPreferences) {
    val done: Boolean get() = prefs.getBoolean(DONE, false)

    /** At once: what the recorder writes next is already the chosen panel's. */
    fun mark() = prefs.edit(commit = true) { putBoolean(DONE, true) }

    companion object {
        private const val DONE = "done"

        fun open(context: Context) = ParkedShareBook(context.getSharedPreferences("parked_by_panel", Context.MODE_PRIVATE))
    }
}
