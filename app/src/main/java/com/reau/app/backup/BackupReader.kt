package com.reau.app.backup

import com.reau.app.backup.BackupTrips.Companion.passUpTo
import com.reau.app.trips.TripCopy
import com.reau.app.trips.eachEntry
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.zip.ZipInputStream

/**
 * Takes a backup apart into [folder], a folder of REau's own. The file may be anybody's: only what [BackupNames] knows is taken, to a place made of its parts, each up to its size, all of them up to [MOST], and while there is
 * [room]. Nothing of this phone changes here. [goOn] throws when nobody waits for it.
 */
internal class BackupReader(private val folder: File, private val room: () -> Boolean, private val goOn: () -> Unit = {}) {
    private var manifest: BackupManifest? = null
    private val came = HashSet<String>()

    /** What the backup [from] says of itself, once all of it is in the folder; a [BackupFailure] when it is not one, or not whole. */
    fun unpack(from: InputStream): BackupManifest {
        val whole = runCatching { takeAll(BufferedInputStream(from)) }.getOrElse { failure ->
            if (failure is CancellationException || failure is BackupFailure) throw failure
            fail(if (manifest == null) BackupProblem.NOT_A_BACKUP else BackupTrips.problemOf(failure))
        }
        val said = manifest ?: fail(BackupProblem.NOT_A_BACKUP)
        if (!whole || !came.containsAll(said.entries)) fail(BackupProblem.BROKEN)
        return said
    }

    private fun takeAll(from: BufferedInputStream): Boolean {
        // Said before anything else is read: a film picked by mistake is not read to its end.
        from.mark(2)
        val zip = from.read() == 'P'.code && from.read() == 'K'.code
        if (!zip) return false
        from.reset()
        return eachEntry(from, MOST) { entries, entry ->
            goOn()
            if (manifest == null) {
                manifest = first(entry.name, entries)
            } else {
                take(entry.name, entries)
            }
        }
    }

    private fun first(name: String, zip: ZipInputStream): BackupManifest {
        if (name != BackupNames.MANIFEST) fail(BackupProblem.NOT_A_BACKUP)
        val text = ByteArrayOutputStream()
        zip.passUpTo(BackupNames.mostOf(name), text::write)
        return BackupManifest.read(text.toByteArray().decodeToString())
    }

    private fun take(name: String, zip: ZipInputStream) {
        // No two files of a zip of REau's have one name.
        if (name == BackupNames.MANIFEST || !came.add(name)) fail(BackupProblem.BROKEN)
        val place = BackupNames.placeOf(name, folder) ?: return
        var until = 0L
        var had = 0L
        kept {
            place.parentFile?.mkdirs()
            place.outputStream()
        }.use { out ->
            zip.passUpTo(BackupNames.mostOf(name)) { some, at, size ->
                if (had >= until) {
                    goOn()
                    if (!room()) fail(BackupProblem.NO_ROOM)
                    until = had + LOOK_EVERY
                }
                kept { out.write(some, at, size) }
                had += size
            }
        }
    }

    /** What fails in writing is this phone's, and not the file's. */
    private fun <T> kept(write: () -> T): T = runCatching(write).getOrElse { fail(BackupProblem.NO_ROOM) }

    companion object {
        private const val LOOK_EVERY = 1024L * 1024

        /** More than any REau has: some hundreds of pictures, and ten years of trips. */
        val MOST = TripCopy.Most(files = 4_000, bytes = 12L shl 30)
    }
}
