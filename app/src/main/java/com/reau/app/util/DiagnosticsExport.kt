// The recordings go in the same zip when the rider wants them (zipDirs, write's withRecordings), and the share
// intent goes through REau's FileProvider.
package com.reau.app.util

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.reau.app.bikes.names
import com.reau.app.settings.PanelType
import androidx.core.content.FileProvider
import com.reau.app.R
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/**
 * Zips [com.reau.app.data.RideDiagnostics]' log directory so it can be shared straight
 * from Settings ("Compartilhar registros") instead of needing `adb pull` on a computer.
 */
object DiagnosticsExport {
    /** The recordings of Ajustes → Depuração, under the app's internal files (SessionRecorder, VideoLoop). */
    private val RECORDINGS = listOf("video", "sessions")

    /** Pure zipping, independent of Context so it can run in a plain JVM unit test. Every regular
     *  file directly inside [sourceDir] becomes one zip entry (flat — the diag dir has no
     *  subdirectories today); returns the number of files written. */
    internal fun zipDir(sourceDir: File, destZip: File): Int {
        var count = 0
        ZipOutputStream(FileOutputStream(destZip)).use { zos ->
            val files = sourceDir.listFiles()?.filter { it.isFile }.orEmpty().sortedBy { it.name }
            for (f in files) {
                zos.putNextEntry(ZipEntry(f.name))
                FileInputStream(f).use { it.copyTo(zos) }
                zos.closeEntry()
                count++
            }
        }
        return count
    }

    /** The first entry of an exported zip: what the app was when it was exported. */
    internal const val HEADER_ENTRY = MaskedZip.HEADER_ENTRY

    /**
     * As [zipDir], for several folders in one zip: each source's files go under its name ("" for the top). With a [header], it is the first entry.
     * The files of the top ("" : the text logs) go through [LogMask], the same masking as the collection script's (the dash's Wi-Fi name, the MACs
     * and the other networks' names), with [maskNames] (more names to hide wherever they stand) added to the ones the logs themselves say; the
     * recordings (`video`, `sessions`) are binary and go as they are. [mask] false only for a caller that wants the raw files.
     */
    @Suppress("LongParameterList") // the secrets are one more list beside the names: bundling them would only move the same six values
    internal fun zipDirs(
        sources: List<Pair<String, File>>, destZip: File, header: String? = null, mask: Boolean = true, maskNames: Collection<String> = emptySet(),
        secrets: Collection<String> = emptySet(),
    ): Int = MaskedZip.write(sources, destZip, header, mask, maskNames, secrets)

    /** What [export] adds to the zip besides the files: the [header] (its first entry) and the [maskNames] to hide wherever they stand in the logs. */
    internal class ExportExtras(val header: String? = null, val maskNames: Collection<String> = emptySet(), val secrets: Collection<String> = emptySet()) {
        /** The same, with [secrets] to hide wherever they stand (the pod's serial): their own path, whatever their length. */
        fun withSecrets(secrets: Collection<String>) = ExportExtras(header, maskNames, secrets)

        fun alsoHiding(names: Collection<String>, more: Collection<String>) = ExportExtras(header, maskNames + names, secrets + more)
    }

    /** There is not the room the zip may take (the recordings alone can be hundreds of MB): nothing was written. */
    class NotEnoughSpace(val needed: Long, val free: Long) : IOException("not enough free space to export the logs ($free of $needed bytes)")

    /** Room to keep free besides the files' own size, for the zip's headers and for whatever else the phone is doing. */
    private const val SPACE_MARGIN = 16L * 1024 * 1024
    internal const val ZIP_PREFIX = "diagnostics-logs"

    // The space that is free now, not what Android could clear for us: the cache of other apps is not ours to evict for a zip.
    @SuppressLint("UsableSpace")
    private fun freeOn(dir: File): Long = dir.usableSpace

    private fun filesOf(sources: List<Pair<String, File>>): List<File> =
        sources.flatMap { (_, dir) -> dir.listFiles()?.filter { it.isFile }.orEmpty() }

    /**
     * The zip of [sources] in [dir], under a name of its own (`diagnostics-logs-<date>-<time>.zip`): written to a
     * `.part` file of its own name first and renamed when whole, and the earlier zips that [forgetZips] no longer keeps
     * are deleted only then, so a crash halfway leaves the last good one as it was. Checks [freeBytes] of [dir] against
     * the files' size (plus a margin) before writing a byte, after deleting the `.part` that nobody has written to for [PART_GRACE_MS]
     * (an orphan of hundreds of MB must not be what makes the room short). When short, and only if every kept zip together would make
     * the room, the kept zips are let go, the invalid ones and then the oldest first, reading the free space after each, until it fits;
     * if not even all of them would do, none is touched. Throws [NotEnoughSpace] when still short. Null when there is nothing to export.
     *
     * [clock] is the time, read when it is needed: a share of the recordings takes minutes, and another may start and end meanwhile, so the
     * zip is named, dated and the old ones forgotten by the time of its publication, not of its start.
     */
    internal fun export(
        sources: List<Pair<String, File>>,
        dir: File,
        freeBytes: (File) -> Long = ::freeOn,
        clock: () -> Long = System::currentTimeMillis,
        extras: ExportExtras = ExportExtras(),
    ): File? {
        val header = extras.header
        com.reau.app.data.RideDiagnostics.flush() // the lines still in the writer's queue go into the files before they are read
        val files = filesOf(sources)
        if (files.isEmpty()) return null
        val needed = files.sumOf { it.length() } + (header?.length ?: 0) + SPACE_MARGIN
        val startedMs = clock()
        forgetParts(dir, startedMs)
        var free = freeBytes(dir)
        if (free < needed) free = letGoForRoom(dir, free, needed, startedMs, freeBytes)
        if (free < needed) throw NotEnoughSpace(needed, free)

        val part = File(dir, "$ZIP_PREFIX-${UUID.randomUUID()}.part") // its own name: two shares at once do not write over each other
        var count = 0
        try {
            count = zipDirs(sources, part, header, maskNames = extras.maskNames, secrets = extras.secrets)
        } finally {
            if (count == 0) part.delete()           // failed halfway, or nothing went in
        }
        return if (count == 0) null else publish(part, dir, clock)
    }

    /** [part] renamed to the next free name of [dir], and only then the earlier zips that [forgetZips] no longer keeps deleted. */
    private fun publish(part: File, dir: File, clock: () -> Long): File {
        val nowMs = clock()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(Date(nowMs))
        var zip = File(dir, "$ZIP_PREFIX-$stamp.zip")
        var n = 1
        while (zip.exists()) zip = File(dir, "$ZIP_PREFIX-$stamp-${++n}.zip")
        if (!part.renameTo(zip)) {
            part.delete()
            throw IOException("could not name the exported zip")
        }
        zip.setLastModified(nowMs) // the one clock of the name and of the keeping
        forgetZips(dir, nowMs, newest = zip)
        return zip
    }

    /** How long a shared zip is kept: the app that was handed its link (a messenger with a queue, a big upload, a conversation picked minutes later) reads the file when it gets to it. */
    internal const val KEEP_MS = 24L * 60 * 60 * 1000

    /** The most zips kept, newest first: the rider shares "without" and then "with" the recordings, and each is for a different message. */
    internal const val KEEP_COUNT = 3

    /** The most the kept zips may weigh together: the newest always stays, and an older one stays only while this holds (the recordings make a zip of hundreds of MB). */
    internal const val KEEP_BYTES = 512L * 1024 * 1024

    /** How long a `.part` that nobody writes to is left: a share still writing it (the recordings take a while) is not stopped by a projection starting. */
    internal const val PART_GRACE_MS = 10L * 60 * 1000

    /** How far ahead of the clock a file's time may be (a clock set back) before it counts as old, not as new. */
    internal const val CLOCK_SKEW_MS = 60_000L

    /**
     * The zips of earlier shares that are no longer wanted in [dir], and the `.part` nobody has written to for [PART_GRACE_MS], deleted: they hold logs and would sit in the cache.
     * A zip is kept while it is younger than [KEEP_MS] (by [nowMs]; one dated more than [CLOCK_SKEW_MS] in the future is not young, it is from a clock that was wrong),
     * among the [KEEP_COUNT] newest, and, but for the newest, inside [KEEP_BYTES] together. A `.part` dated in the future is left alone: it may be a share writing now.
     * [newest] (the zip just written) is always kept. Returns how many files went.
     */
    internal fun forgetZips(dir: File, nowMs: Long = System.currentTimeMillis(), newest: File? = null): Int {
        val all = dir.listFiles { f -> f.name.startsWith(ZIP_PREFIX) && f.name.endsWith(".zip") } ?: return 0
        var gone = forgetParts(dir, nowMs)
        val zips = all.map { it to it.lastModified() }.sortedWith(
            compareByDescending<Pair<File, Long>> { it.first == newest }.thenByDescending { it.second }
                .thenByDescending { it.first.name.length }.thenByDescending { it.first.name },
        )
        var kept = 0
        var weight = 0L
        for ((zip, modified) in zips) {
            val first = kept == 0
            val fits = !isOlder(modified, nowMs, KEEP_MS) && kept < KEEP_COUNT && (first || weight + zip.length() <= KEEP_BYTES)
            val keep = zip == newest || fits
            if (keep) {
                kept++
                weight += zip.length()
            } else if (zip.delete()) {
                gone++
            }
        }
        return gone
    }

    /** The folder of the cache the zips are written to and shared from (`<cacheDir>/shared`); a new projection forgets what an earlier share left in it after [KEEP_MS]. */
    const val SHARED_DIR = "shared"

    /** Writes `<cacheDir>/shared/diagnostics-logs-<stamp>.zip` from the current diag log dir (and the recordings, with
     *  [withRecordings]) and returns it, or null when there's nothing to export yet. Throws [NotEnoughSpace] when short. */
    fun write(context: Context, withRecordings: Boolean = false): File? {
        val sourceDir = com.reau.app.data.RideDiagnostics.logDir() ?: return null
        val dir = File(context.cacheDir, SHARED_DIR).apply { mkdirs() }
        val external: File? = context.filesDir // privacy: internal storage (AppFolders)
        val sources = if (withRecordings && external != null) {
            listOf("" to sourceDir) + RECORDINGS.map { it to File(external, it) }
        } else {
            listOf("" to sourceDir)
        }
        val app = "app ${com.reau.app.BuildConfig.VERSION_NAME} (${com.reau.app.BuildConfig.VERSION_CODE}, ${com.reau.app.BuildConfig.GIT_COMMIT})"
        // The paired dash's own Wi-Fi name is hidden wherever it stands, even if it does not start the way a dash's does.
        val dashName = runCatching { com.reau.app.dash.DashPairing.open(context).ssid }.getOrNull().orEmpty()
        // The pod's serial, if the pod said it in this run, is hidden wherever it stands too: nothing writes it to a log, and this is the second lock on that door.
        val podSerial = com.reau.app.pod.PodReadings.shared.state.value.serial.orEmpty()
        // And those of every motorcycle in the book.
        val book = com.reau.app.bikes.BikeBook.open(context)
        val dashes = runCatching { book.names(PanelType.DASH) }.getOrDefault(emptyList())
        val pods = runCatching { book.names(PanelType.POD) }.getOrDefault(emptyList())
        val extras = ExportExtras(reportHeader(app), listOf(dashName)).withSecrets(listOf(podSerial)).alsoHiding(dashes, pods)
        return export(sources, dir, extras = extras)
    }

    /** Ajustes' button: the zip written off the main thread, then the share sheet (or a word that there is nothing yet). */
    fun shareFrom(activity: Activity, withRecordings: Boolean) {
        com.reau.app.data.RideDiagnostics.log("ui", "the rider shared the logs" + if (withRecordings) " with the recordings" else "")
        thread(name = "share-logs") {
            val result = runCatching { write(activity, withRecordings) }
            val zip = result.getOrNull()
            activity.runOnUiThread {
                if (result.exceptionOrNull() is NotEnoughSpace) {
                    Toast.makeText(activity, R.string.share_logs_no_space, Toast.LENGTH_LONG).show()
                } else if (zip == null) {
                    Toast.makeText(activity, R.string.share_logs_none, Toast.LENGTH_SHORT).show()
                } else {
                    activity.startActivity(Intent.createChooser(shareIntent(activity, zip), activity.getString(R.string.share_logs_title)))
                }
            }
        }
    }

    /** The Android share sheet's intent for [zip], readable by the app the rider picks (the link is also the intent's ClipData, which is what the grant of the read flag follows). */
    fun shareIntent(context: Context, zip: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", zip)
        return Intent(Intent.ACTION_SEND)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .apply { clipData = ClipData.newRawUri(zip.name, uri) }
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** The `.part` of [dir] that nobody has written to for [DiagnosticsExport.PART_GRACE_MS] (by [nowMs]) deleted; one dated in the future may be a share writing now, and stays. */
private fun forgetParts(dir: File, nowMs: Long): Int =
    dir.listFiles { f -> f.name.startsWith(DiagnosticsExport.ZIP_PREFIX) && f.name.endsWith(".part") }.orEmpty()
        .count { nowMs - it.lastModified() >= DiagnosticsExport.PART_GRACE_MS && it.delete() }

/**
 * The zips kept in [dir] let go, the ones that are not valid any more ([isOlder]: too old, or dated in the future by a wrong clock) first and then the oldest,
 * reading the free space ([freeBytes]) after each, until [needed] fits; returns the free space then.
 * The zips kept for the app that is still reading them are what takes the room: this share is the one that counts now, but only as many go as it takes,
 * and none at all when even all of them would not make room (a failed share leaves the last good one as it was): it stops as soon as what is left of the
 * kept zips could no longer make the room. The same stop covers the room getting worse while it goes (something else on the phone writes): the last ones are
 * not deleted for nothing; the ones already gone stay gone and the share fails, an edge that is accepted.
 */
private fun letGoForRoom(dir: File, free: Long, needed: Long, nowMs: Long, freeBytes: (File) -> Long): Long {
    val held = dir.listFiles { f -> f.name.startsWith(DiagnosticsExport.ZIP_PREFIX) && f.name.endsWith(".zip") }.orEmpty().map { it to it.lastModified() }
        .sortedWith(
            compareByDescending<Pair<File, Long>> { isOlder(it.second, nowMs, DiagnosticsExport.KEEP_MS) }
                .thenBy { it.second }.thenBy { it.first.name.length }.thenBy { it.first.name },
        )
    var remaining = held.sumOf { it.first.length() }
    var room = free
    for ((zip, _) in held) {
        if (room >= needed || room + remaining < needed) break
        val size = zip.length()
        zip.delete()
        remaining -= size
        room = freeBytes(dir)
    }
    return room
}

/** [modifiedMs] is [windowMs] or more behind [nowMs], or ahead of it by more than the clock's skew (a clock that was set back and is right now). */
private fun isOlder(modifiedMs: Long, nowMs: Long, windowMs: Long): Boolean =
    nowMs - modifiedMs >= windowMs || modifiedMs - nowMs > DiagnosticsExport.CLOCK_SKEW_MS

/**
 * The text of [DiagnosticsExport.HEADER_ENTRY]: the app. Written at the top so that whoever opens the zip reads it before any log; each ride's own
 * settings are the `settings` lines inside the logs.
 */
internal fun reportHeader(appLine: String): String = "REau diagnostics report\n$appLine\n"
