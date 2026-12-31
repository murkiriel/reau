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
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.reau.app.trips.AndroidTripPhone
import com.reau.app.trips.TripCopy
import com.reau.app.trips.TripGpx
import com.reau.app.trips.TripPost
import com.reau.app.trips.TripRoom
import com.reau.app.trips.TripTarget
import com.reau.app.trips.TripWatch
import com.reau.app.trips.TripsBack
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Writes what goes out and gives the name of its file, or null when there is nothing to send; the second thing it is given throws when nobody waits for it any more. */
internal typealias TripWriting = (OutputStream, () -> Unit) -> String?

/** Makes a video in the file that it is given, and gives the name of its file, or null when this phone cannot make it; the second thing it is given is as in [TripWriting]. */
internal typealias TripFilming = (File, () -> Unit) -> String?

/** How it went, when there is something to say of it. */
internal enum class TripOutcome { SAVED, NOTHING, FAILED, NO_VIDEO }

/** One file to be made in [TripPost], telling [make]'s last argument when there is none to make, which is said as [none]. */
private class TripJob(val none: TripOutcome, val make: (TripPost, () -> Unit, () -> Unit) -> File?)

/**
 * The way out of REau for a trip, in the only file of the trips' code that speaks with another app: a tap on "Compartilhar" ([send]) or on "Salvar" ([save]), and nothing else, gets here. The file is written in the
 * cache first ([TripPost]), so that neither the other app nor the place picked is ever given half of one. [busy] while it is being written, there or in the place picked ([put]).
 */
internal class TripOut(
    private val context: Context, private val scope: CoroutineScope, private val pick: (File) -> Unit, private val onEnd: (TripOutcome) -> Unit,
    /** The page was left before the file could go: it is not made, and there is no page to say it on. */
    private val onLeft: () -> Unit,
    /** Runs what opens another app's page once this one is in front: at once, or when the rider comes back to it. */
    private val inFront: suspend (() -> Boolean) -> Boolean,
) {
    var busy by mutableStateOf(false)
        private set

    private var making: Job? = null

    /** Hands the file to the app that the rider picks in Android's own list. */
    fun send(writing: TripWriting) = ready(written(writing), ::share)

    /** Has the rider pick a place in Android's own page, for the file to be [put] there. */
    fun save(writing: TripWriting) = ready(written(writing), pick)

    /** The same two for a video. */
    fun sendVideo(filming: TripFilming) = ready(filmed(filming), ::share)

    fun saveVideo(filming: TripFilming) = ready(filmed(filming), pick)

    /** The file being made, or waiting to go, is not wanted any more: nothing of it stays. */
    fun cancel() {
        making?.cancel()
    }

    private fun share(file: File) = context.startActivity(Intent.createChooser(intentOf(context, file), null))

    private fun written(writing: TripWriting) = TripJob(TripOutcome.NOTHING) { post, goOn, none ->
        post.put { out -> writing(out, goOn).also { if (it == null) none() } }
    }

    private fun filmed(filming: TripFilming) = TripJob(TripOutcome.NO_VIDEO) { post, goOn, none ->
        post.putFile { file -> filming(file, goOn).also { if (it == null) none() } }
    }

    /** Puts [file] in the [place] picked. */
    fun put(file: File?, place: Uri) {
        busy = true
        scope.launch {
            onEnd(if (copied(context, file, place)) TripOutcome.SAVED else TripOutcome.FAILED)
            busy = false
        }
    }

    private fun ready(job: TripJob, next: (File) -> Unit) {
        if (busy) return
        busy = true
        making = scope.launch {
            var made: File? = null
            try {
                var nothing = false
                withContext(Dispatchers.IO) {
                    fun goOn() {
                        ensureActive()
                        seeRoom(context)
                    }
                    made = job.make(TripPost.of(context), ::goOn) { nothing = true }
                }
                val file = made
                // A phone with no app for it, or with no page to pick a place in, throws.
                // The system does not let a page be opened from behind, and says nothing of it. One that waited too long may be gone by then.
                if (file != null && inFront { runCatching { check(file.isFile).also { next(file) } }.isSuccess }) {
                    TripPost.tidyLater(context)
                    made = null
                } else {
                    onEnd(if (nothing) job.none else TripOutcome.FAILED)
                }
            } finally {
                busy = false
                // Not handed to anyone, or given up when it was just ready.
                made?.let(TripPost::drop)
                if (!scope.isActive) onLeft()
            }
        }
    }

    companion object {
        fun typeOf(name: String): String = when (name.substringAfterLast('.')) {
            "gpx" -> TripGpx.MIME
            "zip" -> "application/zip"
            "mp4" -> "video/mp4"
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
internal fun rememberTripOut(onEnd: (TripOutcome) -> Unit, onLeft: () -> Unit = {}): TripOut {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onEnd)
    var waiting by rememberSaveable { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    lateinit var out: TripOut
    val places = rememberLauncherForActivityResult(TripPlaces) { place ->
        val file = waiting?.let(TripPost.of(context)::find)
        waiting = null
        if (place != null) out.put(file, place) else file?.let(TripPost::drop)
    }
    out = remember(context, scope, places, lifecycle) {
        TripOut(context, scope, pick = { file ->
            waiting = file.path
            places.launch(file.name)
        }, onEnd = { latest(it) }, onLeft = onLeft) { open -> lifecycle.withResumed(open) }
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

/** Copies [file] to the [place] picked, also when the page is left meanwhile; true when it went whole. */
private suspend fun copied(context: Context, file: File?, place: Uri): Boolean = withContext(Dispatchers.IO + NonCancellable) {
    val resolver = context.contentResolver
    val there = TripTarget(
        write = { resolver.openOutputStream(place, ANEW) },
        read = { resolver.openInputStream(place) },
        delete = { DocumentsContract.deleteDocument(resolver, place) },
    )
    TripPost.place(file, there)
}

/** The way in: [pick] has the rider pick a copy of the trips in Android's own page, and that is all that REau reads. [busy] while it does. */
internal class TripIn(val busy: Boolean, val pick: () -> Unit)

/** The way in for a page; [onEnd] is told what came of the copy, or null when it could not even be opened. */
@Composable
internal fun rememberTripIn(done: (Int) -> Unit, onEnd: (TripsBack?) -> Unit): TripIn {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onEnd)
    val went by rememberUpdatedState(done)
    var busy by remember { mutableStateOf(false) }
    val copies = rememberLauncherForActivityResult(TripCopies) { place ->
        if (place != null) scope.launch {
            busy = true
            latest(brought(context, place) { went(it) })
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
private suspend fun brought(context: Context, place: Uri, done: (Int) -> Unit): TripsBack? {
    var back: TripsBack? = null
    TripWatch.change(context) { store ->
        val open = { checkNotNull(context.contentResolver.openInputStream(place)) }
        // What cannot even be opened is said as such, and not as a file with no trips.
        open().close()
        back = TripCopy(store) { seeRoom(context) }.read(open, done = done)
        true
    }
    return back
}
