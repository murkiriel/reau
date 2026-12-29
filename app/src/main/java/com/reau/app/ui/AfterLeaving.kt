package com.reau.app.ui

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes

/** A fixed text of REau's in a message of Android's, which is seen also once the page is gone. It takes no text, only the name of one, so nothing of a ride can go in it. */
internal fun sayAfterLeaving(context: Context, @StringRes words: Int) = Toast.makeText(context.applicationContext, words, Toast.LENGTH_LONG).show()
