package com.reau.app.trips

import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * One place that the rider marked on the way: where, when ([atMs], on the timeline of the trip then recorded) and the phone's offset from UTC there. [name] is empty until there is a way to give one. It never says where
 * or when in a text.
 */
internal data class TripPlaceMark(val atMs: Long, val offsetMin: Int, val latE7: Int, val lonE7: Int, val name: String = "") {
    /** As its file keeps it, after the version; the name goes as the digits of its bytes, so that it stays in its line. */
    fun line(): String = "$VERSION $latE7 $lonE7 $atMs $offsetMin ${name.encodeToByteArray().joinToString("") { byte -> DIGITS[byte.toInt() and 0xFF] }}"

    /** As a point of a trip, for what places one on a drawing or asks whether it is hidden. */
    fun point(tMs: Int = 0): TripPoint = TripPoint(TripKind.MOVE, tMs, latE7, lonE7)

    override fun toString(): String = "TripPlaceMark"

    companion object {
        private const val VERSION = 1
        private val DIGITS = List(256) { it.toString(16).padStart(2, '0') }
        private const val E7 = 1e7
        private val LINE = Regex("$VERSION (-?\\d{1,10}) (-?\\d{1,10}) (\\d{1,18}) (-?\\d{1,4}) ((?:[0-9a-f]{2}){0,240})")

        fun of(fix: TripFix, atMs: Long, offsetMin: Int): TripPlaceMark =
            TripPlaceMark(atMs, offsetMin, (fix.lat * E7).roundToInt(), (fix.lon * E7).roundToInt())

        /** What [line] has, or null when it is damaged, of another version, or no place on the Earth. */
        fun read(line: String): TripPlaceMark? {
            val said = LINE.matchEntire(line)?.groupValues ?: return null
            val latE7 = said[1].toIntOrNull()?.takeIf { abs(it.toLong()) <= TripCut.MOST_LAT }
            val lonE7 = said[2].toIntOrNull()?.takeIf { abs(it.toLong()) <= TripCut.MOST_LON }
            if (latE7 == null || lonE7 == null) return null
            val name = said[5].chunked(2).map { it.toInt(16).toByte() }.toByteArray().decodeToString()
            return TripPlaceMark(said[3].toLong(), said[4].toInt(), latE7, lonE7, TripNote.cut(name, TripNote.NAME_MOST))
        }
    }
}

/**
 * The one file of the places marked, in [dir], beside the trips: out of the backup. A line that cannot be read is passed over, and kept as it is, since a later REau may have written it. It is written whole or not at all,
 * and never past [mostBytes]: one that is larger is not read, nor written over. Nothing that goes wrong with it is said, since it has places.
 */
internal class TripMarksFile(private val dir: File, private val mostBytes: Int = MOST_BYTES) {
    private val file = File(dir, NAME)

    /** All there are, the oldest first. */
    @Synchronized
    fun all(): List<TripPlaceMark> = lines().orEmpty().mapNotNull(TripPlaceMark::read).distinctBy { it.atMs }.sortedBy { it.atMs }

    /** Keeps those of [marks] whose moment has none yet; false when they could not be kept, and then none of them is. */
    @Synchronized
    fun add(marks: List<TripPlaceMark>): Boolean {
        val had = lines() ?: return false
        val there = had.mapNotNullTo(HashSet()) { TripPlaceMark.read(it)?.atMs }
        val new = marks.filter { there.add(it.atMs) }
        return new.isEmpty() || write(had + new.map { it.line() })
    }

    /** Takes away the marks of the moments [atMs]; false when that could not be written. */
    @Synchronized
    fun remove(atMs: Collection<Long>): Boolean {
        val had = lines() ?: return false
        val left = had.filterNot { line -> TripPlaceMark.read(line)?.let { it.atMs in atMs } == true }
        return left.size == had.size || write(left)
    }

    /** Whether every line of the file can be read: else some trip may have a place that [all] does not give. */
    @Synchronized
    fun readsWhole(): Boolean = lines()?.all { TripPlaceMark.read(it) != null } == true

    /** True when there is none any more, nor anything half written of one. */
    @Synchronized
    fun forget(): Boolean = listOf(file, File(dir, "$NAME.new")).map { it.vanish() }.all { it }

    @Synchronized
    fun bytes(): Long = file.length()

    /** Null when the file is there and cannot be read. */
    private fun lines(): List<String>? {
        if (!file.exists()) return emptyList()
        val text = runCatching { file.takeIf { it.length() <= mostBytes }?.readText() }.getOrNull()
        return text?.split('\n')?.filter { it.isNotEmpty() }
    }

    private fun write(lines: List<String>): Boolean {
        if (lines.isEmpty()) return forget()
        val content = lines.joinToString("") { "$it\n" }.toByteArray()
        return content.size <= mostBytes && runCatching {
            dir.mkdirs()
            file.writeWhole { it.write(content) }
        }.getOrDefault(false)
    }

    companion object {
        const val NAME = "places.mark"
        const val MOST_BYTES = 1024 * 1024

        /** The most lines that are read of a copy's file. */
        const val MOST_LINES = 20_000
    }
}

/** How a tap on "Marcar" ends. */
internal enum class TripMarked { MARKED, NO_POSITION, NO_TRIP, NOT_KEPT }

/** And the [mark] that is kept, when it did. */
internal class TripMarking(val how: TripMarked, val mark: TripPlaceMark? = null)

/** The most that one trip has. */
internal const val MOST_MARKS = 500

/** Two taps closer than this are one mark. */
private const val TWICE_MS = 3_000L

/** Keeps [mark] as one of the trip [trip], which is under way. */
internal fun TripStore.mark(trip: Long, mark: TripPlaceMark): TripMarking {
    val had = marksOf(trip)
    had.firstOrNull { abs(it.atMs - mark.atMs) < TWICE_MS }?.let { return TripMarking(TripMarked.MARKED, it) }
    val kept = had.size < MOST_MARKS && marks.add(listOf(mark))
    return if (kept) TripMarking(TripMarked.MARKED, mark) else TripMarking(TripMarked.NOT_KEPT)
}

/**
 * The moments that are of the trip [id]: from its start to its end, and for a pause after it, since what is marked at the stop where a ride ends comes after its last point; never into the next one recorded here. One
 * received from others has none.
 */
private fun TripStore.momentsOf(id: Long): LongRange {
    if (origins.isReceived(id)) return LongRange.EMPTY
    val next = ownIds().lastOrNull { it > id } ?: Long.MAX_VALUE
    // The one being recorded has no totals at its top, and summing it up would read all of it at each look: with no next one, all that comes after its start is its own.
    if (next == Long.MAX_VALUE && !isSettled(id)) return id..next
    // Of a file that does not say how long it took, all that comes before the next one.
    val took = entry(id)?.totals?.totalMs ?: 0
    return id..if (took == 0) next - 1 else minOf(next - 1, id + took + TripRules.PAUSE_MS)
}

/** The places marked on the trip [id], the oldest first, of [among]: all there are, read once by who asks for many trips. */
internal fun TripStore.marksOf(id: Long, among: List<TripPlaceMark> = marks.all()): List<TripPlaceMark> {
    val since = among.filter { it.atMs >= id }
    if (since.isEmpty()) return since
    val moments = momentsOf(id)
    return since.filter { it.atMs in moments }
}

/** Whether the trip [id], of so many [meters], is one to keep: a short one is too when the rider marked a place on it. [among] as in [marksOf], asked for only then. */
internal fun TripStore.isKept(id: Long, meters: Int, among: () -> List<TripPlaceMark> = marks::all): Boolean =
    meters >= TripRules.LEAST_TRIP_M || marksOf(id, among()).isNotEmpty()

/** Takes away what was marked on the trip [id], before it is erased; true when none is left. */
internal fun TripStore.dropMarksOf(id: Long): Boolean = marksOf(id).let { of -> of.isEmpty() || marks.remove(of.map { it.atMs }) }

/**
 * Takes back the mark of the moment [atMs]; false when that could not be written. A trip that is over and was kept for that mark alone would stay on the phone out of the list, with its way: it goes too
 * ([eraseLeftover]), unless the recorder, by its [status], still has it.
 */
internal fun TripStore.unmark(atMs: Long, status: TripStatus, nowMs: Long): Boolean = synchronized(this) {
    val trip = ownIds().firstOrNull { it <= atMs }?.takeIf { id -> marksOf(id).any { it.atMs == atMs } }
    val removed = marks.remove(listOf(atMs))
    val recorders = trip != null && (status.mayChange(trip) || trip == status.markable)
    if (removed && trip != null && !recorders) eraseLeftover(trip, nowMs)
    removed
}

/**
 * Erases the trip [id] if it is none to keep ([isKept]) and nothing else can be said for it: in doubt it stays, as one received, a part of one, one not read whole or one that REau may still go on with
 * ([TripWriter.resume]). Where the bike was left stays: the rider did not ask for an erasing. True when it was erased.
 */
internal fun TripStore.eraseLeftover(id: Long, nowMs: Long): Boolean {
    val entry = entry(id)?.takeIf { it.readable && it.totals.meters < TripRules.LEAST_TRIP_M } ?: return false
    if (nowMs - entry.endMs <= TripRules.PAUSE_MS + CLOCK_LEEWAY_MS) return false
    // Received, a part of a ride or made of others: none of these is what the recorder left behind.
    if (origins.isReceived(id) || partials.of(id) != null || seams.fileOf(id).exists()) return false
    if (!marks.readsWhole() || isKept(id, entry.totals.meters)) return false
    val whole = read(id, keepPoints = false)?.takeIf { !it.damaged && it.sum.totals.meters < TripRules.LEAST_TRIP_M }
    return whole != null && erase(entry.id)
}

/**
 * [eraseLeftover] for each one that may be one, before a new recording: a short one whose mark was taken back while REau might still go on with it. By the size of its file first: a larger one is not opened.
 */
internal fun TripStore.eraseLeftovers(nowMs: Long) {
    for (id in ownIds().filter { fileOf(it).length() <= MOST_LEFTOVER_BYTES }) synchronized(this) { eraseLeftover(id, nowMs) }
}

/** Over three thousand points, the better part of an hour of movement: far more than a trip of less than [TripRules.LEAST_TRIP_M] has. */
private const val MOST_LEFTOVER_BYTES = 64 * 1024L

/** What the time of day may be set by between the end of a trip and now. */
private const val CLOCK_LEEWAY_MS = 60_000L

/** Keeps those of [brought], from a copy, that are of a trip that is here and are not kept yet, no more than a trip may have; null when all of them are, else why not. */
internal fun TripStore.bringMarks(brought: List<TripPlaceMark>): TripsLack? {
    var lack: TripsLack? = null
    val ids = ownIds()
    // The file is read once and written once, however many trips the copy has marks of.
    val had = marks.all()
    val there = had.mapTo(HashSet()) { it.atMs }
    val fit = ArrayList<TripPlaceMark>()
    for ((id, of) in brought.distinctBy { it.atMs }.groupBy { mark -> ids.firstOrNull { it <= mark.atMs } }) {
        if (id == null) continue
        val moments = momentsOf(id)
        val new = of.filter { it.atMs in moments && it.atMs !in there }
        val within = new.take((MOST_MARKS - had.count { it.atMs in moments }).coerceAtLeast(0))
        if (within.size < new.size) lack = TripsLack.LIMIT
        fit += within
    }
    return if (marks.add(fit)) lack else TripsLack.ROOM
}

/** Marks where the bike is now, if a trip is being recorded; on the recorder's thread, and done even when the page is left at once. */
internal suspend fun TripWatch.mark(): TripMarking = withContext(Dispatchers.IO + NonCancellable) { runs?.run?.mark() ?: TripMarking(TripMarked.NO_TRIP) }
