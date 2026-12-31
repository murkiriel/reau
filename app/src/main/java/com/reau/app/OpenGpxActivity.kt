package com.reau.app

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.reau.app.trips.TripOpenIntent

/**
 * Where "Open with" and "Share" of a GPX file arrive: no screen of its own. It checks what was handed over ([TripOpenIntent]), passes it on to [MainActivity], with the right to read it, and ends. A screen apart, so
 * that MainActivity stays as it is: with one of a single task, coming back by the icon or the notification would close what REau had opened on top of it.
 */
class OpenGpxActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only the first time: a recreation has the same intent.
        val file = if (savedInstanceState == null) intent?.let { TripOpenIntent.of(it, packageName) } else null
        file?.let(::forward)
        finish()
    }

    private fun forward(file: Uri) {
        TripOpenIntent.handed.hand(file)
        // Like the icon's own intent, so that REau's task takes the icon's next tap as its own, and does not open a second screen over this one.
        val on = Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val granted = Intent(on).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, file) }
        // One who handed an address without the right to read it: REau still opens, and says that the file could not be read.
        if (runCatching { startActivity(granted) }.isFailure) startActivity(on)
    }
}
