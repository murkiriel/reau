package com.reau.app.trips

import com.reau.app.bikes.settle
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicInteger

/** One trip of the list. [id] is when it started, by the phone's clock, and its file's name; the offsets from UTC are those of the way, so that a trip keeps its hours wherever it is looked at. */
internal data class TripEntry(
    val id: Long,
    val startOffsetMin: Int,
    val endOffsetMin: Int,
    val totals: TripTotals,
    /** False for a file that this version of REau cannot read: a later one wrote it. */
    val readable: Boolean = true,
    /** What the rider calls it and wrote of it; empty when nothing was. */
    val note: TripNote = TripNote(),
    /** It came from a GPX file of someone else ([TripOrigins]). */
    val received: Boolean = false,
    /** And that file had no times: [id] is when it was imported, and nothing of hours, how long or how fast may be said of it. */
    val untimed: Boolean = false,
    /** The number of its motorcycle in the book ([TripBikes]); null when none is known. */
    val bike: Int? = null,
) {
    val endMs: Long get() = id + totals.totalMs

    override fun toString(): String = "TripEntry"
}

/** The records of the trip [id] taken in as they come: its totals, its points if they are wanted, and whether some of its file could not be read. */
internal class TripReading(private val id: Long, private var startOffsetMin: Int?, private val keepPoints: Boolean) {
    val sum = TripSum()
    val points = ArrayList<TripPoint>()
    var damaged = false
    private var endOffsetMin: Int? = startOffsetMin
    private val offsets = ArrayList<TripOffset>()

    fun add(record: TripRecord) {
        when (record) {
            is TripPoint -> {
                sum.add(record)
                if (keepPoints) points += record
            }
            is TripOffset -> {
                if (startOffsetMin == null) startOffsetMin = record.minutes
                endOffsetMin = record.minutes
                offsets += record
            }
        }
    }

    /** How far ahead of UTC the phone's clock was [tMs] after the start, or null when the file does not say. */
    fun offsetAt(tMs: Long): Int? = offsets.lastOrNull { it.tMs <= tMs }?.minutes ?: startOffsetMin

    /** Which of the [points] is the last one of the first [tMs]; -1 when the first came later. */
    fun indexAt(tMs: Long): Int = points.binarySearchBy(tMs) { it.tMs.toLong() }.let { if (it < 0) -it - 2 else it }

    /** Its line in the list; [offsetMin] is for a file so damaged that it does not say. */
    fun entry(offsetMin: (Long) -> Int): TripEntry {
        val start = startOffsetMin ?: offsetMin(id)
        return TripEntry(id, start, endOffsetMin ?: start, sum.totals)
    }
}

/**
 * The trips' files, in [dir]: one for each trip, named by its start, and beside it another when the rider gave it a name or a note ([TripNotes]), one for what was hidden of it ([TripCuts]) and, of one made of others, what they were ([TripSeams]). A folder of the app's own that nothing else reads (the log, the zip
 * the rider shares, the web server, the backup), and nothing here goes to the log. Of the trips it only reads and erases; [TripWriter] writes, on the recorder's thread, and [TripEditor] joins and separates the ones that are over. Nothing is erased but at the rider's word, save
 * what never was a trip ([TripRules.LEAST_TRIP_M]). [wipe] is how the journal deletes and [put] how it writes, others in the tests. A file that cannot be read stops nothing: what is whole in it counts. [offsetMin] is the phone's offset from UTC at a time.
 */
internal class TripStore(
    private val dir: File, wipe: (File) -> Boolean = File::vanish, put: ((File, ByteArray) -> Boolean)? = null, val offsetMin: (Long) -> Int,
) {
    /** What each file said, by its length and the time it was written then: one with the same two says the same. */
    private var seen = emptyMap<Long, Pair<Pair<Long, Long>, TripEntry?>>()

    /** What the rider chose of the way the trips are shown. */
    val choices = TripChoices(dir)

    /** What the rider calls the trips and wrote of them. */
    val notes: TripNotes = TripNotes(dir, { write -> synchronized(this) { journal.finish() && write() } }) { fileOf(it).isFile }

    /** What was hidden of the trips in the files that left. */
    val cuts = TripCuts(dir) { fileOf(it).isFile }

    /** Which trips came from a GPX file. */
    val partials = TripPartials(dir)

    /** Which were opened from a file of someone else, and which of those had no times. */
    val origins = TripOrigins(dir)

    /** The waypoints that came with the trips of an opened file. */
    val pins = TripPins(dir) { fileOf(it).isFile }

    /** What the trips that were made of others are made of. */
    val seams = TripSeams(dir)

    /** Of which motorcycle each trip is. */
    val bikes = TripBikes(dir)

    /** The book of the motorcycles, when there is one: the app's store has it ([TripWatch.store]). */
    var book: com.reau.app.bikes.BikeBook? = null

    // The files may be others: what was read of them is read again.
    private val reread: () -> Unit = {
        notes.forget()
        bikes.forget()
    }

    /** Changes to several of the files at once, as the joining and separating of trips. */
    val journal: TripJournal = if (put == null) TripJournal(dir, wipe, changed = reread) else TripJournal(dir, wipe, put, reread)

    /** A change that the end of the app left half done is finished before anything is read. */
    @Volatile private var resumed = false

    /** Where each motorcycle was left ([parkedOf]): one file for each, and the two for one that is not known, with the Dash and with the Pod. */
    val bikeSpots = TripBikeSpots(dir)
    val parked = TripParkedFile(dir)
    val parkedPod = TripParkedFile(dir, TripParkedFile.POD)

    /** The places that the rider marked. */
    val marks = TripMarksFile(dir)

    /** How many copies are being brought back now ([TripCopy.read]): their marks come last, and until then nothing is taken for left behind ([eraseLeftover]). */
    val restoring = AtomicInteger()

    /** The trips, the newest first; the ones too short to be kept ([isKept]) are left out. With years of them only the new and the changed files are opened again. */
    @Synchronized
    fun entries(): List<TripEntry> {
        val before = seen
        seen = ids().associateWith { id ->
            val file = fileOf(id)
            val stamp = file.length() to file.lastModified()
            before[id]?.takeIf { it.first == stamp } ?: (stamp to entry(id))
        }
        // With the notes of trips that are gone, which the first reading of them takes away.
        pins.tidy()
        val marked by lazy { marks.all() }
        val kept = seen.values.mapNotNull { it.second }.filter { !it.readable || isKept(it.id, it.totals.meters) { marked } }
        return kept.map { it.copy(note = notes.of(it.id) ?: it.note, bike = bikes.of(it.id)) }
    }

    /** The starts of all the files there are, the newest first. */
    fun ids(): List<Long> {
        // Holding the store: a change that is being made is written down in the same place.
        if (!resumed) {
            synchronized(this) {
                if (!resumed) journal.finish()
                resumed = true
            }
        }
        return dir.list().orEmpty().mapNotNull(::idOf).sortedDescending()
    }

    fun entry(id: Long): TripEntry? {
        val head = headOf(fileOf(id)) ?: return null
        val header = settled(id, head)
        val entry = when {
            TripFormat.isNewer(head) -> TripEntry(id, offsetMin(id), offsetMin(id), TripTotals(), readable = false)
            header != null -> TripEntry(id, header.startOffsetMin, header.endOffsetMin, header.totals)
            else -> read(id, keepPoints = false)?.entry(offsetMin)
        }
        return entry?.copy(received = origins.isReceived(id), untimed = origins.isUntimed(id), bike = bikes.of(id))
    }

    /** Whether the top of the file has the totals of all that is in it, by the rules of now; a file not readable needs nothing. */
    fun isSettled(id: Long): Boolean = headOf(fileOf(id))?.let { TripFormat.isNewer(it) || settled(id, it) != null } ?: true

    private fun settled(id: Long, head: ByteArray): TripHeader? =
        TripFormat.header(head)?.takeIf { it.rules == TripRules.VERSION && it.covered == recordBytes(fileOf(id)) }

    /** The trip [id] from its first record to its last, or null when it is not there or not readable. */
    fun read(id: Long, keepPoints: Boolean = true): TripReading? {
        val file = fileOf(id)
        val head = headOf(file)?.takeIf { !TripFormat.isNewer(it) } ?: return null
        val reading = TripReading(id, TripFormat.header(head)?.startOffsetMin, keepPoints)
        // An error is said nowhere: the file's name, which is when the trip began, is in its message.
        runCatching { file.inputStream().buffered(BUFFER).use { reading.addAll(it) } }.onFailure { reading.damaged = true }
        return reading
    }

    /** How many times all of them were erased since REau opened. */
    @Volatile var emptied = 0
        private set

    /** How many times two were to be joined, or one separated, since REau opened. [TripEditor] counts it, holding this store and before anything is done to their files. */
    @Volatile var edits = 0

    /**
     * Erases the trip [id], with its name, its note and what was hidden of it, save what another trip needs ([TripCuts.letGo]); true when nothing of it is there any more, also when it was not before. Whoever puts whole trips here ([TripEditor], [TripCopy]) does it holding this store, and an
     * erasing waits for the one that is being put.
     */
    @Synchronized
    fun erase(id: Long): Boolean {
        // With a change to it left to be done that does not fit yet, it stays; another, which is of no such change, goes, and may make the room.
        if (journal.holdsBack(id)) return false
        // With one that was joined, nothing is waited for of its pieces either ([com.reau.app.bikes.BikeBook.owed]).
        val waited = if (book?.owed.isNullOrEmpty()) emptyList() else listOf(id) + seams.read(id)?.pieces.orEmpty().map { it.id }
        val hidden = cuts.of(id)
        val way = { left: Long -> read(left)?.takeIf { !it.damaged }?.points }
        // Where the trips of a joined one met is an end of each again once they are separated.
        fun handOn() = cuts.letGo(hidden, ids() - id, { endsIn(fileOf(it)) + seams.ends(it) }, way)
        // Before the file goes: REau ended in the middle leaves the trip whole, to be erased again, and not the others with what was its alone.
        val handed = handOn()
        // What it was made of goes first: it has its way.
        val apart = seams.erase(id)
        if (!fileOf(id).vanish()) return false
        book?.settle(waited)
        val gone = listOf(apart, notes.erase(id), cuts.erase(id), partials.erase(id), origins.erase(id), pins.erase(id), bikes.erase(id)).all { it }
        // What a full disk did not let be written may be, now that the trip has left its room.
        val whole = (handed || handOn()) && gone
        journal.finish()
        return whole
    }

    /** Erases every trip, the ones that cannot be read too, and every name and note; true when none is left. */
    @Synchronized
    fun eraseAll(): Boolean {
        emptied++
        book?.let { it.settle(it.owed) }
        // Each is done, whatever the other said.
        val forgotten = listOf(forgetParked(), marks.forget(), pins.eraseAll()).all { it }
        val apart = journal.erase() && seams.eraseAll()
        return apart &&
            (ids().map { fileOf(it).vanish() } + notes.eraseAll() + cuts.eraseAll() + partials.eraseAll() + origins.eraseAll() + bikes.eraseAll()).all { it } &&
            forgotten
    }

    /** What the trips take on the phone, with their notes and what they were made of. */
    fun bytes(): Long =
        ids().sumOf { fileOf(it).length() } + notes.bytes() + cuts.bytes() + partials.bytes() + origins.bytes() + seams.bytes() + marks.bytes() + pins.bytes() +
            bikes.bytes()

    fun fileOf(id: Long): File = File(dir, "$id$EXTENSION")

    companion object {
        /** What the name of the file of a trip ends with. */
        const val EXTENSION_OF_TRIP = ".trip"

        private const val BUFFER = 16 * 1024

        /** The bytes of the whole records in [file]. */
        fun recordBytes(file: File): Int {
            val bytes = (file.length() - TripFormat.HEADER_BYTES).coerceAtLeast(0).toInt()
            return bytes - bytes % TripFormat.RECORD_BYTES
        }

        /** The first bytes of [file], none when it has too few; null when there is no file. */
        private fun headOf(file: File): ByteArray? =
            if (!file.isFile) null else runCatching { file.inputStream().use { it.block(TripFormat.HEADER_BYTES) } }.getOrNull() ?: ByteArray(0)
    }
}

private const val EXTENSION = TripStore.EXTENSION_OF_TRIP

private fun idOf(name: String): Long? = name.takeIf { it.endsWith(EXTENSION) }?.removeSuffix(EXTENSION)?.toLongOrNull()?.takeIf { it > 0 }

/** The first and the last point that the trip in [file] has, read from its two ends alone, or an erasing would read years of rides. None when it cannot be read. */
private fun endsIn(file: File): List<TripPoint> = runCatching {
    RandomAccessFile(file, "r").use { from ->
        val head = ByteArray(TripFormat.HEADER_BYTES).also(from::readFully)
        val bytes = ByteArray(TripFormat.RECORD_BYTES)
        fun point(i: Int): TripPoint? {
            from.seek(TripFormat.HEADER_BYTES + i.toLong() * TripFormat.RECORD_BYTES)
            from.readFully(bytes)
            return TripFormat.record(bytes, 0) as? TripPoint
        }
        endsOf(if (TripFormat.isNewer(head)) 0 else TripStore.recordBytes(file) / TripFormat.RECORD_BYTES, ::point)
    }
}.getOrDefault(emptyList())

/** The first and the last point among [records] records, each as [point] reads it. */
internal fun endsOf(records: Int, point: (Int) -> TripPoint?): List<TripPoint> =
    listOfNotNull((0 until records).asSequence().mapNotNull(point).firstOrNull(), (records - 1 downTo 0).asSequence().mapNotNull(point).firstOrNull())

/** Takes in the records of a whole file. A last one cut short was being written when the app ended: it is not damage. */
private fun TripReading.addAll(file: InputStream) {
    file.block(TripFormat.HEADER_BYTES)
    while (true) {
        val bytes = file.block(TripFormat.RECORD_BYTES) ?: return
        TripFormat.record(bytes, 0)?.let(::add) ?: run { damaged = true }
    }
}

/** The next [size] bytes, or null when there are fewer. */
private fun InputStream.block(size: Int): ByteArray? {
    val bytes = ByteArray(size)
    var had = 0
    while (had < size) {
        val more = read(bytes, had, size - had)
        if (more < 0) return null
        had += more
    }
    return bytes
}
