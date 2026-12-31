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
import com.reau.app.ui.components.BrandLinks
import com.reau.app.util.DiagnosticsExport
import java.io.File
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * One thing made and handed over at a time: [work] makes it away from the main thread, [later] takes it back there, and a call that comes while one is on its way
 * does nothing. It stays so until [settle] runs what it is given, a moment after the handing over, when the other window has covered the button.
 */
internal class FriendSend(private val work: (() -> Unit) -> Unit, private val later: (() -> Unit) -> Unit, private val settle: (() -> Unit) -> Unit) {
    private val preparing = AtomicBoolean()

    /** [hand] is given what [make] made, or null when it failed, for whatever reason. */
    fun <T> once(make: () -> T, hand: (T?) -> Unit) {
        if (!preparing.compareAndSet(false, true)) return
        work {
            val made = runCatching(make).getOrNull()
            later {
                try {
                    hand(made)
                } finally {
                    settle { preparing.set(false) }
                }
            }
        }
    }
}

/** "Tell a friend": the message and the story's picture ([FriendCard]) handed to Android's share window at the rider's tap; the message alone when there is no picture. */
internal object FriendShare {
    /** Always this one file, written over at each tap, in the folder of the cache that REau's provider of files already hands from (file_paths.xml). */
    const val FILE = "reau-stories.png"
    private const val PART = "$FILE.part"

    private const val REOPEN_MS = 1_000L

    private val main by lazy { Handler(Looper.getMainLooper()) }

    private val send = FriendSend(
        work = { job -> thread(name = "friend-card") { job() } },
        later = { job -> main.post(job) },
        settle = { job -> main.postDelayed(job, REOPEN_MS) },
    )

    fun message(context: Context): String = context.getString(R.string.donate_share_message, HelpLinks.SITE, BrandLinks.INSTAGRAM_URL)

    /** [dark]: the theme in force in the app, whose colours the picture takes. */
    fun send(context: Context, dark: Boolean) {
        val words = message(context)
        send.once({ picture(context, dark) }) { open(context, words, it) }
    }

    /** Draws the picture and writes it; the link to it is what another app can be given. */
    fun picture(context: Context, dark: Boolean): Uri {
        val file = write(File(context.cacheDir, DiagnosticsExport.SHARED_DIR)) { out ->
            val drawn = FriendCard.picture(context, FriendPaper.of(dark))
            drawn.compress(Bitmap.CompressFormat.PNG, 100, out).also { drawn.recycle() }
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /** [FILE] in [dir] with what [draw] writes: written beside it and renamed when whole, so that an app still reading the earlier one is never given half. Throws when it cannot. */
    fun write(dir: File, draw: (OutputStream) -> Boolean): File {
        dir.mkdirs()
        val part = File(dir, PART)
        val file = File(dir, FILE)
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
        .apply { clipData = ClipData.newRawUri(FILE, picture) }
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    fun wordsAlone(words: String): Intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, words)

    /** A phone with nothing to share with shows the window's own word for it; a start that fails is let go. */
    private fun open(context: Context, words: String, picture: Uri?) {
        fun start(send: Intent) = runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (picture == null || !start(withPicture(words, picture))) start(wordsAlone(words))
    }
}
