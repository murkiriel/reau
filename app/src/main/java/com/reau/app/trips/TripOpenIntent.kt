package com.reau.app.trips

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/**
 * Whether an intent hands REau a file to look at: "Open with" (VIEW) or "Share" (SEND) of one file. Which types bring REau up is the manifest's alone: here any is taken, and what is in the file says what it is.
 */
internal object TripOpenIntent {
    /** The file of [intent], or null when it brings none that may be read. [own] is REau's package. */
    fun of(intent: Intent, own: String): Uri? = runCatching {
        val file = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        file?.takeIf { takes(intent.flags, it.scheme, it.authority, own) }
    }.getOrNull()

    /** The file of [intent] is asked to be opened, if it brings one: [first] is done before it. [leaves]: REau was started for it. */
    fun ask(intent: Intent?, own: String, leaves: Boolean, first: () -> Unit) {
        val file = of(intent ?: return, own) ?: return
        first()
        TripOpen.ask(file, leaves)
    }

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
