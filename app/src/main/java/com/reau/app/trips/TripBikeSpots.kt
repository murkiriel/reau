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

    /** The ones that there are. */
    fun all(): List<TripParkedFile> = dir.list().orEmpty().mapNotNull { NAME.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.distinct().map(::of)

    private companion object {
        const val BEFORE = "parked-"
        const val AFTER = ".spot"
        val NAME = Regex("""$BEFORE(\d+)\$AFTER(\.new)?""")
    }
}

/** The place of the motorcycle [bike], or, when it is not known which it is, that of the panel ([pod]). */
internal fun TripStore.parkedAt(bike: Int?, pod: Boolean): TripParkedFile = bike?.let(bikeSpots::of) ?: parkedLoose(pod)

internal fun TripStore.parkedLoose(pod: Boolean): TripParkedFile = if (pod) parkedPod else parked

/** Where the motorcycle that the panel shows was left ([shownOf]). */
internal fun TripStore.parkedOf(pod: Boolean): TripParkedFile = parkedAt(book?.shownOf(if (pod) PanelType.POD else PanelType.DASH)?.number, pod)

/** Every file of a place that there may be. */
internal fun TripStore.allParked(): List<TripParkedFile> = listOf(parked, parkedPod) + bikeSpots.all()

/** Hands the place kept for no motorcycle to [bike]; one that it has already stays. False when it could not be done. */
internal fun TripStore.adoptParked(bike: Int, pod: Boolean): Boolean = parkedLoose(pod).moveTo(bikeSpots.of(bike))
