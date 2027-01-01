package com.reau.app.trips

import java.io.File

/**
 * Of which motorcycle a trip is ([bike], its number in the book, or null), and, of one made of others, of which each of those was, by its start ([pieces]), so that separated they are again as they were.
 */
internal data class TripLabel(val bike: Int?, val pieces: Map<Long, Int?> = emptyMap()) {
    /** Of which the piece [id] is: what was kept of it, or else what the whole is. */
    fun of(id: Long): Int? = if (id in pieces) pieces[id] else bike

    /** As its file has it: the trip's number, 0 for none, and a line for each piece. Null when there is nothing to keep. */
    fun bytes(): ByteArray? {
        if (bike == null && pieces.values.all { it == null }) return null
        return (listOf("${bike ?: 0}") + pieces.map { (id, its) -> "$id ${its ?: 0}" }).joinToString("\n").toByteArray()
    }

    /** With the numbers that [to] gives, which is how a copy's come to be this phone's. */
    fun mapped(to: (Int) -> Int?): TripLabel = TripLabel(bike?.let(to), pieces.mapValues { (_, its) -> its?.let(to) })

    override fun toString(): String = "TripLabel"

    companion object {
        private const val MOST_PIECES = 1_000

        fun read(text: String): TripLabel {
            val lines = text.lineSequence().filter { it.isNotBlank() }.take(MOST_PIECES + 1).toList()
            val pieces = lines.drop(1).mapNotNull { line ->
                val id = line.substringBefore(' ').toLongOrNull()
                id?.let { it to number(line.substringAfter(' ')) }
            }
            return TripLabel(lines.firstOrNull()?.let(::number), pieces.toMap())
        }

        private fun number(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it > 0 }
    }
}

/** The motorcycle of each trip, in [dir]: a small file beside that of the trip, whose format does not change. A trip with none has no file. */
internal class TripBikes(private val dir: File) {
    private var kept: HashMap<Long, TripLabel>? = null

    @Synchronized
    fun label(id: Long): TripLabel = read()[id] ?: TripLabel(null)

    @Synchronized
    fun write(id: Long, label: TripLabel): Boolean {
        val bytes = label.bytes() ?: return erase(id)
        dir.mkdirs()
        val all = read()
        return fileOf(id).writeWhole { it.write(bytes) }.also { if (it) all[id] = label }
    }

    /** What was of the motorcycle [from], whole trips and pieces, is of [into], or of none (null); false when some of it could not be written. */
    @Synchronized
    fun renumber(from: Int, into: Int?): Boolean = read().filterValues { it.bike == from || from in it.pieces.values }
        .map { (id, label) -> write(id, label.mapped { if (it == from) into else it }) }.all { it }

    /** One that cannot go stays said, as the file has it. */
    @Synchronized
    fun erase(id: Long): Boolean = fileOf(id).vanish().also { if (it) kept?.remove(id) }

    /** All of them; true when none is left. */
    @Synchronized
    fun eraseAll(): Boolean {
        kept = null
        return files().map { it.vanish() }.all { it }
    }

    /** The files may be others now ([TripJournal]). */
    @Synchronized
    fun forget() {
        kept = null
    }

    fun bytes(): Long = files().sumOf { it.length() }

    /** The highest number of a motorcycle that a trip, or a piece of one, has; 0 with none. */
    val highest: Int @Synchronized get() = read().values.flatMap { listOfNotNull(it.bike) + it.pieces.values.filterNotNull() }.maxOrNull() ?: 0

    private fun fileOf(id: Long) = File(dir, "$id$EXTENSION")

    private fun files(): List<File> = dir.listFiles { file -> EXTENSION in file.name }.orEmpty().toList()

    private fun read(): HashMap<Long, TripLabel> = kept ?: HashMap<Long, TripLabel>().also { all ->
        for (file in files()) {
            val id = file.name.takeIf { it.endsWith(EXTENSION) }?.removeSuffix(EXTENSION)?.toLongOrNull() ?: continue
            // An error is said nowhere: the file's name is when the trip began.
            runCatching { all[id] = TripLabel.read(file.readText()) }
        }
        kept = all
    }

    companion object {
        const val EXTENSION = ".bike"
    }
}

internal fun TripBikes.of(id: Long): Int? = label(id).bike

/** The trip [id] is of the motorcycle [bike], and so is all that it is made of. */
internal fun TripBikes.set(id: Long, bike: Int?): Boolean = write(id, TripLabel(bike))

/** What a change to several files ([TripJournal]) is to have of the trip [id]: [label], or nothing of it (null). */
internal fun bikeChange(id: Long, label: TripLabel?): Map<String, ByteArray?> = mapOf("$id${TripBikes.EXTENSION}" to label?.bytes())

/** Of which motorcycle each of the [pieces] of the trip [id] is. */
internal fun TripBikes.ofPieces(id: Long, pieces: List<TripPiece>): Map<Long, Int?> = label(id).let { label -> pieces.associate { it.id to label.of(it.id) } }
