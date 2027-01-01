package com.reau.app.trips

import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Where the bike was left: the last good reading of the GPS with the dash or the Pod connected, or the one the rider asked for on the main screen ([byHand]), as it is, since it is shown to the owner of the phone
 * alone (what is hidden of a trip is for what is shared). [atMs] is when it was, on the timeline of the trip then recorded, or by the phone's clock when marked by hand, and [offsetMin] the phone's offset from UTC
 * there. A point marked by hand belongs to no trip. It never says where or when in a text.
 */
internal class TripParked(val atMs: Long, val offsetMin: Int, private val latE7: Int, private val lonE7: Int, val byHand: Boolean = false) {
    /** What a map app is asked to show: the place with a pin on it, written the same way in every language. */
    val place: String get() = String.format(Locale.ROOT, "%.7f,%.7f", latE7 / E7, lonE7 / E7).let { "geo:$it?q=$it" }

    /** As its file keeps it, after the version, which also says who marked it. The end of the line tells that it is whole. */
    fun line(): String = "${if (byHand) HAND else SEEN} $latE7 $lonE7 $atMs $offsetMin\n"

    /** How far it is from [fix], in a straight line over the ground. */
    fun metersFrom(fix: TripFix): Double = TripGeo.meters(fix.lat, fix.lon, latE7 / E7, lonE7 / E7)

    /** Which way it is from [fix], in degrees from true north, clockwise, from 0 to under 360. */
    fun bearingFrom(fix: TripFix): Double = TripGeo.bearing(fix.lat, fix.lon, latE7 / E7, lonE7 / E7)

    /**
     * Whether a reading of [seenAtMs] that waited to be written must not take its place: it was marked by hand after that reading, and only a moment after ([HAND_HOLDS_MS]), so that a clock set back holds nothing
     * back for long.
     */
    fun holdsOff(seenAtMs: Long): Boolean = byHand && atMs - seenAtMs in 0..HAND_HOLDS_MS

    override fun toString(): String = "TripParked"

    companion object {
        /** The first number of the line: 1 for what the recorder saw, as every file written until now has it, and 2 for what the rider marked. */
        private const val SEEN = 1
        private const val HAND = 2
        private const val E7 = 1e7
        private const val HAND_HOLDS_MS = 2 * 60_000L
        private val LINE = Regex("($SEEN|$HAND) (-?\\d{1,10}) (-?\\d{1,10}) (\\d{1,18}) (-?\\d{1,4})\n")

        fun of(fix: TripFix, atMs: Long, offsetMin: Int, byHand: Boolean = false): TripParked =
            TripParked(atMs, offsetMin, (fix.lat * E7).roundToInt(), (fix.lon * E7).roundToInt(), byHand)

        /** What [text] has, or null when it is damaged, of another version, or no place on the Earth. */
        fun read(text: String): TripParked? {
            val said = LINE.matchEntire(text)?.groupValues ?: return null
            val latE7 = said[2].toIntOrNull()?.takeIf { abs(it.toLong()) <= TripCut.MOST_LAT }
            val lonE7 = said[3].toIntOrNull()?.takeIf { abs(it.toLong()) <= TripCut.MOST_LON }
            return if (latE7 == null || lonE7 == null) null else TripParked(said[4].toLong(), said[5].toInt(), latE7, lonE7, said[1] == "$HAND")
        }
    }
}

/**
 * One small file of [TripParked], [name], in [dir], beside the trips: out of the backup and of the copy of the trips. There is one for each motorcycle ([TripBikeSpots]), and none ever
 * touches another ([parkedOf]). Nothing that goes wrong with it is said, since it has the place.
 */
internal class TripParkedFile(private val dir: File, private val name: String = DASH) {
    private val file = File(dir, name)

    @Synchronized
    fun read(): TripParked? = runCatching { file.takeIf { it.length() in 1..MOST_BYTES }?.readText() }.getOrNull()?.let(TripParked::read)

    /** Puts [parked] in place of what was there, whole or not at all. */
    @Synchronized
    fun keep(parked: TripParked): Boolean = runCatching {
        dir.mkdirs()
        file.writeWhole { it.write(parked.line().toByteArray()) }
    }.getOrDefault(false)

    /**
     * Keeps a point that the recorder saw, unless what was marked by hand holds it off ([TripParked.holdsOff]): null then. It asks and writes under the one lock that a mark by hand takes, so none can come between.
     */
    @Synchronized
    fun keepSeen(parked: TripParked): Boolean? = if (read()?.holdsOff(parked.atMs) == true) null else keep(parked)

    /** True when there is none any more, nor anything half written of one. */
    @Synchronized
    fun forget(): Boolean = listOf(file, File(dir, "$name.new")).map { it.vanish() }.all { it }

    /** Hands what this file has to [other], in one step, so that the app ended in the middle leaves it in one of the two; one that [other] has already stays. False when it could not be done. */
    @Synchronized
    fun moveTo(other: TripParkedFile): Boolean = !file.exists() || other.file.exists() || file.renameTo(other.file)

    companion object {
        /** The Dash's keeps the name that the only file had. */
        const val DASH = "parked.spot"
        const val POD = "parked-pod.spot"
        private const val MOST_BYTES = 100L
    }
}

/** Whether any motorcycle has a place kept. */
internal fun TripStore.anyParked(): Boolean = allParked().any { it.read() != null }

/** True when none has one any more. */
internal fun TripStore.forgetParked(): Boolean = allParked().map { it.forget() }.all { it }

/**
 * Before each panel had its own place there was one, and nothing says of which: once, it goes to the panel that is chosen then ([pod]). [done] says that this was seen to, and [mark] keeps that it was. Ended in the
 * middle, it is done again with nothing lost and nothing twice ([TripParkedFile.moveTo]).
 */
internal fun TripStore.shareOutParked(pod: Boolean, done: Boolean, mark: () -> Unit) {
    if (done || pod && !parked.moveTo(parkedPod)) return
    mark()
}

/**
 * The rider erases the trip [id], or all of them (null): what [TripParked] has, of any motorcycle, goes with the trip it is of, which is the last one that had begun by then and had not been over for long, whatever was cut or
 * joined since. With no trip left it goes too. A point marked by hand is of no trip: it goes only when all of them are erased. It is not for what REau takes away by itself ([TripStore.erase]).
 */
internal fun TripStore.eraseAsked(id: Long?): Boolean {
    if (id == null) return eraseAll()
    // One that is not erased now keeps its place ([TripJournal.holdsBack]).
    if (synchronized(this) { journal.holdsBack(id) }) return false
    // The place goes first: REau ended in the middle leaves the trip, to be erased again, and not a place with no trip.
    val spots = allParked()
    // With two motorcycles or more, erasing a trip, and also the last one of all, takes no other one's place: only its motorcycle's, and what is kept for none.
    val several = (book?.count ?: 0) >= 2
    val its = if (several) listOfNotNull(parked, parkedPod, bikes.of(id)?.let(bikeSpots::of)) else spots
    val forgotten = its.map { spot -> spot.read()?.takeIf { !it.byHand }?.let { tripAt(it.atMs) } != id || spot.forget() }.all { it }
    val unmarked = dropMarksOf(id)
    val gone = erase(id)
    val none = ids().isEmpty()
    // Each is done, whatever the others said.
    val cleared = (its.map { !none || it.read()?.byHand == true || it.forget() } + (!none || marks.forget())).all { it }
    return cleared && gone && forgotten && unmarked
}

internal fun TripStore.tripAt(atMs: Long): Long? {
    val id = ownIds().firstOrNull { it <= atMs } ?: return null
    // Of a file that does not say how long it took, the place is taken to be.
    val took = entry(id)?.totals?.totalMs ?: 0
    return id.takeIf { took == 0 || atMs <= id + took + TripRules.PAUSE_MS }
}
