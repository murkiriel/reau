package com.reau.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.reau.app.trips.AndroidTripPhone
import com.reau.app.trips.TripCopy
import com.reau.app.trips.TripGpx
import com.reau.app.trips.TripPost
import com.reau.app.trips.TripRoom
import com.reau.app.trips.TripWatch
import com.reau.app.trips.TripsBack
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Writes what goes out and gives the name of its file, or null when there is nothing to send; the second thing it is given throws when nobody waits for it any more. */
internal typealias TripWriting = (OutputStream, () -> Unit) -> String?

/** How it went, when there is something to say of it. */
internal enum class TripOutcome { SAVED, NOTHING, FAILED }

/**
 * The way out of REau for a trip, in the only file of the trips' code that speaks with another app: a tap on "Compartilhar" ([send]) or on "Salvar" ([save]), and nothing else, gets here. The file is written in the
 * cache first ([TripPost]), so that neither the other app nor the place picked is ever given half of one. [busy] while it is being written, there or in the place picked ([put]).
 */
internal class TripOut(
    private val context: Context, private val scope: CoroutineScope, private val pick: (File) -> Unit, private val onEnd: (TripOutcome) -> Unit,
) {
    var busy by mutableStateOf(false)
        private set

    /** Hands the file to the app that the rider picks in Android's own list. */
    fun send(writing: TripWriting) = ready(writing) { file -> context.startActivity(Intent.createChooser(intentOf(context, file), null)) }

    /** Has the rider pick a place in Android's own page, for the file to be [put] there. */
    fun save(writing: TripWriting) = ready(writing, pick)

    /** Puts [file] in the [place] picked. */
    fun put(file: File?, place: Uri) {
        busy = true
        scope.launch {
            onEnd(if (copied(context, file, place)) TripOutcome.SAVED else TripOutcome.FAILED)
            busy = false
        }
    }

    private fun ready(writing: TripWriting, next: (File) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                var nothing = false
                val file = withContext(Dispatchers.IO) {
                    fun goOn() {
                        ensureActive()
                        seeRoom(context)
                    }
                    TripPost.of(context).put { out -> writing(out, ::goOn).also { nothing = it == null } }
                }
                // A phone with no app for it, or with no page to pick a place in, throws.
                if (file != null && runCatching { next(file) }.isSuccess) {
                    TripPost.tidyLater(context)
                } else {
                    file?.let(TripPost::drop)
                    onEnd(if (nothing) TripOutcome.NOTHING else TripOutcome.FAILED)
                }
            } finally {
                busy = false
            }
        }
    }

    companion object {
        fun typeOf(name: String): String = when (name.substringAfterLast('.')) {
            "gpx" -> TripGpx.MIME
            "zip" -> "application/zip"
            else -> "image/png"
        }

        /** The other app may read this one file, and only while it is at it. */
        private fun intentOf(context: Context, file: File): Intent {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            return Intent(Intent.ACTION_SEND)
                .setType(typeOf(file.name))
                .putExtra(Intent.EXTRA_STREAM, uri)
                .apply { clipData = ClipData.newRawUri(file.name, uri) }
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

/** Years of trips take hundreds of megabytes as text, and the phone is not to be filled for them, nor for the ones of a copy: what stops the recording stops this too, by throwing. */
private fun seeRoom(context: Context) = check(TripRoom.isEnough(AndroidTripPhone.freeBytesOf(context), recording = true))

/** The way out from a page; [onEnd] is told how it went. The file waits for its place also when Android ends REau while the rider picks one. */
@Composable
internal fun rememberTripOut(onEnd: (TripOutcome) -> Unit): TripOut {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onEnd)
    var waiting by rememberSaveable { mutableStateOf<String?>(null) }
    lateinit var out: TripOut
    val places = rememberLauncherForActivityResult(TripPlaces) { place ->
        val file = waiting?.let(TripPost.of(context)::find)
        waiting = null
        if (place != null) out.put(file, place) else file?.let(TripPost::drop)
    }
    out = remember(context, scope, places) {
        TripOut(context, scope, pick = { file ->
            waiting = file.path
            places.launch(file.name)
        }) { latest(it) }
    }
    return out
}

/** Android's page to pick where a file goes, given the name it is to have. It needs no permission: REau may write in the file that the rider made there, and sees nothing else. */
private object TripPlaces : ActivityResultContracts.CreateDocument("*/*") {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).addCategory(Intent.CATEGORY_OPENABLE).setType(TripOut.typeOf(input))
}

/** From the first byte on, with nothing left of what the file had: the rider may have picked one that was there. */
private const val ANEW = "wt"

/** Copies [file] to the [place] picked, also when the page is left meanwhile. One that did not go whole is taken away, or it would pass for the trip; what REau did not begin to write on stays as it was. */
private suspend fun copied(context: Context, file: File?, place: Uri): Boolean = withContext(Dispatchers.IO + NonCancellable) {
    val resolver = context.contentResolver
    var begun = false
    val whole = file != null && runCatching {
        checkNotNull(resolver.openOutputStream(place, ANEW)).use { out ->
            begun = true
            file.inputStream().use { it.copyTo(out) }
        }
    }.isSuccess
    if (begun && !whole) runCatching { DocumentsContract.deleteDocument(resolver, place) }
    file?.let(TripPost::drop)
    whole
}

/** The way in: [pick] has the rider pick a copy of the trips in Android's own page, and that is all that REau reads. [busy] while it does. */
internal class TripIn(val busy: Boolean, val pick: () -> Unit)

/** The way in for a page; [onEnd] is told what came of the copy, or null when it could not even be opened. */
@Composable
internal fun rememberTripIn(onEnd: (TripsBack?) -> Unit): TripIn {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onEnd)
    var busy by remember { mutableStateOf(false) }
    val copies = rememberLauncherForActivityResult(TripCopies) { place ->
        if (place != null) scope.launch {
            busy = true
            latest(brought(context, place))
            busy = false
        }
    }
    // A phone with no page to pick a file in throws.
    return TripIn(busy) { if (!busy && runCatching { copies.launch(arrayOf("*/*")) }.isFailure) latest(null) }
}

/** Android's page to pick a file that is there. All of them can be picked, since not every app that keeps files says that a zip is one: what is no copy brings nothing. */
private object TripCopies : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input).addCategory(Intent.CATEGORY_OPENABLE)
}

/** Keeps the trips of the copy at [place], also when the page is left meanwhile. */
private suspend fun brought(context: Context, place: Uri): TripsBack? {
    var back: TripsBack? = null
    TripWatch.change(context) { store ->
        checkNotNull(context.contentResolver.openInputStream(place)).use { back = TripCopy(store) { seeRoom(context) }.read(it) }
        true
    }
    return back
}
