package com.reau.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.reau.app.card.WallpaperPick
import com.reau.app.data.RideDiagnostics

/**
 * The two ways the rider chooses something for the wallpaper: the system's photo picker (pictures and videos) and its file picker, for what the first does not show. Made as the activity
 * is, before it starts, which is when a result may be asked for; [picked] is told the choice. A lasting permission to read what was chosen is asked for, so a video can be cut again from its
 * original later; whoever takes the choice gives it back when nothing uses it ([com.reau.app.card.WallpaperIntake]).
 */
class WallpaperPickers(private val activity: ComponentActivity, private val picked: (Uri) -> Unit) {
    private val pickMedia = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) take(uri) }
    private val pickDocument = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) take(uri) }

    private fun take(uri: Uri) {
        // Not every provider gives a lasting one: then the video is only cut now, and choosing it again is the way to change it.
        runCatching { activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        picked(uri)
    }

    fun photo() {
        pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }

    fun file() {
        // A phone with no file picker: the photo picker is still there.
        runCatching { pickDocument.launch(WallpaperPick.FILE_TYPES) }
            .onFailure { RideDiagnostics.log("wallpaper", "the file picker did not open (${it.javaClass.simpleName})") }
    }
}
