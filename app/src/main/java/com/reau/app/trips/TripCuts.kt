package com.reau.app.trips

import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * A place of a trip that is kept to the rider in what is shared. With a [side] of 0 it is the point itself, which the next file is to hide. Then it is the square that hides it, of the side that the first of those files
 * took: no more is kept of the place than the middle of the smallest square that it is in ([TripHiding.smallestSquare]), which other trips have after this one is erased. [wide]: what is hidden here is a little out of that
 * square, and the circle is [NEAR_M] wider for it, around the same middle. [order]: which one it is of all the squares that were given, the first being 1. It never says where it is in a text.
 */
internal data class TripCut(val latE7: Int, val lonE7: Int, val side: Int = 0, val wide: Boolean = false, val order: Int = 0) {
    /** How far from the middle of its square the places are that this one hides, in metres: all of the square, and what is as near the middle as its corners are. */
    val reach: Double get() = side * sqrt(0.5) + if (wide) NEAR_M else 0.0

    /** Whether this one hides [place] too. */
    fun covers(place: TripCut): Boolean = side > 0 && TripHiding.awayFromSquare(this, place) <= reach

    /** This one in a file that hides [meters]: its square is the one of that distance, or its own where that is larger. The small square of a file that hid less is not to be told by the ones that hide more. */
    fun grown(meters: Int): TripCut = copy(side = max(side, sideFor(meters)))

    fun line(): String = "$latE7 $lonE7 $side ${if (wide) 1 else 0} $order"

    override fun toString(): String = "TripCut"

    companion object {
        const val MOST_LAT = 900_000_000
        const val MOST_LON = 1_800_000_000

        /** The sides that a square may have, in metres: each is twice the one before, so that every square is made of four whole ones of the side before it. */
        private val SIDES = listOf(250, 500, 1_000, 2_000)
        val SMALLEST_SIDE: Int = SIDES.first()
        val LARGEST_SIDE: Double = SIDES.last().toDouble()

        /** The side of the squares for a distance of [meters]: no shorter than it, up to the largest there is. */
        fun sideFor(meters: Int): Int = SIDES.firstOrNull { it >= meters } ?: SIDES.last()

        /** Two places this near are taken for one, in metres: the GPS often finds the bike only after it has left home, and a square of its own for each of those starts would tell, with many trips, where the home is. */
        private const val NEAR_M = 250.0

        fun at(point: TripPoint): TripCut = TripCut(point.latE7, point.lonE7)

        /** What [text] has, one to a line, as [line] writes them; what is none of them is passed over. No trip has more than [MOST] of them, and a file that says so is anybody's. */
        fun read(text: String): List<TripCut> = text.lineSequence().mapNotNull(::of).take(MOST).toList()

        private const val MOST = 1_000

        private val LINE = Regex("(-?\\d+) (-?\\d+) (\\d+) ([01]) (\\d+)")

        private fun of(line: String): TripCut? {
            val numbers = LINE.matchEntire(line)?.groupValues?.drop(1)?.mapNotNull(String::toIntOrNull)?.takeIf { it.size == 5 } ?: return null
            return TripCut(numbers[0], numbers[1], numbers[2], numbers[3] == 1, numbers[4]).takeIf(::isOne)
        }

        private fun isOne(cut: TripCut): Boolean = abs(cut.latE7) <= MOST_LAT && abs(cut.lonE7) <= MOST_LON && (cut.side == 0 || cut.side in SIDES)

        /**
         * What hides [places], and all that a trip had hidden before ([own]), with a distance of [meters]. A place takes a square that is there already, with a wider circle if it has to: one of the trip's own, or else one
         * that another trip ([known]) was given, and of several always the one that was there first, or a home would have another square after each new one near it. Only with none near it gets the square that it is in.
         */
        fun fix(places: List<TripCut>, own: List<TripCut>, known: Collection<TripCut>, meters: Int): List<TripCut> {
            if (meters <= 0) return emptyList()
            val side = sideFor(meters)
            val fixed = own.filterTo(ArrayList()) { it.side > 0 }
            // Another trip's is taken at the side of this distance, whatever its own is: more is not hidden than was asked for.
            val others = known.filter { it.side > 0 }.map { it.copy(side = side, wide = false) }.distinct().sortedBy { it.order }
            // What was to be hidden from before goes first: an end of a part that is by one of them takes its square, and gives it no second one.
            for (place in own.filter { it.side == 0 } + places) {
                val mine = fixed.map { it.grown(meters) }
                if (mine.any { it.covers(place) }) continue
                val order = 1 + ((fixed + others).maxOfOrNull { it.order } ?: 0)
                fixed += mine.firstThatHides(place) ?: others.firstThatHides(place) ?: TripHiding.smallestSquare(place).copy(side = side, order = order)
            }
            return fixed.distinct()
        }

        /** With the wider circle only where the other does not hide [place]. */
        private fun List<TripCut>.firstThatHides(place: TripCut): TripCut? =
            firstNotNullOfOrNull { cut -> listOf(cut, cut.copy(wide = true)).firstOrNull { it.covers(place) } }
    }
}

/** How some trips are hidden in one file that goes out ([hiding]), and what is to be kept of that. */
internal class TripHidingPlan(val hiding: TripHiding, private val cuts: TripCuts, private val fixed: Map<Long, List<TripCut>>) {
    /** Writes down what is hidden, before a file leaves with it; false when it could not be done, and then none may leave. */
    fun keep(): Boolean = fixed.map { (id, of) -> cuts.add(id, of) }.all { it }
}

/**
 * What was hidden in the files that left, so that no later one says more: in [dir], a small file beside that of each trip. Every place keeps the square that the first of them gave it, and gives it to the trips that start
 * or end near it, so that a hundred files say of a home what the first one said: in which square it is.
 *
 * What it does not keep from anybody: a shorter distance picked later shows the way up to that distance from the place, and a smaller square with it, and "Não esconder" shows all; a trip that only goes by the place, or
 * stops there on its way, has nothing hidden there when it is shared by itself; a trip that is erased takes its squares with it, and the files already sent stay where they went; a picture of the screen is no file, and
 * fixes nothing.
 */
internal class TripCuts(private val dir: File, private val isTrip: (Long) -> Boolean) {
    private var tidied = false

    @Synchronized
    fun of(id: Long): List<TripCut> = read(fileOf(id))

    /** Adds [cuts] to what is kept of the trip [id]; true also when there is no such trip, and nothing to keep. [ahead]: the trip is not here yet, and comes right after. */
    @Synchronized
    fun add(id: Long, cuts: List<TripCut>, ahead: Boolean = false): Boolean {
        tidy()
        val had = of(id)
        val all = (had + cuts).distinct()
        if (all == had || !ahead && !isTrip(id)) return true
        dir.mkdirs()
        return fileOf(id).writeWhole { out -> out.write(all.joinToString("\n") { it.line() }.toByteArray()) }
    }

    /** How the trips whose [ends] these are, the oldest first, are hidden together with a distance of [meters]. */
    @Synchronized
    fun plan(ends: Map<Long, List<TripPoint>>, meters: Int): TripHidingPlan {
        if (meters <= 0) return TripHidingPlan(TripHiding(emptyList(), 0), this, emptyMap())
        tidy()
        val known = files().sortedBy { it.name }.flatMapTo(LinkedHashSet(), ::read)
        val fixed = ends.mapValues { (id, points) -> TripCut.fix(points.map(TripCut::at), of(id), known, meters).also { known += it } }
        return TripHidingPlan(TripHiding(emptyList(), meters, fixed.values.flatten().distinct()), this, fixed)
    }

    @Synchronized
    fun erase(id: Long): Boolean = fileOf(id).vanish()

    @Synchronized
    fun eraseAll(): Boolean = files(whole = false).map { it.vanish() }.all { it }

    @Synchronized
    fun bytes(): Long {
        tidy()
        return files().sumOf { it.length() }
    }

    /**
     * Deletes, the first time, what was left behind when the app ended in the middle of something: what was hidden of a trip that was erased, or that never came, and a file that was not written whole. Never after that,
     * since what is hidden of a trip comes before it.
     */
    private fun tidy() {
        if (tidied) return
        tidied = true
        for (file in files(whole = false)) if (file.name.removeSuffix(EXTENSION).toLongOrNull()?.let(isTrip) != true) file.delete()
    }

    private fun fileOf(id: Long) = File(dir, "$id$EXTENSION")

    /** The files there are; with [whole] false, a half-written one that was left behind too. */
    private fun files(whole: Boolean = true): List<File> =
        dir.listFiles { file -> if (whole) file.name.endsWith(EXTENSION) else EXTENSION in file.name }.orEmpty().toList()

    private fun read(file: File): List<TripCut> = runCatching { TripCut.read(file.readText()) }.getOrDefault(emptyList())

    companion object {
        const val EXTENSION = ".cut"
    }
}
