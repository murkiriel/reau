package com.reau.app.backup

import com.reau.app.bikes.BikeCopy
import com.reau.app.bikes.BikeReturn
import com.reau.app.trips.TripCopy
import com.reau.app.trips.TripParked
import com.reau.app.trips.TripParkedFile
import com.reau.app.trips.TripStore
import com.reau.app.trips.TripsBack
import com.reau.app.trips.TripsLack
import com.reau.app.trips.TripsTooMuch
import com.reau.app.trips.eachEntry
import java.io.File
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * The trips and the motorcycles in a backup: the copy of the trips that there is already ([TripCopy]), as one file, without the GPX files, and where each motorcycle was left, which that copy never has. Back from it, all is
 * added: nothing that is here is touched or comes twice, and of each place the newer one stays. [now] is the phone's clock.
 */
internal class BackupTrips(private val store: TripStore, private val now: () -> Long = System::currentTimeMillis) {
    /** What is in a copy: how many [trips] and [bikes], and the [bytes] that they take once out of it. */
    class Found(val trips: Int, val bikes: Int, val bytes: Long)

    fun entries(goOn: () -> Unit, done: (Int) -> Unit): List<BackupEntry> = listOf(
        BackupEntry(BackupNames.SPOTS, spots()),
        // Last, and packed already. It has all the trips go by one at a time.
        BackupEntry(BackupNames.TRIPS, packed = true) { out -> TripCopy(store, goOn).write(Unclosed(out), gpx = false, done = done) },
    )

    private fun spots(): String {
        val loose = listOf(DASH to store.parked, POD to store.parkedPod)
        val own = store.book?.all().orEmpty().map { "${it.number}" to store.bikeSpots.of(it.number) }
        return (loose + own).mapNotNull { (whose, file) -> file.read()?.let { "$whose ${it.line()}" } }.joinToString("")
    }

    /** Reads the copy in [folder] to its end, keeping nothing but the book of the motorcycles, beside it; a [BackupFailure] when it is not whole. [goOn] throws when nobody waits for it. */
    fun look(folder: File, goOn: () -> Unit): Found {
        val copy = File(folder, BackupNames.TRIPS).takeIf { it.isFile } ?: return Found(0, 0, 0)
        var trips = 0
        var bytes = 0L
        var bikes = 0
        val whole = copy.inputStream().buffered().use { from ->
            eachEntry(from, TripCopy.Most()) { zip, entry ->
                goOn()
                if (entry.name == BOOK) {
                    val book = zip.readUpTo(MOST_BOOK)
                    File(folder, HERE).writeBytes(book)
                    bikes = BikeCopy.read(book).size
                } else {
                    bytes += zip.passUpTo(MOST_ENTRY)
                    if (TRIP.matches(entry.name)) trips++
                }
            }
        }
        if (!whole) fail(BackupProblem.BROKEN)
        return Found(trips, bikes, bytes)
    }

    /**
     * Adds what the copy in [folder] has. The trips come before the motorcycles that no trip is of: whose the trips of none are is told by the book as it was. [places]: where the motorcycle was left is kept on this phone.
     * Done again after REau ended in the middle, it adds only what is lacking.
     */
    fun bring(folder: File, places: Boolean, goOn: () -> Unit, done: (Int) -> Unit): TripsBack {
        val copy = File(folder, BackupNames.TRIPS).takeIf { it.isFile } ?: return TripsBack(0, 0, lacking = false)
        val back = TripCopy(store, goOn).read({ copy.inputStream().buffered() }, done = done)
        val theirs = File(folder, HERE).takeIf { it.isFile }?.let { BikeCopy.read(it.readBytes()) }.orEmpty()
        val ours = store.book?.let { book -> BikeReturn(book, theirs).let { bikes -> theirs.associate { it.number to bikes.local(it.number) } } }.orEmpty()
        if (places) File(folder, BackupNames.SPOTS).takeIf { it.isFile }?.useLines { lines -> lines.take(MOST_SPOTS).forEach { bringSpot(it, ours) } }
        return back
    }

    private fun bringSpot(line: String, ours: Map<Int, Int?>) {
        val theirs = TripParked.read("${line.substringAfter(' ')}\n")?.takeIf { it.atMs <= now() + AHEAD_MS } ?: return
        val file: TripParkedFile = when (val whose = line.substringBefore(' ')) {
            DASH -> store.parked
            POD -> store.parkedPod
            else -> whose.toIntOrNull()?.let { ours[it] }?.let(store.bikeSpots::of)
        } ?: return
        if (theirs.atMs > (file.read()?.atMs ?: Long.MIN_VALUE)) file.keep(theirs)
    }

    /** The copy closes what it writes to, and here more may come after it. */
    private class Unclosed(out: OutputStream) : FilterOutputStream(out) {
        override fun write(some: ByteArray, at: Int, size: Int) = out.write(some, at, size)
        override fun close() = flush()
    }

    companion object {
        private const val DASH = "dash"
        private const val POD = "pod"
        private const val BOOK = "reau/bikes"
        private const val HERE = "bikes.theirs"
        private val TRIP = Regex("""reau/\d{1,15}\.(trip|notimes)""")
        private const val MOST_SPOTS = 1_000
        private const val MOST_BOOK = 256 * 1024
        private const val MOST_ENTRY = 17L * 1024 * 1024
        private const val BUFFER = 16 * 1024

        /** A clock that is a little ahead is believed; a place from years ahead would never be taken for the older one. */
        private const val AHEAD_MS = 86_400_000L

        /** What a failure in reading a zip is for the rider. */
        fun problemOf(failure: Throwable): BackupProblem = when (failure) {
            is BackupFailure -> failure.problem
            is TripsTooMuch -> BackupProblem.TOO_MUCH
            else -> BackupProblem.BROKEN
        }

        /** Why some of the trips did not come. */
        fun problemOf(back: TripsBack): BackupProblem? = when (back.why.takeIf { back.lacking }) {
            null -> null
            TripsLack.ROOM -> BackupProblem.NO_ROOM
            TripsLack.LIMIT, TripsLack.SHORT -> BackupProblem.TOO_MUCH
            TripsLack.NEWER -> BackupProblem.NEWER
            TripsLack.BROKEN -> BackupProblem.BROKEN
        }

        private fun InputStream.readUpTo(most: Int): ByteArray = java.io.ByteArrayOutputStream().also { passUpTo(most.toLong(), it::write) }.toByteArray()

        /** Reads all that is left, which is to be no more than [most]; how much it was. */
        fun InputStream.passUpTo(most: Long, take: (ByteArray, Int, Int) -> Unit = { _, _, _ -> }): Long {
            val some = ByteArray(BUFFER)
            var had = 0L
            while (true) {
                val size = read(some)
                if (size < 0) return had
                had += size
                if (had > most) fail(BackupProblem.TOO_MUCH)
                take(some, 0, size)
            }
        }
    }
}
