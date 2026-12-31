package com.reau.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import com.reau.app.R
import com.reau.app.settings.AppLanguage
import com.reau.app.settings.AppLanguages
import com.reau.app.ui.components.BrandLinks
import com.reau.app.util.DiagnosticsExport
import java.io.File
import java.io.OutputStream
import kotlin.concurrent.thread

/** "Tell a friend": the message and the story's picture ([FriendCard]) handed to Android's share window at the rider's tap; the message alone when there is no picture. */
internal object FriendShare {
    /** The name of the clip that goes with the picture. */
    private const val CLIP = "REau"

    private const val REOPEN_MS = 1_000L

    private val main by lazy { Handler(Looper.getMainLooper()) }

    private val send = FriendSend(
        work = { job -> thread(name = "friend-card") { job() } },
        later = { job -> main.post(job) },
        settle = { job -> main.postDelayed(job, REOPEN_MS) },
    )

    fun message(context: Context): String = context.getString(R.string.donate_share_message, HelpLinks.SITE, BrandLinks.INSTAGRAM_URL)

    /** [dark]: the theme in force in the app, whose colours the picture takes. */
    fun send(context: Context, dark: Boolean, tap: FriendTap) {
        val words = message(context)
        send.once(tap, { picture(context, dark) }) { open(context, words, it) }
    }

    /**
     * The picture's file, one for each theme and each of the app's languages (another language reads English), written over at each tap: the link another app was
     * given never comes to hold another picture, and there are no more files than these.
     */
    fun fileName(dark: Boolean, language: String?): String {
        val spoken = AppLanguages.fromTag(language).takeUnless { it == AppLanguage.AUTO } ?: AppLanguage.EN
        return "reau-stories-${if (dark) "dark" else "light"}-${spoken.tag.substringBefore('-')}.png"
    }

    /** Draws the picture and writes it; the link to it is what another app can be given. */
    fun picture(context: Context, dark: Boolean): Uri {
        val name = fileName(dark, context.resources.configuration.locales[0].language)
        // In the folder of the cache that REau's provider of files already hands from (file_paths.xml).
        val file = write(File(context.cacheDir, DiagnosticsExport.SHARED_DIR), name) { out ->
            val drawn = FriendCard.picture(context, FriendPaper.of(dark))
            drawn.compress(Bitmap.CompressFormat.PNG, 100, out).also { drawn.recycle() }
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /** [name] in [dir] with what [draw] writes: written beside it and renamed when whole, so that an app still reading the earlier one is never given half. Throws when it cannot. */
    fun write(dir: File, name: String, draw: (OutputStream) -> Boolean): File {
        dir.mkdirs()
        val part = File(dir, "$name.part")
        val file = File(dir, name)
        try {
            check(part.outputStream().buffered().use(draw))
            check(part.renameTo(file))
        } finally {
            part.delete()
        }
        return file
    }

    /** The other app may read this one file, and only while it is at it. */
    fun withPicture(words: String, picture: Uri): Intent = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, picture)
        .putExtra(Intent.EXTRA_TEXT, words)
        .apply { clipData = ClipData.newRawUri(CLIP, picture) }
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    fun wordsAlone(words: String): Intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, words)

    /** A phone with nothing to share with shows the window's own word for it; a start that fails is let go. */
    private fun open(context: Context, words: String, picture: Uri?) {
        fun start(send: Intent) = runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (picture == null || !start(withPicture(words, picture))) start(wordsAlone(words))
    }
}
