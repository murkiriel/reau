package com.reau.app.backup

import com.reau.app.trips.vanish
import com.reau.app.trips.writeWhole
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** What a backup has, for the rider to see before anything is changed. [picturesLeft] of its pictures do not read, and stay out. [app] is the version that made it, and [dev] whether that was the Dev build. */
internal data class BackupSummary(
    val madeAtMs: Long, val app: String, val dev: Boolean, val trips: Int, val bikes: Int, val pictures: Int, val picturesLeft: Int,
)

/**
 * What came of a backup: how many trips were added, and how many were here already ([had]). [tripsLeft]: the settings are in place, and some of the trips did not come, for this reason; the same file brings them later.
 * [remake]: the language changed, and the screens that are open are to be made again for it (before Android 13).
 */
internal data class BackupResult(val added: Int, val had: Int, val tripsLeft: BackupProblem?, val remake: Boolean)

/** Each kind of thing that goes in a backup. */
internal class BackupParts(val settings: BackupSettings, val choices: BackupChoices, val pictures: BackupPictures, val trips: BackupTrips)

/** This phone for a backup: the [app]'s version, whether it is the [dev] build, whether nothing is being projected ([idle]), and the bytes that are [free]. */
internal class BackupPhone(val app: String, val dev: Boolean, val idle: () -> Boolean, val free: () -> Long, val now: () -> Long = System::currentTimeMillis)

/**
 * The whole of a backup, with no screen and no Android in it. One is made by [write]. One is taken in by steps: [take] unpacks the file in [folder], looks at all of it and says what it has, with nothing of the phone changed;
 * [choose] puts the pictures, the choices and the settings in place, all or none; [finish] adds the trips and the motorcycles, which may take minutes and can always be done again. Between [choose] and the end of
 * [finish] a mark in the folder says how far it is, and [resume], at REau's next start, goes on from there. One step at a time: whoever calls sees to that.
 */
internal class BackupDesk(private val folder: File, private val parts: BackupParts, private val phone: BackupPhone) {
    private val inside = File(folder, "in")

    /** Is there from the moment the rider said yes until all is done, with how many starts of REau have gone on with it. */
    private val going = File(folder, "going")

    /** Is there once the settings are in place. */
    private val chosen = File(folder, "chosen")

    /** Writes the backup to [out], which it closes. [done] is told how many trips have gone, and [goOn] throws when nobody waits for it. */
    fun write(out: OutputStream, goOn: () -> Unit = {}, done: (Int) -> Unit = {}) {
        needIdle()
        val entries = listOf(
            BackupEntry(BackupNames.SETTINGS, BackupText.write(parts.settings.read())),
            BackupEntry(BackupNames.CHOICES, BackupText.write(parts.choices.read())),
        ) + parts.pictures.entries() + listOfNotNull(BackupSecrets.entry()) + parts.trips.entries(goOn, done)
        val manifest = BackupManifest(phone.app, phone.dev, phone.now(), entries.map { it.name })
        ZipOutputStream(out).use { zip ->
            for (entry in listOf(BackupEntry(BackupNames.MANIFEST, manifest.text())) + entries) {
                goOn()
                zip.setLevel(if (entry.packed) Deflater.NO_COMPRESSION else Deflater.DEFAULT_COMPRESSION)
                zip.putNextEntry(ZipEntry(entry.name))
                entry.write(zip)
                zip.closeEntry()
            }
        }
    }

    /** Reads the file that [open] opens, and says what it has. Whatever was being looked at before goes. */
    fun take(open: () -> InputStream?, goOn: () -> Unit = {}): BackupSummary {
        needIdle()
        // One that was said yes to is not thrown away for another.
        if (going.exists()) fail(BackupProblem.NOT_APPLIED)
        clear()
        val from = runCatching(open).getOrNull() ?: fail(BackupProblem.NOT_OPENED)
        return runCatching { from.use { look(it, goOn) } }.getOrElse {
            clear()
            throw it
        }
    }

    private fun look(from: InputStream, goOn: () -> Unit): BackupSummary {
        inside.mkdirs()
        val manifest = BackupReader(inside, { phone.free() > ROOM }, goOn).unpack(from)
        val trips = runCatching { parts.trips.look(inside, goOn) }.getOrElse {
            if (it is java.util.concurrent.CancellationException) throw it
            fail(BackupTrips.problemOf(it))
        }
        if (phone.free() - trips.bytes < ROOM) fail(BackupProblem.NO_ROOM)
        goOn()
        val pictures = parts.pictures.prepare(inside)
        // With it there, and only then, what is in the folder may be put in place.
        if (!File(inside, BackupNames.MANIFEST).writeWhole { it.write(manifest.text().toByteArray()) }) fail(BackupProblem.NO_ROOM)
        return BackupSummary(manifest.madeAtMs, manifest.app, manifest.dev, trips.trips, trips.bikes, pictures.good, pictures.left)
    }

    /** Puts in place all but the trips, of what [take] looked at. When some of it does not go, all is as it was, and it throws [BackupProblem.NOT_APPLIED]. */
    fun choose() {
        needIdle()
        val before = Triple(parts.pictures.before(), parts.choices.read(), parts.settings.kept())
        val done = chosen.vanish() && going.writeWhole { it.write(FIRST.toByteArray()) } && runCatching { check(putAll()) }.isSuccess
        if (done) return
        // Each is done, whatever the others said.
        runCatching { parts.settings.putBack(before.third) }
        runCatching { parts.choices.write(before.second) }
        runCatching { parts.pictures.undo(inside, before.first) }
        clear()
        fail(BackupProblem.NOT_APPLIED)
    }

    /** The settings are last: written at once, they are what says that the rest is in place. */
    private fun putAll(): Boolean {
        val manifest = BackupManifest.read(File(inside, BackupNames.MANIFEST).readText())
        val shown = parts.pictures.place(inside)
        parts.choices.write(text(BackupNames.CHOICES))
        return parts.settings.write(text(BackupNames.SETTINGS), manifest.dev, shown) && chosen.writeWhole { }
    }

    private fun text(name: String): Map<String, Any> = BackupText.read(File(inside, name).takeIf { it.isFile }?.readText().orEmpty())

    /** Adds the trips and the motorcycles, puts the language, and is done with the file. [places] as in [BackupTrips.bring]. */
    fun finish(places: Boolean, done: (Int) -> Unit = {}): BackupResult {
        val back = parts.trips.bring(inside, places, { check(phone.free() > ROOM) }, done)
        val remake = parts.choices.write(text(BackupNames.CHOICES), last = true)
        clear()
        return BackupResult(back.added, back.had, BackupTrips.problemOf(back), remake)
    }

    /**
     * At REau's start, before the settings are read: what was said yes to and not finished goes on. True when [finish] is to be done. After [MOST_STARTS] starts it is given up, or a file that ends REau each time would never
     * let it open.
     */
    fun resume(): Boolean {
        val starts = runCatching { going.readText().toInt() }.getOrDefault(MOST_STARTS)
        if (starts < MOST_STARTS && going.writeWhole { it.write("${starts + 1}".toByteArray()) }) {
            return chosen.exists() || runCatching { putAll() }.getOrDefault(false)
        }
        clear()
        return false
    }

    /** Throws away what was taken from a file. The mark goes first: without it nothing of the rest is gone on with. */
    fun clear() {
        going.vanish()
        folder.deleteRecursively()
    }

    private fun needIdle() {
        if (!phone.idle()) fail(BackupProblem.PROJECTING)
    }

    companion object {
        /** What is left free on the phone, as the trips leave it. */
        const val ROOM = 50L * 1024 * 1024
        const val MOST_STARTS = 3
        private const val FIRST = "0"
    }
}
