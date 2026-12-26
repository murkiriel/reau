package com.reau.app.ui

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.reau.app.card.WallpaperPick
import com.reau.app.data.RideDiagnostics

/**
 * The two ways the rider chooses something for the wallpaper: the system's photo picker (pictures and videos) and its file picker, for what the first does not show. Made as the activity
 * is, before it starts, which is when a result may be asked for; [picked] is told the choice.
 */
class WallpaperPickers(activity: ComponentActivity, private val picked: (Uri) -> Unit) {
    private val pickMedia = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) picked(uri) }
    private val pickDocument = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) picked(uri) }

    fun photo() {
        pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }

    fun file() {
        // A phone with no file picker: the photo picker is still there.
        runCatching { pickDocument.launch(WallpaperPick.FILE_TYPES) }
            .onFailure { RideDiagnostics.log("wallpaper", "the file picker did not open (${it.javaClass.simpleName})") }
    }
}
