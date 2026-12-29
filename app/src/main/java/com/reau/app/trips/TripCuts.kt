package com.reau.app.trips

import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A place of a trip that is kept to the rider in what is shared: the point, as the trip has it, and the [side] of the grid whose square hides it, fixed by the first file in which it did; 0 until then.
 * It never says where it is in a text.
 */
internal data class TripCut(val latE7: Int, val lonE7: Int, val side: Int = 0) {
    /** Whether the square of this one hides [place] too: a place so near the square's middle is as far inside its circle as one of the square itself. */
    fun covers(place: TripCut): Boolean = side > 0 && TripHiding.awayFromSquare(this, place) <= side * sqrt(0.5)

    /** The same point, to the last digit: one of two parts of a trip, or of a copy of it. */
    fun isAt(place: TripCut): Boolean = latE7 == place.latE7 && lonE7 == place.lonE7

    fun line(): String = "$latE7 $lonE7 $side"

    override fun toString(): String = "TripCut"

    companion object {
        private const val MOST_LAT = 900_000_000
        private const val MOST_LON = 1_800_000_000
        private const val MOST_SIDE = 100_000

        fun at(point: TripPoint): TripCut = TripCut(point.latE7, point.lonE7)

        /** What [text] has, one to a line, as [line] writes them; what is none of them is passed over. No trip has more than [MOST] of them, and a file that says so is anybody's. */
        fun read(text: String): List<TripCut> = text.lineSequence().mapNotNull(::of).take(MOST).toList()

        private const val MOST = 1_000

        private fun of(line: String): TripCut? {
            val (lat, lon, side) = line.split(' ').map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 } ?: return null
            return TripCut(lat, lon, side).takeIf { abs(lat) <= MOST_LAT && abs(lon) <= MOST_LON && side in 0..MOST_SIDE }
        }

        /**
         * The squares that hide [places], and all that a trip had hidden before ([own]), with a distance of [meters]. A place keeps the square that it was first given: one of the trip's own that covers it, or else one that
         * another trip ([known]) gave to the very same point, or gave with this distance to a place as near; only with none of those it gets a square of [meters].
         */
        fun fix(places: List<TripCut>, own: List<TripCut>, known: List<TripCut>, meters: Int): List<TripCut> {
            if (meters <= 0) return emptyList()
            val fixed = own.filterTo(ArrayList()) { it.side > 0 }
            // What was to be hidden from before goes first: an end of a part that is by one of them takes its square, and gives it no second one.
            for (place in own.filter { it.side == 0 } + places) {
                if (fixed.any { it.covers(place) }) continue
                fixed += known.firstOrNull { it.side > 0 && it.isAt(place) }
                    ?: known.firstOrNull { it.side == meters && it.covers(place) }
                    ?: TripCut(place.latE7, place.lonE7, meters)
            }
            return fixed.distinct()
        }
    }
}

/** How some trips are hidden in one file that goes out ([hiding]), and what is to be kept of that. */
internal class TripHidingPlan(val hiding: TripHiding, private val cuts: TripCuts, private val fixed: Map<Long, List<TripCut>>) {
    /** Writes down what is hidden, before a file leaves with it; false when it could not be done, and then none may leave. */
    fun keep(): Boolean = fixed.map { (id, of) -> cuts.add(id, of) }.all { it }
}

/**
 * What was hidden in the files that left, so that no later one says more: in [dir], a small file beside that of each trip. Without it two files of one trip, with two distances, or of its two parts after a cut, would show
 * circles around two middles, and where the two squares meet is where the place is. With it each place keeps one square, and another distance only makes the circle around its middle larger or smaller.
 *
 * What it does not keep from anybody: a shorter distance picked later shows the way up to that distance from the place, and "Não esconder" shows all; one place may have two squares when trips that start there first left
 * with two distances; a trip that only goes by the place, shared by itself, has nothing hidden there, whatever a file with several of them had; a trip that is erased takes its squares with it, and the files already sent
 * stay where they went; a picture of the screen is no file, and fixes nothing.
 */
internal class TripCuts(private val dir: File, private val isTrip: (Long) -> Boolean) {
    @Synchronized
    fun of(id: Long): List<TripCut> = read(fileOf(id))

    /** Adds [cuts] to what is kept of the trip [id]; true also when there is no such trip, and nothing to keep. [ahead]: the trip is not here yet, and comes right after. */
    @Synchronized
    fun add(id: Long, cuts: List<TripCut>, ahead: Boolean = false): Boolean {
        if (!ahead && !isTrip(id)) return true
        val had = of(id)
        val all = (had + cuts).distinct()
        if (all == had) return true
        dir.mkdirs()
        return fileOf(id).writeWhole { out -> out.write(all.joinToString("\n") { it.line() }.toByteArray()) }
    }

    /** How the trips whose [ends] these are, the oldest first, are hidden together with a distance of [meters]. */
    @Synchronized
    fun plan(ends: Map<Long, List<TripPoint>>, meters: Int): TripHidingPlan {
        if (meters <= 0) return TripHidingPlan(TripHiding(emptyList(), 0), this, emptyMap())
        val known = files().sortedBy { it.name }.flatMapTo(ArrayList(), ::read)
        val fixed = ends.mapValues { (id, points) -> TripCut.fix(points.map(TripCut::at), of(id), known, meters).also { known += it } }
        return TripHidingPlan(TripHiding(emptyList(), meters, fixed.values.flatten().distinct()), this, fixed)
    }

    @Synchronized
    fun erase(id: Long): Boolean = fileOf(id).vanish()

    @Synchronized
    fun eraseAll(): Boolean = files(whole = false).map { it.vanish() }.all { it }

    fun bytes(): Long = files().sumOf { it.length() }

    private fun fileOf(id: Long) = File(dir, "$id$EXTENSION")

    /** The files there are; with [whole] false, a half-written one that was left behind too. */
    private fun files(whole: Boolean = true): List<File> =
        dir.listFiles { file -> if (whole) file.name.endsWith(EXTENSION) else EXTENSION in file.name }.orEmpty().toList()

    private fun read(file: File): List<TripCut> = runCatching { TripCut.read(file.readText()) }.getOrDefault(emptyList())

    companion object {
        const val EXTENSION = ".cut"
    }
}
