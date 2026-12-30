package com.reau.app.trips

import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Where the bike was left: the last good reading of the GPS with the dash or the Pod connected, as it is, since it is shown to the owner of the phone alone (what is hidden of a trip is for what is shared).
 * [atMs] is when it was, on the timeline of the trip then recorded, and [offsetMin] the phone's offset from UTC there. It never says where or when in a text.
 */
internal class TripParked(val atMs: Long, val offsetMin: Int, private val latE7: Int, private val lonE7: Int) {
    /** What a map app is asked to show: the place with a pin on it, written the same way in every language. */
    val place: String get() = String.format(Locale.ROOT, "%.7f,%.7f", latE7 / E7, lonE7 / E7).let { "geo:$it?q=$it" }

    /** As its file keeps it, after the version. The end of the line tells that it is whole. */
    fun line(): String = "$VERSION $latE7 $lonE7 $atMs $offsetMin\n"

    override fun toString(): String = "TripParked"

    companion object {
        private const val VERSION = 1
        private const val E7 = 1e7
        private val LINE = Regex("$VERSION (-?\\d{1,10}) (-?\\d{1,10}) (\\d{1,18}) (-?\\d{1,4})\n")

        fun of(fix: TripFix, atMs: Long, offsetMin: Int): TripParked = TripParked(atMs, offsetMin, (fix.lat * E7).roundToInt(), (fix.lon * E7).roundToInt())

        /** What [text] has, or null when it is damaged, of another version, or no place on the Earth. */
        fun read(text: String): TripParked? {
            val said = LINE.matchEntire(text)?.groupValues ?: return null
            val latE7 = said[1].toIntOrNull()?.takeIf { abs(it.toLong()) <= TripCut.MOST_LAT }
            val lonE7 = said[2].toIntOrNull()?.takeIf { abs(it.toLong()) <= TripCut.MOST_LON }
            return if (latE7 == null || lonE7 == null) null else TripParked(said[3].toLong(), said[4].toInt(), latE7, lonE7)
        }

        /**
         * What the page offers of [kept]: only with the trips being recorded, with some of them there, and with the dash and the Pod not connected ([withPanel]), since with them the bike is not parked for REau.
         */
        fun toShow(kept: TripParked?, recording: Boolean, withPanel: Boolean, trips: List<TripEntry>?): TripParked? =
            kept?.takeIf { recording && !withPanel && !trips.isNullOrEmpty() }
    }
}

/** The one small file of [TripParked], in [dir], beside the trips: out of the backup and of the copy of the trips. Nothing that goes wrong with it is said, since it has the place. */
internal class TripParkedFile(private val dir: File) {
    private val file = File(dir, NAME)

    @Synchronized
    fun read(): TripParked? = runCatching { file.takeIf { it.length() in 1..MOST_BYTES }?.readText() }.getOrNull()?.let(TripParked::read)

    /** Puts [parked] in place of what was there, whole or not at all. */
    @Synchronized
    fun keep(parked: TripParked): Boolean = runCatching {
        dir.mkdirs()
        file.writeWhole { it.write(parked.line().toByteArray()) }
    }.getOrDefault(false)

    /** True when there is none any more, nor anything half written of one. */
    @Synchronized
    fun forget(): Boolean = listOf(file, File(dir, "$NAME.new")).map { it.vanish() }.all { it }

    private companion object {
        const val NAME = "parked.spot"
        const val MOST_BYTES = 100L
    }
}

/**
 * The rider erases the trip [id], or all of them (null): what [TripParked] has goes with the trip it is of, which is the last one that had begun by then and had not been over for long, whatever was cut or
 * joined since. With no trip left it goes too. It is not for what REau takes away by itself ([TripStore.erase]).
 */
internal fun TripStore.eraseAsked(id: Long?): Boolean {
    if (id == null) return eraseAll()
    // The place goes first: REau ended in the middle leaves the trip, to be erased again, and not a place with no trip.
    val forgotten = parked.read()?.let { tripAt(it.atMs) } != id || parked.forget()
    val gone = erase(id)
    return (ids().isNotEmpty() || parked.forget()) && gone && forgotten
}

private fun TripStore.tripAt(atMs: Long): Long? {
    val id = ids().firstOrNull { it <= atMs } ?: return null
    // Of a file that does not say how long it took, the place is taken to be.
    val took = entry(id)?.totals?.totalMs ?: 0
    return id.takeIf { took == 0 || atMs <= id + took + TripRules.PAUSE_MS }
}
