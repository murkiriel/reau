package com.reau.app.trips

import java.util.Random
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Made-up rides for the tests: a reading a second, with the wavering of a GPS. Nobody was ever here. */
internal class MadeUpRide(seed: Long, private val waver: Double = 4.0, private var lat: Double = 10.0, private var lon: Double = 20.0, private val speedNoise: Double = 0.25) {
    private val random = Random(seed)
    private var heading = 0.7
    private var offEast = 0.0
    private var offNorth = 0.0
    private var atMs = START_MS

    val fixes = ArrayList<TripFix>()

    /** What the bike really rode. */
    var realMeters = 0.0
        private set

    /** The sum of every reading, as a recorder with no rules would have it. */
    val naiveMeters: Double get() = fixes.zipWithNext().sumOf { (a, b) -> TripGeo.meters(a, b) }

    /** Rides [seconds] at [mps]; the GPS says nothing when not [heard], and is [offM] metres to the east when it errs. */
    fun ride(seconds: Int, mps: Double, heard: Boolean = true, offM: Double = 0.0, errorM: Float? = null) = apply {
        repeat(seconds) { second(mps, heard, offM, errorM) }
    }

    /** From one red light to the next: up to [top], and down again. */
    fun block(seconds: Int, top: Double) = apply {
        repeat(seconds) { i -> second(minOf(top, 1.5 * (i + 1), 1.5 * (seconds - i)), true, 0.0, null) }
    }

    fun stand(seconds: Int) = ride(seconds, 0.0)

    /** Time goes by with nobody listening. */
    fun away(seconds: Int) = apply { atMs += seconds * SECOND_MS }

    private fun second(mps: Double, heard: Boolean, offM: Double, errorM: Float?) {
        atMs += SECOND_MS
        if (mps > 1) heading += random.nextGaussian() * 0.03
        realMeters += mps
        lat += mps * cos(heading) / DEGREE_M
        lon += mps * sin(heading) / eastDegreeM()
        val fresh = waver * sqrt(1 - KEPT * KEPT)
        offEast = KEPT * offEast + random.nextGaussian() * fresh
        offNorth = KEPT * offNorth + random.nextGaussian() * fresh
        if (!heard) return
        val speed = max(0.0, mps + random.nextGaussian() * speedNoise)
        fixes += TripFix(
            atMs, lat + offNorth / DEGREE_M, lon + (offEast + offM) / eastDegreeM(),
            errorM = errorM ?: (4 + random.nextFloat() * 8), speedMps = speed.toFloat(),
        )
    }

    private fun eastDegreeM() = DEGREE_M * cos(Math.toRadians(lat))

    companion object {
        const val START_MS = 1_000_000L
        const val SECOND_MS = 1_000L
        private const val DEGREE_M = 111_195.0
        private const val KEPT = 0.95
    }
}

/** The trips in the memory, for the tests of the rules. */
internal class ListBook : TripBook {
    class Trip(val startMs: Long) {
        val points = ArrayList<TripPoint>()
        val sum = TripSum()
        val totals: TripTotals get() = sum.totals
    }

    /** Every trip begun, the ones too short to be kept too. */
    val begun = ArrayList<Trip>()
    val trips: List<Trip> get() = begun.filter { it.totals.meters >= TripRules.LEAST_TRIP_M }

    override fun begin(atMs: Long) {
        begun += Trip(atMs)
    }

    override fun add(mark: TripMark) {
        val trip = begun.last()
        val point = TripPoint.of(mark, trip.startMs)
        trip.points += point
        trip.sum.add(point)
    }

    companion object {
        /** The trips that [fixes] make with the panel connected all along, each reading arriving at once. */
        fun of(fixes: List<TripFix>): ListBook = ListBook().also { book ->
            val boundary = TripBoundary(book).apply { connected(MadeUpRide.START_MS) }
            val motion = TripMotion()
            for (fix in fixes) boundary.take(motion.take(fix, nowMs = fix.atMs, TripPanel.HERE))
            boundary.take(motion.end())
        }
    }
}
