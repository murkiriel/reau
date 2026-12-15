package com.reau.app.service

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * The area the Tripper Pod's full screen really gave the picture the last time, one for the phone held upright and one for the phone on its side (width and height in pixels, in that position). Android Auto
 * is told the margin once, when a session begins, and has no message in REau for a new one in the middle of it: so when the real surface is not the one the margin was made for, the real one is kept here and
 * the margin of the next Ligar is worked out for it ([com.reau.app.video.PodVideoPlan.plan]); the session going on only shows the usable rectangle as big as fits. Not a setting of the rider's.
 */
internal class PodAreaStore(private val prefs: SharedPreferences) {
    /** The kept area for the phone [landscape] (on its side) or upright, or null when none was kept. */
    fun get(landscape: Boolean): Pair<Int, Int>? {
        val w = prefs.getInt(key(landscape, "w"), 0)
        val h = prefs.getInt(key(landscape, "h"), 0)
        return if (w > 0 && h > 0) w to h else null
    }

    fun put(landscape: Boolean, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        prefs.edit {
            putInt(key(landscape, "w"), width)
            putInt(key(landscape, "h"), height)
        }
    }

    private fun key(landscape: Boolean, axis: String) = "area_${if (landscape) "landscape" else "upright"}_$axis"

    companion object {
        fun open(context: Context): PodAreaStore = PodAreaStore(context.applicationContext.getSharedPreferences("pod_area", Context.MODE_PRIVATE))
    }
}
