package com.reau.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

/**
 * The way from the selector of the panel's type (the button that shows with the Pod chosen) to the pod's lab screen. The screen is an activity of the debug build only (`src/debug`, declared in its manifest, in the
 * package `com.reau.app.debug` that a release never has), so it is named here as text: a release has the selector of the panel's type but neither the class nor the button (PanelChoice.labShown), and what it does not have cannot be opened.
 */
internal object PodLabEntry {
    /** The class of the lab's activity in the debug build. */
    const val ACTIVITY = "com.reau.app.debug.PodLabActivity"

    /** The intent that opens the lab (explicit: the activity is not exported and has no filter). */
    fun intent(context: Context): Intent = Intent().setClassName(context.packageName, ACTIVITY)

    /** Opens the lab; a build without it (a release) does nothing. */
    fun open(context: Context) {
        try {
            context.startActivity(intent(context).also { if (context !is Activity) it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        } catch (_: ActivityNotFoundException) {
            // No lab in this build: nothing to open.
        }
    }
}
