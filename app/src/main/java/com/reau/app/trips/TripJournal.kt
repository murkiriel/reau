package com.reau.app.trips

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Changes several files of the trips at once, in [dir]: what each one is to have, or that it goes, is first written down whole, and only then done. REau ended in the middle finishes it the next time it looks at the
 * trips ([finish]), so that no way is lost or left twice; a change that cannot be done is undone. [changed] is told when the files may be others;
 * [wipe] and [put], which writes a file whole, are others in the tests. Whoever uses it holds the store.
 */
internal class TripJournal(
    private val dir: File, private val wipe: (File) -> Boolean = File::vanish, private val put: (File, ByteArray) -> Boolean = ::putWhole,
    private val changed: () -> Unit,
) {
    private val log get() = File(dir, NAME)

    /**
     * Makes the files be as [change] has them, by their names, null for one that goes. False when it could not be done, and then they are as they were, or, with no room even for that, what is left to be done, one way
     * or the other, waits in the journal ([finish]).
     */
    fun apply(change: Map<String, ByteArray?>): Boolean {
        val was = change.keys.associateWith { name -> File(dir, name).takeIf { it.isFile }?.readBytes() }
        if (!write(change)) return false
        val done = run(change)
        if (!done) {
            // The way back is written down too. With no room for that, the way there stays; only all the files back, or all of the change done, takes the journal away.
            write(was)
            run(was)
        }
        return done
    }

    /**
     * Does what was left to be done; true when nothing is left. Until then nothing else is to be written of the trips: it would be undone. What was hidden since it was written down stays hidden.
     */
    fun finish(): Boolean {
        // Half written, it was never begun; and it has ways.
        File(dir, "$NAME$NEW").vanish()
        if (!log.isFile) return true
        val change = runCatching { read(log.readBytes()) }.getOrNull()
        return if (change == null) log.vanish() else run(hiding(change))
    }

    /**
     * True when something left to be done is of the trip [id] and cannot be done yet: erased now, the trip would take with it what only it has (what a separation did not write of the others yet), or would come back.
     */
    fun holdsBack(id: Long): Boolean = !finish() && runCatching { read(log.readBytes()) }.getOrNull()?.keys?.any { it.startsWith("$id.") } == true

    /** Forgets what was to be done, since all of it goes. */
    fun erase(): Boolean = listOf(log, File(dir, "$NAME$NEW")).map { it.vanish() }.all { it }

    /** [change], with all that is hidden now of the trips that it names, or was to be, in each of them that stays: in between, any of them may have been given more. */
    private fun hiding(change: Map<String, ByteArray?>): Map<String, ByteArray?> {
        val names = change.keys.filter { it.endsWith(TripCuts.EXTENSION) }
        val hidden = names.flatMap { name ->
            val now = File(dir, name).takeIf { it.isFile }?.readText().orEmpty()
            TripCut.read(now) + TripCut.read(change[name]?.decodeToString().orEmpty())
        }.distinct()
        if (hidden.isEmpty()) return change
        val all = hidden.joinToString("\n") { it.line() }.toByteArray()
        return change.mapValues { (name, had) -> if (name in names && change[name.removeSuffix(TripCuts.EXTENSION) + TRIP] != null) all else had }
    }

    /** True when all of it is done: what has to be there is, and no trip that was to go stays. What else is to go may stay behind, and goes another time. */
    private fun run(change: Map<String, ByteArray?>): Boolean {
        val written = change.entries.all { (name, bytes) ->
            val file = File(dir, name)
            bytes == null || file.isFile && file.readBytes().contentEquals(bytes) || put(file, bytes)
        }
        val gone = written && change.filterValues { it == null }.keys.map { wipe(File(dir, it)) || !it.endsWith(TRIP) }.all { it }
        changed()
        if (gone) log.vanish()
        return gone
    }

    private fun write(change: Map<String, ByteArray?>): Boolean = log.writeWhole { out ->
        DataOutputStream(out).run {
            writeInt(change.size)
            for ((name, bytes) in change) {
                writeUTF(name)
                writeInt(bytes?.size ?: GOES)
                bytes?.let(::write)
            }
            flush()
        }
    }

    private fun read(bytes: ByteArray): Map<String, ByteArray?> {
        val from = DataInputStream(bytes.inputStream())
        return List(from.readInt()) {
            val name = from.readUTF().also { check(FILE.matches(it)) }
            val size = from.readInt()
            check(size == GOES || size in 0..from.available())
            name to if (size == GOES) null else ByteArray(size).also(from::readFully)
        }.toMap(LinkedHashMap())
    }

    companion object {
        const val NAME = "edit.journal"
        private const val TRIP = ".trip"
        private const val GOES = -1
        private const val NEW = ".new"
        private val FILE = Regex("""\d+\.(trip|note|cut|seam|from|received|untimed|bike)""")
    }
}

private fun putWhole(file: File, bytes: ByteArray): Boolean = file.writeWhole { it.write(bytes) }
