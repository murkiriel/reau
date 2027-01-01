package com.reau.app.trips

import com.reau.app.bikes.shownOf
import com.reau.app.settings.PanelType
import java.io.File

/**
 * One place for each motorcycle, in [dir]: `parked-3.spot`. The two files of before ([TripParkedFile.DASH] and [TripParkedFile.POD]) are for a motorcycle that is not known. One object for each file, since its writing and
 * reading hold each other off by it.
 */
internal class TripBikeSpots(private val dir: File) {
    private val files = HashMap<Int, TripParkedFile>()

    @Synchronized
    fun of(bike: Int): TripParkedFile = files.getOrPut(bike) { TripParkedFile(dir, "$BEFORE$bike$AFTER") }

    /** The place of [from] becomes that of [into] when it is the newer of the two, and [from] has none after; false when it could not be done, and done again it loses nothing. */
    fun join(from: Int, into: Int): Boolean {
        val left = of(from)
        val kept = of(into)
        val newer = left.read()?.takeIf { it.atMs > (kept.read()?.atMs ?: Long.MIN_VALUE) }
        return (newer == null || kept.keep(newer)) && left.forget()
    }

    /** The ones that there are. */
    fun all(): List<TripParkedFile> = numbers().map(::of)

    /** The highest number of a motorcycle that has a file here; 0 with none. */
    val highest: Int get() = numbers().maxOrNull() ?: 0

    private fun numbers(): List<Int> = dir.list().orEmpty().mapNotNull { NAME.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.distinct()

    private companion object {
        const val BEFORE = "parked-"
        const val AFTER = ".spot"
        val NAME = Regex("""$BEFORE(\d+)\$AFTER(\.new)?""")
    }
}

/** The highest number of a motorcycle that the trips or the places have. */
internal val TripStore.highestBike: Int get() = maxOf(bikes.highest, bikeSpots.highest)

/** All that the trips have of the motorcycle [from] is of [into], the place too: the two turned out to be one. */
internal fun TripStore.joinBikes(from: Int, into: Int): Boolean = synchronized(this) {
    journal.finish()
    bikes.renumber(from, into) && bikeSpots.join(from, into)
}

/** The place of the motorcycle [bike], or, when it is not known which it is, that of the panel ([pod]). */
internal fun TripStore.parkedAt(bike: Int?, pod: Boolean): TripParkedFile = bike?.let(bikeSpots::of) ?: parkedLoose(pod)

internal fun TripStore.parkedLoose(pod: Boolean): TripParkedFile = if (pod) parkedPod else parked

/** Where the motorcycle that the panel shows was left ([shownOf]); with no place of its own, and it the only one of its type paired here, the place kept for none is its. */
internal fun TripStore.parkedOf(pod: Boolean): TripParkedFile {
    val type = if (pod) PanelType.POD else PanelType.DASH
    val shown = book?.shownOf(type)
    val own = parkedAt(shown?.number, pod)
    val alone = shown?.here == true && own.read() == null && parkedLoose(pod).read() != null && book?.all()?.count { it.type == type && it.here } == 1
    return if (alone) parkedLoose(pod) else own
}

/** Every file of a place that there may be. */
internal fun TripStore.allParked(): List<TripParkedFile> = listOf(parked, parkedPod) + bikeSpots.all()

/** Hands the place kept for no motorcycle to [bike]; one that it has already stays. False when it could not be done. */
internal fun TripStore.adoptParked(bike: Int, pod: Boolean): Boolean = parkedLoose(pod).moveTo(bikeSpots.of(bike))
