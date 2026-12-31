package com.reau.app.trips

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import java.util.concurrent.atomic.AtomicReference

/**
 * Whether an intent hands REau a file to look at: "Open with" (VIEW) or "Share" (SEND) of one file. Which types bring REau up is the manifest's alone: here any is taken, and what is in the file says what it is.
 */
internal object TripOpenIntent {
    /** The file on its way from REau's entry to its screen. */
    val handed = TripHandoff<Uri>()

    /** The file of [intent], or null when it brings none that may be read. [own] is REau's package. */
    fun of(intent: Intent, own: String): Uri? = runCatching {
        val file = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        file?.takeIf { takes(intent.flags, it.scheme, it.authority, own) }
    }.getOrNull()

    /**
     * Only a `content:` address: a `file:` one could point at REau's own files, and so could one of its own provider. An intent given back by the recent apps is the old one, and opening REau again from there is not
     * asking for its file.
     */
    fun takes(flags: Int, scheme: String?, authority: String?, own: String): Boolean {
        if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0 || scheme != "content" || authority == null) return false
        // An address may have the user's number before its authority.
        val of = authority.substringAfterLast('@')
        return of != own && !of.startsWith("$own.")
    }
}

/**
 * What the entry that other apps reach (OpenGpxActivity) hands to the screen, in memory and taken once. The screen takes a file from here alone, never from its own intent: one made up by another app says nothing, and one
 * given again, by a recreation or the recent apps, finds nothing.
 */
internal class TripHandoff<T : Any> {
    private val pending = AtomicReference<T?>()

    fun hand(file: T) = pending.set(file)

    fun take(): T? = pending.getAndSet(null)
}
