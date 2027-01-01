@file:Suppress("MatchingDeclarationName")

package com.reau.app.trips

import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A waypoint that came with an opened GPX file: where it is, when ([atMs], null when the file does not say) and what it is called there, which is anybody's text ([clean]). It is of the trip nearest to it, on the way or
 * off it. It never says where, when or what in a text.
 */
internal data class TripPin(val latE7: Int, val lonE7: Int, val atMs: Long? = null, val name: String = "") {
    /** As its file keeps it, after the version; the name goes as the digits of its bytes, so that it stays in its line. */
    fun line(): String = "$VERSION $latE7 $lonE7 ${atMs ?: NO_TIME} ${name.encodeToByteArray().joinToString("") { byte -> DIGITS[byte.toInt() and 0xFF] }}"

    /** As a point of a trip, [tMs] after its start, for what places it on a drawing or asks whether it is hidden. */
    fun point(tMs: Int = 0): TripPoint = TripPoint(TripKind.MOVE, tMs, latE7, lonE7)

    override fun toString(): String = "TripPin"

    companion object {
        private const val VERSION = 1
        private const val NO_TIME = "-"
        private const val E7 = 1e7
        private val DIGITS = List(256) { it.toString(16).padStart(2, '0') }
        private val LINE = Regex("$VERSION (-?\\d{1,10}) (-?\\d{1,10}) (-|\\d{1,18}) ((?:[0-9a-f]{2}){0,240})")

        /**
         * Never a character that is not seen or that turns the text around (controls, formats as those of the two directions, separators of lines, half of a pair), in no more than a trip's name has. The two joiners
         * stay: an emoji made of several and the letters of some scripts need them; alone they are no name.
         */
        fun clean(text: String): String {
            val seen = buildString {
                for (code in text.codePoints()) when {
                    Character.isWhitespace(code) || Character.isSpaceChar(code) -> if (isNotEmpty() && last() != ' ') append(' ')
                    code in JOINERS || Character.getType(code).toByte() !in UNSEEN -> appendCodePoint(code)
                }
            }
            val cut = TripNote.cut(seen, TripNote.NAME_MOST).trim()
            return if (cut.all { it == ' ' || it.code in JOINERS }) "" else cut
        }

        /** The zero width non-joiner and joiner. */
        private val JOINERS = setOf(0x200C, 0x200D)

        private val UNSEEN = setOf(Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED)

        /** Null when [lat] or [lon] is no place on the Earth. */
        fun of(lat: Double?, lon: Double?, atMs: Long?, name: String): TripPin? {
            val north = lat?.takeIf { abs(it) <= 90.0 }
            val east = lon?.takeIf { abs(it) <= 180.0 }
            if (north == null || east == null) return null
            return TripPin((north * E7).roundToInt(), (east * E7).roundToInt(), atMs?.takeIf { it in TripCopy.STARTS }, clean(name))
        }

        /** What [line] has, or null when it is damaged, of another version, or no place on the Earth. */
        fun read(line: String): TripPin? {
            val said = LINE.matchEntire(line)?.groupValues ?: return null
            val latE7 = said[1].toIntOrNull()?.takeIf { abs(it.toLong()) <= TripCut.MOST_LAT }
            val lonE7 = said[2].toIntOrNull()?.takeIf { abs(it.toLong()) <= TripCut.MOST_LON }
            if (latE7 == null || lonE7 == null) return null
            val name = said[4].chunked(2).map { it.toInt(16).toByte() }.toByteArray().decodeToString()
            return TripPin(latE7, lonE7, said[3].toLongOrNull(), clean(name))
        }
    }
}

/** The waypoints of the trips, in [dir]: a small file beside that of each trip that came with some, written whole or not at all. Nothing that goes wrong with them is said, since they have places. */
internal class TripPins(private val dir: File, private val isTrip: (Long) -> Boolean) {
    private var tidied = false

    fun of(id: Long): List<TripPin> = runCatching { fileOf(id).takeIf { it.length() <= MOST_BYTES }?.readBytes() }.getOrNull()?.let(::read).orEmpty()

    /** Keeps [pins], no more than [MOST_OF_TRIP], for the trip [id]; with none there is no file. False when they could not be kept. */
    fun write(id: Long, pins: List<TripPin>): Boolean {
        // Before the file is there: they may come ahead of their trip, and the tidying would take them away.
        tidy()
        val content = content(pins) ?: return fileOf(id).vanish()
        return runCatching {
            dir.mkdirs()
            fileOf(id).writeWhole { it.write(content) }
        }.getOrDefault(false)
    }

    /**
     * Puts [to] in the place of the waypoint [from] of the trip [id]: with no [to] it goes, and with no [from] it is added. The other lines stay as they are, those that this version cannot read too. False when
     * [from] is not there, or it could not be written. One that is added goes at the line [at] of the file, or at its end when there is no such line.
     */
    @Synchronized
    fun change(id: Long, from: TripPin?, to: TripPin?, at: Int = -1): Boolean {
        val file = fileOf(id)
        val lines = pinLines(file)
        val found = from?.let { lines?.indexOfFirst { line -> TripPin.read(line) == from } }
        return lines != null && found != -1 && isTrip(id) && rewrite(file, lines, found, to, at)
    }

    private fun rewrite(file: File, lines: MutableList<String>, found: Int?, to: TripPin?, at: Int): Boolean {
        when {
            found == null -> to?.let { lines.add(if (at in 0..lines.size) at else lines.size, it.line()) }
            to == null -> lines.removeAt(found)
            else -> lines[found] = to.line()
        }
        if (lines.isEmpty()) return file.vanish()
        val content = lines.joinToString("") { "$it\n" }.toByteArray()
        return content.size <= MOST_BYTES && runCatching {
            dir.mkdirs()
            file.writeWhole { it.write(content) }
        }.getOrDefault(false)
    }

    /** True when the trip [id] has none any more. */
    fun erase(id: Long): Boolean = fileOf(id).vanish() && File(dir, "$id$EXTENSION$NEW").vanish()

    /** True when none is left. */
    fun eraseAll(): Boolean = files().map { it.vanish() }.all { it }

    fun bytes(): Long = files().sumOf { it.length() }

    /** Deletes, the first time, what an end of the app in the middle of something left behind: those whose trip never came or is gone, and a file that was not written whole. */
    @Synchronized
    fun tidy() {
        if (tidied) return
        tidied = true
        for (file in files()) if (file.name.removeSuffix(EXTENSION).toLongOrNull()?.let(isTrip) != true) file.delete()
    }

    fun fileOf(id: Long) = File(dir, "$id$EXTENSION")

    private fun files(): List<File> = dir.listFiles { file -> file.name.endsWith(EXTENSION) || file.name.endsWith("$EXTENSION$NEW") }.orEmpty().toList()

    companion object {
        const val EXTENSION = ".pins"
        private const val NEW = ".new"
        const val MOST_OF_TRIP = 500
        const val MOST_OF_FILE = 2_000

        /** More than [MOST_OF_TRIP] lines with the longest names take. */
        const val MOST_BYTES = 256 * 1024

        /** As the file has them; null with none. */
        fun content(pins: List<TripPin>): ByteArray? = pins.take(MOST_OF_TRIP).takeIf { it.isNotEmpty() }?.joinToString("") { "${it.line()}\n" }?.toByteArray()

        /** What of [bytes] reads as waypoints, no more than [MOST_OF_TRIP]. */
        fun read(bytes: ByteArray): List<TripPin> = bytes.decodeToString().lineSequence().mapNotNull(TripPin::read).take(MOST_OF_TRIP).toList()
    }
}

/** The lines of a file of waypoints, each as it is; none when there is no file, and null when it is there and cannot be read, or is larger than any is written. */
private fun pinLines(file: File): MutableList<String>? {
    val text = if (!file.exists()) "" else runCatching { file.takeUnless { it.length() > TripPins.MOST_BYTES }?.readText() }.getOrNull()
    return text?.split('\n')?.filter { it.isNotEmpty() }?.toMutableList()
}

/** The line of the file of the trip [id] that has [pin]; -1 when none does. */
internal fun TripPins.lineOf(id: Long, pin: TripPin): Int = pinLines(fileOf(id))?.indexOfFirst { TripPin.read(it) == pin } ?: -1

/**
 * A waypoint is drawn, and widens the drawing, when it is within half of the larger side of the path from it: one farther off would leave the path too small to be seen. Never less than [PIN_NEAR_LEAST_M] of it, nor
 * more than [PIN_NEAR_MOST_M]. Those past it are kept all the same, go in the copy and in the GPX file.
 */
internal const val PIN_NEAR_LEAST_M = 1_000.0
internal const val PIN_NEAR_MOST_M = 50_000.0

/** No path is looked at in more points than these to find what is near it: of all the paths of a file, and of one. */
private const val MOST_LOOKED = 10_000
private const val LOOKED = 2_000

/** [most] of these points, evenly along them, the first and the last among them; at least those two. */
private fun List<TripPoint>.sampled(most: Int): List<TripPoint> =
    if (size <= most || size < 2) this else List(maxOf(most, 2)) { this[(it.toLong() * lastIndex / (maxOf(most, 2) - 1)).toInt()] }

/** The points of one of [paths] paths that are looked at to find which of them is nearest to a waypoint. */
internal fun List<TripPoint>.lookedAmong(paths: Int): List<TripPoint> = sampled(MOST_LOOKED / maxOf(paths, 1))

/** How far from the path of [points] a waypoint may be to be drawn. */
private fun pinReach(points: List<TripPoint>): Double =
    ((TripShape.of(points)?.let { maxOf(it.wide, it.high) } ?: 0.0) / 2).coerceIn(PIN_NEAR_LEAST_M, PIN_NEAR_MOST_M)

/** Those of [pins] near the path [points] ([PIN_NEAR_MOST_M]), each as a point of the trip, at the moment of the path nearest to it: what is drawn. */
internal fun nearPins(points: List<TripPoint>, pins: List<TripPin>): List<TripPoint> =
    pins.zip(pinMoments(points, pins)).mapNotNull { (pin, tMs) -> tMs?.let(pin::point) }

/** For each of [pins], the moment of the path [points] nearest to it; null for one too far from it to be drawn, and for all with no path. */
internal fun pinMoments(points: List<TripPoint>, pins: List<TripPin>): List<Int?> {
    if (pins.isEmpty() || points.isEmpty()) return pins.map { null }
    val looked = points.sampled(LOOKED)
    val reach = pinReach(looked)
    return pins.map { pin ->
        val place = pin.point()
        val nearest = looked.minBy { TripGeo.meters(it, place) }
        nearest.tMs.takeIf { TripGeo.meters(nearest, place) <= reach }
    }
}

/** Each of [pins] with the path of [paths] nearest to it, the same one once, and no more than [TripPins.MOST_OF_TRIP] to each: the lists, in the order of the paths. */
internal fun pinsByPath(pins: List<TripPin>, paths: List<List<TripPoint>>): List<List<TripPin>> {
    val looked = paths.map { it.lookedAmong(paths.size) }
    val of = paths.map { LinkedHashSet<TripPin>() }
    for (pin in pins) {
        val place = pin.point()
        val nearest = looked.indices.minByOrNull { i -> looked[i].minOfOrNull { TripGeo.meters(it, place) } ?: Double.MAX_VALUE } ?: break
        if (of[nearest].size < TripPins.MOST_OF_TRIP) of[nearest] += pin
    }
    return of.map { it.toList() }
}
