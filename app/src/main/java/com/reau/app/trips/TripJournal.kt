package com.reau.app.trips

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Changes several files of the trips at once, in [dir]: what each one is to have, or that it goes, is first written down whole, and only then done. REau ended in the middle finishes it the next time it looks at the
 * trips ([finish]), so that no way is lost or left twice; a change that cannot be done is undone. [changed] is told when the files may be others; [wipe] is another in the tests. Whoever uses it holds the store.
 */
internal class TripJournal(private val dir: File, private val wipe: (File) -> Boolean = File::vanish, private val changed: () -> Unit) {
    private val log get() = File(dir, NAME)

    /** Makes the files be as [change] has them, by their names, null for one that goes. False when it could not be done, and then they are as they were. */
    fun apply(change: Map<String, ByteArray?>): Boolean {
        val was = change.keys.associateWith { name -> File(dir, name).takeIf { it.isFile }?.readBytes() }
        if (!write(change)) return false
        val done = run(change)
        if (!done) {
            // The way back is written down too; with no room for that, the way there goes first, or it would be done again.
            if (!write(was)) log.vanish()
            run(was)
        }
        return done
    }

    /** Does what was left to be done. */
    fun finish() {
        if (!log.isFile) return
        val change = runCatching { read(log.readBytes()) }.getOrNull()
        if (change == null) log.vanish() else run(change)
    }

    /** Forgets what was to be done, since all of it goes. */
    fun erase(): Boolean = listOf(log, File(dir, "$NAME.new")).map { it.vanish() }.all { it }

    /** True when all of it is done: what has to be there is, and no trip that was to go stays. What else is to go may stay behind, and goes another time. */
    private fun run(change: Map<String, ByteArray?>): Boolean {
        val written = change.entries.all { (name, bytes) ->
            val file = File(dir, name)
            bytes == null || file.isFile && file.readBytes().contentEquals(bytes) || file.writeWhole { it.write(bytes) }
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
        private val FILE = Regex("""\d+\.(trip|note|cut|seam)""")
    }
}
