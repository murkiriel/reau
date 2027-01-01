package com.reau.app.trips

/**
 * The trips as the screens are to show them: [mine], of the motorcycle in use, and [loose], of none that the book knows. There is no sum of all of them anywhere: the totals, the periods and the search are of one list.
 */
internal class TripsOfBike(val mine: List<TripEntry>, val loose: List<TripEntry>) {
    override fun toString(): String = "TripsOfBike"

    companion object {
        /** Of [all], with [shown] in use among the motorcycles [known]. With none in use there is no motorcycle at all, and the trips of none are all there is to show. */
        fun of(all: List<TripEntry>, shown: Int?, known: Set<Int>): TripsOfBike {
            val loose = all.filter { it.bike == null || it.bike !in known }
            return TripsOfBike(if (shown == null) loose else all.filter { it.bike == shown }, loose)
        }
    }
}

/** The trips of the motorcycle in use, and those of none ([TripsOfBike]). */
internal fun TripStore.entriesByBike(): TripsOfBike {
    val known = book?.all().orEmpty().mapTo(HashSet()) { it.number }
    return TripsOfBike.of(entries(), book?.current?.takeIf { it in known }, known)
}

/** The rider says that the trips [ids] are of the motorcycle [bike]. True when all of them were marked. */
internal fun TripStore.assign(ids: Collection<Long>, bike: Int): Boolean = synchronized(this) {
    // With a change left to be done, what is written now could be undone by it.
    journal.finish() && ids.filter { fileOf(it).isFile }.map { bikes.set(it, bike) }.all { it }
}
