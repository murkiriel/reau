package com.reau.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.net.toUri
import com.reau.app.R

/**
 * What the donation sheet ([DonateSheet]) gives and does. Nothing here goes out by itself: the address is text, the QR code is a drawable inside the APK
 * (`donate_qr`, written by scripts/dev/qr_doacao.py), and only a tap on "Carteira" or on Ko-fi hands a link to another app (the wallet, the browser).
 */
object Donation {
    /** The Bitcoin address (bech32, lower case: the case does not change the address, and lower case is how it is copied). */
    const val ADDRESS = "bc1qy9hkl6gdr279hhfsymqfyfqy7qwl59azld2852"

    /** The wallet link (BIP 21, no amount): what "Carteira" opens. */
    const val WALLET_URI = "bitcoin:$ADDRESS"

    /** The Ko-fi page, opened in the browser. */
    const val KOFI_URL = "https://ko-fi.com/reau"

    private const val GROUP = 4

    /** The ways to give. */
    enum class Way { BITCOIN, KOFI }

    /** The order of the ways in the sheet: Bitcoin first, then Ko-fi. Neither is called the preferred one: the order is all there is. */
    val ORDER: List<Way> = listOf(Way.BITCOIN, Way.KOFI)

    /** The address in groups of four, as it is shown, to be checked against what a wallet says (the start and the end). */
    fun grouped(): String = ADDRESS.chunked(GROUP).joinToString(" ")

    /** What "Copiar" puts on the clipboard: the address, in lower case, without the groups' spaces and without `bitcoin:`. */
    fun clipText(): String = ADDRESS.lowercase()

    /**
     * The words to show after a copy: from Android 13 the system shows its own notice of what went to the clipboard, so REau says nothing (two would be
     * one too many); before it, nothing is shown, and REau says "Address copied". Null: say nothing.
     */
    @StringRes
    fun noticeAfterCopy(sdk: Int): Int? = if (sdk < Build.VERSION_CODES.TIRAMISU) R.string.donate_copied else null

    /** Puts [clipText] on the clipboard and returns the notice to show, if any ([noticeAfterCopy]). */
    @StringRes
    fun copyAddress(context: Context): Int? {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("REau", clipText()))
        return noticeAfterCopy(Build.VERSION.SDK_INT)
    }

    /**
     * Opens the wallet link with a wallet app. False when there is none: Android answers an ACTION_VIEW nobody handles with ActivityNotFoundException (and
     * no wallet that is not shown to this app by the package visibility rules is needed to ask: the start itself says).
     */
    fun openWallet(context: Context): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, WALLET_URI.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /**
     * "Tell a friend": Android's share window with a sentence about REau and the site's address ([HelpLinks.SITE]). Not a way to give. A phone with nothing to share with shows the window's own
     * word for it; a start that fails is let go.
     */
    fun share(context: Context) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, context.getString(R.string.donate_share_text, HelpLinks.SITE))
        runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** The notice itself: a Toast, which stays above the sheet's window. */
    fun say(context: Context, @StringRes text: Int) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }
}
