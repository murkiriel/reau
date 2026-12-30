package com.reau.app.ui

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes

/**
 * A fixed text of REau's in a message of Android's, which is seen also once the page is gone. It takes no text, only the name of one, so nothing of a ride can go in it.
 * The text is read from the page's [context], which has the language chosen in REau also on Android 10 to 12, where the application's keeps the phone's.
 */
internal fun sayAfterLeaving(context: Context, @StringRes words: Int) =
    Toast.makeText(context.applicationContext, context.getString(words), Toast.LENGTH_LONG).show()
