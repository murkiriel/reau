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
    /** Whether any of [points] is where this one would hide it: in its square, or as near its middle as the corners and a little more. A point not yet in a square counts as the smallest one it is in. */
    fun isOn(points: List<TripPoint>): Boolean {
        val square = TripHiding.smallestSquare(this).copy(side = max(side, SMALLEST_SIDE), wide = true)
        return points.any { square.covers(at(it)) }
    }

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
 * stops there on its way, has nothing hidden there when it is shared by itself; the files already sent stay where they went; a picture of the screen is no file, and fixes nothing.
 *
 * What is kept of a place goes with the trips that need it ([letGo]), so that nothing on the phone says where somebody lives or stopped once the last of them is erased.
 */
internal class TripCuts(private val dir: File, private val isTrip: (Long) -> Boolean) {
    private var tidied = false

    @Synchronized
    fun of(id: Long): List<TripCut> = cutsIn(fileOf(id))

    /** Adds [cuts] to what is kept of the trip [id]; true also when there is no such trip, and nothing to keep. [ahead]: the trip is not here yet, and comes right after. */
    @Synchronized
    fun add(id: Long, cuts: List<TripCut>, ahead: Boolean = false): Boolean {
        tidy()
        val had = of(id)
        val all = (had + cuts).distinct()
        if (all == had || !ahead && !isTrip(id)) return true
        return fileOf(id).keepCuts(all)
    }

    /**
     * Sees to what was kept of a trip that is erased ([gone]), with the trips that are [left], the one being recorded too. A trip needs a place when the square of it covers where the trip starts or ends ([ends]), or, for one
     * that it already keeps, any point of its [way]: a half of a cut trip hides the home that it goes by. Who does not need it keeps it no more. When none that keeps it needs it, the ones that start or end there are given
     * its square, the smallest, which hides no more than what they would have taken from the erased one. A trip whose way cannot be read (null) keeps what it has. False when some of this could not be written.
     */
    @Synchronized
    fun letGo(gone: List<TripCut>, left: List<Long>, ends: (Long) -> List<TripPoint>, way: (Long) -> List<TripPoint>?): Boolean {
        if (gone.isEmpty()) return true
        val had = left.associateWith(::of)
        val now = HashMap(had)
        val endsOf = HashMap<Long, List<TripPoint>>()
        fun endsRead(id: Long) = endsOf.getOrPut(id) { ends(id) }
        for (place in gone.map { it.latE7 to it.lonE7 }.distinct()) {
            fun isThere(cut: TripCut) = cut.latE7 to cut.lonE7 == place
            val area = (gone + had.values.flatten()).filter(::isThere).maxBy { it.side }
            val holders = had.filterValues { of -> of.any(::isThere) }.keys
            val staying = holders.filter { id -> area.isOn(endsRead(id)) || way(id)?.let(area::isOn) != false }
            for (id in holders - staying.toSet()) now[id] = now.getValue(id).filterNot(::isThere)
            if (staying.isNotEmpty() || area.side == 0) continue
            val square = area.copy(side = TripCut.SMALLEST_SIDE, wide = false)
            for (id in left) if (area.isOn(endsRead(id))) now[id] = now.getValue(id) + square
        }
        return now.filter { it.value != had[it.key] }.map { (id, of) -> fileOf(id).keepCuts(of) }.all { it }
    }

    /** How the trips whose [ends] these are, the oldest first, are hidden together with a distance of [meters]. */
    @Synchronized
    fun plan(ends: Map<Long, List<TripPoint>>, meters: Int): TripHidingPlan {
        if (meters <= 0) return TripHidingPlan(TripHiding(emptyList(), 0), this, emptyMap())
        tidy()
        val known = files().sortedBy { it.name }.flatMapTo(LinkedHashSet(), ::cutsIn)
        val fixed = ends.mapValues { (id, points) -> TripCut.fix(points.map(TripCut::at), of(id), known, meters).also { known += it } }
        return TripHidingPlan(TripHiding(emptyList(), meters, fixed.values.flatten().distinct()), this, fixed)
    }

    /** Erases what is kept of the trip [id], also what was half written of it. When it cannot be, the next use of these files tries again ([tidy]). */
    @Synchronized
    fun erase(id: Long): Boolean {
        val gone = listOf(fileOf(id), File(dir, "$id$EXTENSION.new")).map { it.vanish() }.all { it }
        if (!gone) tidied = false
        return gone
    }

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

    companion object {
        const val EXTENSION = ".cut"
    }
}

private fun cutsIn(file: File): List<TripCut> = runCatching { TripCut.read(file.readText()) }.getOrDefault(emptyList())

/** Writes [cuts] as all that this file has, and takes it away when they are none; false when it could not be done. */
private fun File.keepCuts(cuts: List<TripCut>): Boolean {
    if (cuts.isEmpty()) return vanish()
    parentFile?.mkdirs()
    return writeWhole { out -> out.write(cuts.joinToString("\n") { it.line() }.toByteArray()) }
}
