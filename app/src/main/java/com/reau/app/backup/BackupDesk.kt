package com.reau.app.backup

import com.reau.app.trips.vanish
import com.reau.app.trips.writeWhole
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * What a backup has, for the rider to see before anything is changed. [picturesLeft] of its pictures do not read, and stay out. [app] is the version that made it, and [dev] whether that was the Dev build. [turnsTripsOn]:
 * the trips are not recorded on this phone, and would be with it, which he is to be told of before he says yes.
 */
internal data class BackupSummary(
    val madeAtMs: Long, val app: String, val dev: Boolean, val trips: Int, val bikes: Int, val pictures: Pictures, val turnsTripsOn: Boolean,
) {
    data class Pictures(val good: Int, val left: Int)
}

/**
 * What came of a backup: how many trips were added, and how many were here already ([had]). [tripsLeft]: the settings are in place, and some of the trips did not come, for this reason; the same file brings them later.
 * [remake]: the language changed, and the screens that are open are to be made again for it (before Android 13).
 */
internal data class BackupResult(val added: Int, val had: Int, val tripsLeft: BackupProblem?, val remake: Boolean)

/** How [BackupDesk.finish] ended. [waits]: the projection came on, and it is to be done again once that is off, to go on from there. */
internal class BackupEnd(val result: BackupResult, val waits: Boolean = false)

/** What [BackupDesk.resume] found at REau's start. */
internal enum class BackupStart {
    /** No backup was being put in place. */
    NOTHING,

    /** One was: its settings are in place, and [BackupDesk.finish] is to be done. */
    GOES_ON,

    /** One was, and did not go: all is as it was before it. */
    UNDONE,

    /** One was given up with its settings in place, and some of its trips not here. */
    PARTLY,
}

/** Each kind of thing that goes in a backup. */
internal class BackupParts(val settings: BackupSettings, val choices: BackupChoices, val pictures: BackupPictures, val trips: BackupTrips)

/** This phone for a backup: the [app]'s version, whether it is the [dev] build, whether nothing is being projected ([idle]), and the bytes that are [free]. */
internal class BackupPhone(val app: String, val dev: Boolean, val idle: () -> Boolean, val free: () -> Long, val now: () -> Long = System::currentTimeMillis)

/**
 * The whole of a backup, with no screen and no Android in it. One is made by [write]. One is taken in by steps: [take] unpacks the file in [folder], looks at all of it and says what it has, with nothing of the phone changed;
 * [choose] puts the pictures, the choices and the settings in place, all or none ([BackupChange]); [finish] adds the trips and the motorcycles, which may take minutes and can always be done again. Between [choose] and the
 * end of [finish] a mark in the folder says how far it is, and [resume], at REau's next start, goes on from there. One step at a time: whoever calls sees to that.
 */
internal class BackupDesk(private val folder: File, private val parts: BackupParts, private val phone: BackupPhone) {
    private val inside = File(folder, INSIDE)
    private val change = BackupChange(folder, parts)

    /** Writes the backup to [out], which it closes, for as long as there is room. [done] is told how many trips have gone, and [goOn] throws when nobody waits for it. */
    fun write(out: OutputStream, goOn: () -> Unit = {}, done: (Int) -> Unit = {}) {
        needIdle()
        val entries = listOf(
            BackupEntry(BackupNames.SETTINGS, BackupText.write(parts.settings.read())),
            BackupEntry(BackupNames.CHOICES, BackupText.write(parts.choices.read())),
        ) + parts.pictures.entries() + listOfNotNull(BackupSecrets.entry) + parts.trips.entries(goOn, done)
        val manifest = BackupManifest(phone.app, phone.dev, phone.now(), entries.map { it.name })
        ZipOutputStream(roomy(out, goOn)).use { zip ->
            for (entry in listOf(BackupEntry(BackupNames.MANIFEST, manifest.text())) + entries) {
                goOn()
                zip.setLevel(if (entry.packed) Deflater.NO_COMPRESSION else Deflater.DEFAULT_COMPRESSION)
                zip.putNextEntry(ZipEntry(entry.name))
                entry.write(zip)
                zip.closeEntry()
            }
        }
    }

    val hasRoom: Boolean get() = phone.free() > ROOM

    /** [out], for as long as this phone keeps its [ROOM]. */
    fun roomy(out: OutputStream, goOn: () -> Unit): RoomyStream = RoomyStream(out, { hasRoom }, goOn)

    /** Reads the file that [open] opens, and says what it has. Whatever was being looked at before goes. */
    fun take(open: () -> InputStream?, goOn: () -> Unit = {}): BackupSummary {
        needIdle()
        // One that was said yes to is not thrown away for another; one that did not go back whole has another chance now.
        if (change.isGoing && !(change.isUndoing && change.undo())) fail(BackupProblem.NOT_APPLIED)
        clear()
        val from = runCatching(open).getOrNull() ?: fail(BackupProblem.NOT_OPENED)
        return runCatching { from.use { look(it, goOn) } }.getOrElse {
            clear()
            throw it
        }
    }

    private fun look(from: InputStream, goOn: () -> Unit): BackupSummary {
        inside.mkdirs()
        val manifest = BackupReader(inside, { hasRoom }, goOn).unpack(from)
        val trips = runCatching { parts.trips.look(inside, goOn) }.getOrElse {
            if (it is java.util.concurrent.CancellationException) throw it
            fail(BackupTrips.problemOf(it))
        }
        if (phone.free() - trips.bytes < ROOM) fail(BackupProblem.NO_ROOM)
        goOn()
        val pictures = parts.pictures.prepare(inside)
        // A picture that could not be drawn for that reason would be taken for a bad one.
        if (!hasRoom) fail(BackupProblem.NO_ROOM)
        // With it there, and only then, what is in the folder may be put in place.
        if (!File(inside, BackupNames.MANIFEST).writeWhole { it.write(manifest.text().toByteArray()) }) fail(BackupProblem.NO_ROOM)
        val turnsOn = parts.settings.turnsTripsOn(BackupText.of(inside, BackupNames.SETTINGS).orEmpty(), manifest.dev)
        return BackupSummary(manifest.madeAtMs, manifest.app, manifest.dev, trips.trips, trips.bikes, pictures, turnsOn)
    }

    /** Puts in place all but the trips, of what [take] looked at. When some of it does not go, all is as it was, and it throws [BackupProblem.NOT_APPLIED]; with the projection on, nothing is done, and it can be asked again. What is no longer there ([dropTaken]) is [BackupProblem.NOT_OPENED]. */
    fun choose() {
        needIdle()
        if (!File(inside, BackupNames.MANIFEST).isFile) fail(BackupProblem.NOT_OPENED)
        val begun = change.begin()
        if (begun && change.putAll()) return
        if (!begun || change.undo()) clear()
        fail(BackupProblem.NOT_APPLIED)
    }

    /** Adds the trips and the motorcycles, puts the language, and is done with the file; with the projection coming on meanwhile it stops, and leaves the rest for another time. [places] as in [BackupTrips.bringBikes]. */
    fun finish(places: Boolean, done: (Int) -> Unit = {}): BackupEnd {
        var waits = false
        fun allow() {
            waits = waits || !phone.idle()
            check(!waits && hasRoom)
        }
        val back = parts.trips.bring(inside, ::allow, done)
        if (waits || !phone.idle()) return BackupEnd(BackupResult(back.added, back.had, tripsLeft = null, remake = false), waits = true)
        val bikes = runCatching { parts.trips.bringBikes(inside, places) }.isSuccess
        val remake = parts.choices.write(BackupText.of(inside, BackupNames.CHOICES).orEmpty(), last = true)
        clear()
        return BackupEnd(BackupResult(back.added, back.had, BackupTrips.problemOf(back) ?: BackupProblem.BROKEN.takeIf { !bikes }, remake))
    }

    /** At REau's start, before the settings are read: what was said yes to and not finished goes on, or is undone. What is left of it in the folder is for [drop], away from the main thread. */
    fun resume(): BackupStart {
        if (!change.isGoing) return BackupStart.NOTHING
        if (change.isUndoing) return BackupStart.UNDONE.also { change.undo() }
        val goesOn = change.goesOn()
        return when {
            change.isChosen && !goesOn -> BackupStart.PARTLY.also { change.end() }
            change.isChosen || goesOn && change.putAll() -> BackupStart.GOES_ON
            else -> BackupStart.UNDONE.also { change.undo() }
        }
    }

    /** Throws away what was taken from a file, unless it is being put in place. */
    fun drop() {
        if (!change.isGoing) clear()
    }

    /** The mark goes first: without it nothing of the rest is gone on with. */
    fun clear() {
        change.end()
        folder.deleteRecursively()
    }

    private fun needIdle() {
        if (!phone.idle()) fail(BackupProblem.PROJECTING)
    }

    companion object {
        /** What is left free on the phone, as the trips leave it. */
        const val ROOM = 50L * 1024 * 1024
        const val MOST_STARTS = 3
        const val INSIDE = "in"

        /**
         * The rider erases trips while what was taken from a file waits in [folder] for his yes: it has trips too, and goes. What is still being read, or is being put in place, stays. True when nothing that was to go is left.
         */
        fun dropTaken(folder: File): Boolean {
            val ready = File(folder, "$INSIDE/${BackupNames.MANIFEST}")
            return !ready.exists() || BackupChange.isGoingIn(folder) || ready.vanish() && folder.deleteRecursively()
        }
    }
}
