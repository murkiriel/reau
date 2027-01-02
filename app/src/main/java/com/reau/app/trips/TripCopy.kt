package com.reau.app.trips

import com.reau.app.bikes.BikeBook
import com.reau.app.bikes.BikeCopy
import com.reau.app.bikes.BikeReturn
import com.reau.app.bikes.settle
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** The motorcycles of a copy that is read: its book, and of which each trip that has not come yet is. Their numbers are made this phone's ([BikeReturn]) as each trip is kept. */
internal class TripCopyBikes(private val store: TripStore, private val hold: (Int) -> Unit) {
    private var theirs: BikeReturn? = null

    /** Is to be done before the first trip of no motorcycle comes ([setApart]). */
    private var apart = false

    /** The motorcycle that was alone here before the copy, which has the trips of none too; and whether there was no second one. */
    private var alone: Int? = null
    private var single = false

    /** The trips that the copy says it has. */
    private var listed = emptySet<Long>()

    /** The trips that were here and of none when that was done: of them the copy is to say of which they are ([stays]). [given]: the ones said meanwhile to be of the one [alone]. */
    private val loose = HashSet<Long>()
    private val given = HashSet<Long>()

    /** Of which the copy says each trip here was, that was joined into another where it was made. */
    private val joined = HashMap<Long, Int?>()

    /** What the copy said of the ones here before that was done. */
    private val passed = HashMap<Long, TripLabel?>()

    /** How many of those wait: never more than the trips that are here, whatever the copy has. */
    val remembered: Int get() = passed.size
    private val waiting = HashMap<Long, Pair<TripLabel, Int>>()

    fun book(bytes: ByteArray) {
        // Only the first one: a second is not REau's.
        val book = store.book?.takeIf { theirs == null } ?: return
        theirs = BikeReturn(book, BikeCopy.read(bytes))
        apart = BikeCopy.isApart(bytes) && !book.apart
        val all = book.all()
        // Where they are apart already none is given to the one alone any more, and what a reading that was cut left unsaid is said now.
        alone = all.singleOrNull()?.number?.takeIf { !book.apart }
        // Only a marked copy says it: another one read meanwhile takes nothing from what is waited for.
        if (BikeCopy.isApart(bytes)) loose += book.owed
        single = all.size <= 1
        listed = if (apart) BikeCopy.trips(bytes) else emptySet()
    }

    /** Keeps the label of the trip [id] until it comes; [hold] is told how much more that takes than before, [each] beside its [bytes]. */
    fun wait(id: Long, bytes: ByteArray, each: Int) {
        val cost = bytes.size + each
        hold(cost - (waiting.put(id, TripLabel.read(bytes.decodeToString()) to cost)?.second ?: 0))
    }

    /**
     * The label that waited for the trip [id], and what it took. Its numbers are looked up here, while nobody holds the store. [seam]: what the trip was made of, by which the pieces of it that are here are known, also the
     * ones of none, of which no label says anything.
     */
    fun take(id: Long, seam: ByteArray?): Pair<TripLabel?, Int> {
        val (label, cost) = waiting.remove(id) ?: (null to 0)
        (listOfNotNull(label?.bike) + label?.pieces?.values.orEmpty().filterNotNull()).forEach { theirs?.ready(it) }
        val pieces = seam?.let(TripSeam::of)?.pieces.orEmpty().filter { it.id != id && store.fileOf(it.id).isFile }
        for (piece in pieces) joined[piece.id] = label?.of(piece.id)
        return label to cost
    }

    /** With nothing said, what was said of a part of it that began with it goes, if only the sum gave it ([given]). */
    fun keep(id: Long, label: TripLabel?): Boolean = if (label == null) id !in given || store.bikes.erase(id) else store.bikes.write(id, label)

    /**
     * [label] with this phone's numbers; when the copy says nothing that is known here, what the [parts] that the trip replaces had, but for one that only the sum gave a motorcycle ([given]): the copy says that it is of none.
     */
    fun ofWhole(label: TripLabel?, parts: List<Long>): TripLabel? =
        ours(label) ?: parts.filter { it !in given }.firstNotNullOfOrNull { store.bikes.label(it).takeIf { had -> had.bike != null } }

    /**
     * A trip with this [label] is about to come: false when it would count as of a motorcycle that it is not of. In the copy the trips of none are of one that was deleted, and are not of the one left alone: so it is here from
     * then on, and the ones that the motorcycle alone here had as its own until now are said to be its, so that it loses none. Not the ones that are in the copy, of which the copy says ([stays]). Done again it changes nothing.
     */
    fun setApart(label: TripLabel?): Boolean {
        if (!apart || label?.bike != null) return true
        val book = store.book ?: return true
        val its = if (book.apart) emptyList() else store.ownIds().filter { isLoose(it, book) }
        val own = if (alone == null) emptyList() else its.filter { it !in listed }
        if (alone?.let { store.assign(own, it) } == false) return false
        // Kept before they are apart: a reading cut from then on does not lose which ones the copy is to say.
        if (single) book.owed += its.filter { it in listed }
        book.apart = true
        apart = !book.apart
        // Added to what a time before that failed left.
        if (single) loose += its
        given += own
        return !apart && passed.map { (id, said) -> stays(id, said) }.all { it }.also { passed.clear() }
    }

    /**
     * The trip [id] of the copy, which says [label] of it, was here already. One that was of none until the trips of none were set apart is of the motorcycle that the copy says, or of none, as where the copy was made: it
     * may have come from a copy of before, which did not say. One that the copy has as [received] from someone else says nothing of it. False when that could not be written.
     */
    fun stays(id: Long, label: TripLabel?, received: Boolean = false): Boolean {
        val book = store.book?.takeIf { !received } ?: return true
        if (apart) {
            if (store.fileOf(id).isFile && isLoose(id, book)) passed[id] = label
            return true
        }
        // Not one that the rider gave to another meanwhile, or erased.
        if (!loose.remove(id)) return true
        val its = store.fileOf(id).isFile && (isLoose(id, book) || store.bikes.of(id) == alone)
        val written = !its || store.bikes.write(id, ours(label) ?: TripLabel(null))
        // The copy was heard on it, whether or not that changed anything.
        if (written && theirs != null) book.settle(listOf(id))
        return written
    }

    /** After the copy was read, whole or not: a trip here that the copy has only inside a joined one is of the motorcycle that its piece there says ([stays]). */
    fun ofJoined(): Boolean = synchronized(store) { joined.map { (id, its) -> stays(id, TripLabel(its)) }.all { it } }

    private fun isLoose(id: Long, book: BikeBook) = store.bikes.of(id).let { it == null || !book.has(it) }

    private fun ours(label: TripLabel?): TripLabel? {
        val book = theirs ?: return null
        return label?.mapped(book::local)?.takeIf { it.bytes() != null }
    }
}

/** More than REau reads of one file. */
internal class TripsTooMuch : IllegalStateException()

/** Why something of a copy did not come, the one to be said first. */
internal enum class TripsLack { ROOM, LIMIT, NEWER, SHORT, BROKEN }

private fun lackOf(failure: Throwable): TripsLack = if (failure is TripsTooMuch) TripsLack.LIMIT else TripsLack.BROKEN

/**
 * What came of a copy ([TripCopy.read]): how many trips are here because of it, how many of its trips were here already, whether some of it could not be read, or kept, and [why], and whether points of it had no
 * time.
 */
internal class TripsBack(val added: Int, val had: Int, val lacking: Boolean, val untimed: Boolean = false, val why: TripsLack = TripsLack.BROKEN)

/** The places marked, as their file has them, in an entry [name] of this zip; no entry with none. */
private fun ZipOutputStream.writePlaces(name: String, places: List<TripPlaceMark>) {
    if (places.isEmpty()) return
    putNextEntry(ZipEntry(name))
    write(places.joinToString("") { "${it.line()}\n" }.toByteArray())
}

/** The book of the motorcycles, as a copy has it ([BikeCopy]), in an entry [name] of this zip. */
private fun ZipOutputStream.writeBikes(name: String, store: TripStore, trips: List<TripEntry>, goOn: () -> Unit) {
    val book = store.book ?: return
    putNextEntry(ZipEntry(name))
    // A received one is of no motorcycle in the copy, which says nothing of the same trip recorded elsewhere.
    val own = trips.filterNot { it.received }.map { it.id }
    // And the ones that a joined one was made of, after them all: a phone that has those from a copy of before waits for the copy to say of which they are too.
    val pieces = if (book.apart) own.flatMap { id -> store.seams.read(id)?.pieces.orEmpty().map { it.id } } else emptyList()
    write(BikeCopy.write(book, (own + pieces).distinct(), goOn))
}

/** What of [bytes], from a copy, reads as places marked, of no more than [TripMarksFile.MOST_LINES] lines; [over] is told when there are more. */
private fun marksIn(bytes: ByteArray, over: () -> Unit): List<TripPlaceMark> {
    val lines = bytes.decodeToString().lineSequence().filter { it.isNotEmpty() }.take(TripMarksFile.MOST_LINES + 1).toList()
    if (lines.size > TripMarksFile.MOST_LINES) over()
    return lines.take(TripMarksFile.MOST_LINES).mapNotNull(TripPlaceMark::read)
}

/** Keeps what the trip [id] of [store] was made of; false when it could not. One that was erased as soon as it came is given nothing. */
private fun keepSeam(store: TripStore, id: Long, bytes: ByteArray): Boolean = synchronized(store) { !store.fileOf(id).isFile || store.seams.write(id, bytes) }

/** Keeps the waypoints of the trip [id]; as [keepSeam]. */
private fun keepPins(store: TripStore, id: Long, pins: List<TripPin>): Boolean = synchronized(store) { !store.fileOf(id).isFile || store.pins.write(id, pins) }

/**
 * All the trips of [store] in one file for the rider to keep, and back from it, since a new phone and an REau installed again have none: a zip with a GPX file of each trip, whole, that maps and other apps read, and in
 * the folder `reau` REau's own part, the file of each trip and beside it those of its name, note and hidden places, as they are here. That part is what brings the trips back, exactly; the zips of before have it
 * alone, and a zip or a file of GPX alone, also of another app, is read as well ([TripGpxReader]). What is brought back may be anybody's file: of it only what reads as a trip is kept, in a file named here and with its
 * numbers worked out from its points. No trip recorded here is touched; one that came from a GPX file, which may be a part of the ride, gives its place to the whole one of a copy ([TripPartials]). [goOn] is called
 * before each trip, and throws when there is no room for more, or when nobody waits for it.
 */
internal class TripCopy(private val store: TripStore, private val goOn: () -> Unit = {}) {
    /**
     * Writes all the trips to [out], and is done with it; how many they are. It may take minutes, and once the rider joins or separates any of them it fails: a part would be in it twice, or not at all.
     * Without [gpx] it has REau's own part alone, which is all that brings them back: the backup of the whole app is not read by other apps.
     */
    fun write(out: OutputStream, together: String = ALL_TRIPS, gpx: Boolean = true, done: (Int) -> Unit = {}): Int {
        val (edits, trips) = synchronized(store) { store.edits to store.entries() }
        val names = TripFileNames()
        val toShow = store.takeIf { gpx }
        fun whole(trip: TripEntry) = toShow?.read(trip.id)?.let { TripSent.of(trip, it, TripHiding(emptyList(), 0), pinned = store.pins.of(trip.id)) }
        val several = trips.asSequence().mapNotNull(::whole).take(2).count() > 1
        fun gone(times: Int) = done(if (several) times / 2 else times)
        ZipOutputStream(out).use { zip ->
            // First, so that a copy that ends in the middle has them. An REau of before passes over it: its name is no trip's.
            zip.writePlaces("$OWN${TripMarksFile.NAME}", store.marks.all())
            // And the motorcycles, before the trips that are of them. An REau of before passes over both, by their names.
            zip.writeBikes("$OWN$BIKES", store, trips, goOn)
            for ((at, trip) in trips.withIndex()) {
                goOn()
                // Before its trip, so that a copy that ends in the middle has no trip whose name is lacking.
                for ((extension, content) in beside(trip)) {
                    zip.putNextEntry(ZipEntry("$OWN${trip.id}$extension"))
                    zip.write(content)
                }
                // One with no times goes under another name: an REau of before the mark would take it for one with hours, and show them.
                zip.putNextEntry(ZipEntry("$OWN${trip.id}${if (trip.untimed) BARE else TRIP}"))
                store.fileOf(trip.id).inputStream().use { it.copyTo(zip) }
                val sent = whole(trip)
                if (sent != null) {
                    zip.putNextEntry(ZipEntry(names.of(sent.called, sent.startMs, sent.startOffsetMin, !sent.untimed)))
                    zip.writeGpx(sent, trip.id)
                }
                gone(at + 1)
            }
            // Last, after what brings the trips back: a copy that ends in the middle of it lacks no trip.
            if (several) {
                val oldest = trips.asReversed().asSequence().mapIndexedNotNull { at, trip ->
                    goOn()
                    whole(trip)?.let { it to trip.id }.also { gone(trips.size + at + 1) }
                }
                // The waypoints go before every track: the trips that have any are gone through once for them first.
                val pinned = trips.asReversed().filter { store.pins.of(it.id).isNotEmpty() }.flatMap { whole(it)?.pins.orEmpty() }
                zip.writeTogether(together, oldest, pins = pinned)
            }
        }
        check(store.edits == edits)
        return trips.size
    }

    /** What the copy has of [trip] besides its file, each by the end of its name; what is brought back of each is in [takeOwn]. */
    private fun beside(trip: TripEntry): List<Pair<String, ByteArray>> = buildList {
        if (!trip.note.isEmpty) add(NOTE to trip.note.content().toByteArray())
        val hidden = store.cuts.of(trip.id)
        if (hidden.isNotEmpty()) add(TripCuts.EXTENSION to hidden.joinToString("\n") { it.line() }.toByteArray())
        TripPins.content(store.pins.of(trip.id))?.let { add(TripPins.EXTENSION to it) }
        store.partials.of(trip.id)?.let { add(TripPartials.EXTENSION to it.content().toByteArray()) }
        for (mark in store.origins.of(trip.id)) add(mark to ByteArray(0))
        store.bikes.label(trip.id).bytes()?.let { add(TripBikes.EXTENSION to it) }
        // What it was made of, so that it can still be separated where the copy goes.
        store.seams.fileOf(trip.id).takeIf { it.isFile }?.let { add(TripSeams.EXTENSION to it.readBytes()) }
    }

    /**
     * The most that is read of a copy, or a small file could keep REau at it for hours, or take all its memory: so many [files], so many [bytes] once out of the zip, of which past the first [free] no more than
     * [ratio] for each byte of the zip, and no more names and notes [waiting] for their trips than these characters. Ten years of riding twelve hours a day are about 160,000 files and 36 GB, most of it the GPX
     * text, twice over (a file of each trip and one of all), which unpacks to some eight times what it takes in the zip; no more than one name and note is waiting.
     */
    class Most(val files: Int = 500_000, val bytes: Long = 96L shl 30, val waiting: Int = 16 shl 20, val free: Long = 1L shl 30, val ratio: Int = 64)

    /**
     * Keeps the trips of the file that [open] opens that are not here yet, with their names and notes. It may take minutes, and what the rider does to the trips meanwhile stands: one that is erased, or joined to
     * another, does not come back, and once all of them are erased nothing more comes. The file is opened again for the GPX files of a zip with no part of REau's own, and to tell a zip from a GPX file.
     */
    fun read(open: () -> InputStream, most: Most = Most(), done: (Int) -> Unit = {}): TripsBack {
        val got = Bringing(most.waiting, done)
        store.restoring.incrementAndGet()
        try {
            runCatching {
                if (!isZip(open)) {
                    open().use { got.gpx(it) }
                } else if (!ownPart(open, most, got)) {
                    gpxParts(open, most, got)
                }
            }.onFailure { got.lack(lackOf(it)) }
        } finally {
            // What fails here is said, and does not leave the reading counted as under way.
            runCatching { check(got.bikes.ofJoined()) }.onFailure { got.lack(TripsLack.ROOM) }
            store.restoring.decrementAndGet()
        }
        return TripsBack(got.added.size, got.had, got.why != null, got.untimed, got.why ?: TripsLack.BROKEN)
    }

    /** Takes in REau's own part of the zip; false when it has none of a trip. */
    private fun ownPart(open: () -> InputStream, most: Most, got: Bringing): Boolean {
        var any = false
        var places: List<TripPlaceMark>? = null
        val emptied = store.emptied
        try {
            val whole = open().use { from ->
                eachEntry(from, most) { zip, entry ->
                    got.next()
                    // REau's own file of the marks alone, and once: one of that name elsewhere, or a second one, is not read.
                    if (entry.name == "$OWN${TripMarksFile.NAME}") {
                        if (places == null) {
                            places = runCatching { marksIn(zip.all(TripMarksFile.MOST_BYTES)) { got.lack(TripsLack.LIMIT) } }
                                .onFailure { got.lack(TripsLack.LIMIT) }.getOrDefault(emptyList()).also { got.places = it }
                        }
                        return@eachEntry
                    }
                    if (entry.name == "$OWN$BIKES") {
                        got.bikes.book(zip.all(MOST_BOOK))
                        return@eachEntry
                    }
                    val name = entry.name.substringAfterLast('/')
                    val id = name.substringBefore('.').toLongOrNull()?.takeIf { it in STARTS } ?: return@eachEntry
                    if (name == "$id$TRIP" || name == "$id$BARE") any = true
                    takeOwn(zip, id, name.removePrefix("$id"), got)
                }
            }
            if (!whole) got.lack(TripsLack.BROKEN)
        } finally {
            // After the trips that they are of, also when the reading ends in an error, with the copy cut or no room: those that came have their marks. With all of them erased meanwhile, nothing more comes. What
            // fails here does not take the place of that error.
            runCatching {
                synchronized(store) {
                    val lack = places?.takeIf { it.isNotEmpty() && store.emptied == emptied }?.let { store.bringMarks(it) } ?: return@synchronized
                    got.lack(lack)
                    // A short one that came for its places and did not get them would be here out of the list: the copy still has it.
                    if (got.added.removeAll { store.eraseLeftover(it, System.currentTimeMillis(), ownRestores = 1) }) got.lack(TripsLack.SHORT)
                }
            }.onFailure { why -> got.lack(lackOf(why)) }
        }
        return any
    }

    private fun takeOwn(zip: ZipInputStream, id: Long, extension: String, got: Bringing) {
        fun note() = TripNote.read(zip.all(TripNote.BYTES_KEPT).decodeToString())
        when (extension) {
            NOTE -> got.take(id, note())
            TripPartials.EXTENSION -> got.take(id, note(), came = true)
            TripBikes.EXTENSION -> got.bikes.wait(id, zip.all(MOST_BOOK), EACH)
            TripCuts.EXTENSION -> got.hide(id, TripCut.read(zip.all(TripNote.BYTES_KEPT).decodeToString()))
            TripSeams.EXTENSION -> got.seam = id to zip.all(MOST_SEAM)
            TripPins.EXTENSION -> got.pins = id to TripPins.read(zip.all(TripPins.MOST_BYTES))
            TripOrigins.RECEIVED, TripOrigins.UNTIMED -> got.origin(id, extension)
            BARE -> {
                got.origin(id, TripOrigins.UNTIMED)
                got.take(id) { zip.all(MOST_TRIP) }
            }
            TRIP -> got.take(id) { zip.all(MOST_TRIP) }
        }
    }

    /**
     * Takes in the GPX files of a zip; one that cannot be read does not stop the others. The file of all the trips together is passed over where the others brought theirs, and read when it is all there is. What a Mac
     * puts in a zip beside each file is no file of trips.
     */
    private fun gpxParts(open: () -> InputStream, most: Most, got: Bringing) {
        if (gpxPass(open, most, got, passTogether = true) && got.added.size + got.had == 0) gpxPass(open, most, got, passTogether = false)
    }

    /** One reading of the GPX files of the zip; true when a file of all the trips was passed over. */
    private fun gpxPass(open: () -> InputStream, most: Most, got: Bringing, passTogether: Boolean): Boolean {
        var passed = false
        val whole = open().use { from ->
            eachEntry(from, most) { zip, entry ->
                got.next()
                val name = entry.name
                val aside = name.startsWith("__MACOSX/") || name.substringAfterLast('/').startsWith("._")
                if (entry.isDirectory || aside || !name.endsWith(".gpx", ignoreCase = true)) return@eachEntry
                runCatching { if (got.gpx(zip, passTogether)) passed = true }.onFailure {
                    // With all the trips erased, or no room, nothing more is taken; nor past the most that is read, which [eachEntry] looks at.
                    got.next()
                    got.lack(lackOf(it))
                }
            }
        }
        if (!whole) got.lack(TripsLack.BROKEN)
        return passed
    }

    /** What came of the copy until now. */
    private inner class Bringing(private val mostWaiting: Int, private val done: (Int) -> Unit) {
        private val emptied = store.emptied

        /** Of which motorcycle each trip of the copy is. */
        val bikes = TripCopyBikes(store) {
            waiting += it
            if (waiting > mostWaiting) throw TripsTooMuch()
        }

        /** The trips that were here before it. */
        private val here = store.ids().toHashSet()
        val added = HashSet<Long>()
        var had = 0
            private set
        /** Why something did not come; null while all of it did. */
        var why: TripsLack? = null
            private set
        var untimed = false
            private set

        /** When the rider's trips that are here began and ended, to tell a track of one of them: read at the first track there is. */
        private var spans: ArrayList<LongRange>? = null

        fun lack(of: TripsLack) {
            why = minOf(why ?: of, of)
        }

        /** Before each entry: what says that there is no room for more, or that nobody waits, ends the reading. */
        fun next() {
            runCatching(goOn).onFailure {
                lack(TripsLack.ROOM)
                throw it
            }
        }

        /** Takes in the tracks of the GPX file [from]; it throws when it is not one. True when it was passed over, being of all the trips and [passTogether]. */
        fun gpx(from: InputStream, passTogether: Boolean = false): Boolean {
            // The parser closes what it reads, and the zip goes on after this file.
            val kept = object : FilterInputStream(from) {
                override fun close() = Unit
            }
            val read = TripGpxReader(store.offsetMin) { track(it) }.read(kept, passTogether)
            untimed = untimed || read.untimed
            if (read.lacking) lack(TripsLack.LIMIT)
            return read.passed
        }

        /** A track is a trip that is here when it began with one, or when more than half of it is in the time of one: a shared file has no more of a trip than what may be seen of it. */
        private fun track(track: TripGpxTrack) {
            next()
            val id = track.startMs.takeIf { it in STARTS } ?: return lack(TripsLack.BROKEN)
            val bytes = ByteArray(TripFormat.HEADER_BYTES) + track.records
            val reading = readingIn(id, bytes, keepPoints = true)
            val span = id..id + reading.sum.totals.totalMs
            if (id in here || id in added || isThere(span)) {
                had++
                done(added.size + had)
                return
            }
            val note = TripNote.of(TripNote.cut(track.name, TripNote.NAME_MOST), "").takeUnless { it.isEmpty }
            val before = added.size
            val parts = partsOf(id, reading, span.last, marked) { store.read(it) }
            put(Arrived(id, note, emptyList(), note ?: TripNote(), emptySet(), bike = null), bytes, parts)
            if (added.size > before) spans?.add(span)
            done(added.size + had)
        }

        /** The notes whose trips have not come yet, and, of those that came from a GPX file, the ones they came with; [waiting] is what all of it takes. */
        private val early = HashMap<Long, TripNote>()
        private val cameWith = HashMap<Long, TripNote>()
        private var waiting = 0

        /** What was hidden of the trips that have not come yet. */
        private val hidden = HashMap<Long, List<TripCut>>()

        /** The marks of where they came from of the trips that have not come yet. */
        private val origins = HashMap<Long, Set<String>>()

        fun origin(id: Long, mark: String) {
            val had = origins[id].orEmpty()
            if (id in added || mark in had) return
            waiting += EACH
            if (waiting > mostWaiting) throw TripsTooMuch()
            origins[id] = had + mark
        }

        /** The places marked that the copy has, which come before the trips: one too short is taken with a place marked on it ([isKept]). */
        var places: List<TripPlaceMark> = emptyList()

        /** What the trip that comes next was made of. Only one waits, so it takes no more room however many the copy has. */
        var seam: Pair<Long, ByteArray>? = null

        /** And the waypoints of it: one waits too. */
        var pins: Pair<Long, List<TripPin>>? = null

        /** Of a trip that was here, what is hidden is this phone's own, save when the whole trip of the copy takes its place. */
        fun hide(id: Long, cuts: List<TripCut>) {
            if (id in added) {
                if (!store.cuts.add(id, cuts)) lack(TripsLack.ROOM)
            } else if (id !in here || store.partials.of(id) != null) {
                waiting += cuts.size * EACH - (hidden.put(id, cuts)?.size ?: 0) * EACH
                if (waiting > mostWaiting) throw TripsTooMuch()
            }
        }

        /** [came]: the note that the trip came with from a GPX file. */
        fun take(id: Long, note: TripNote, came: Boolean = false) {
            val waits = id !in added && note.fits
            if (came) {
                if (waits) wait(cameWith, id, note)
            } else if (waits) {
                wait(early, id, note)
            } else if (!store.notes.write(id, note)) {
                lack(TripsLack.ROOM)
            }
        }

        private fun wait(at: HashMap<Long, TripNote>, id: Long, note: TripNote) {
            waiting += sizeOf(note) - sizeOf(at.put(id, note))
            if (waiting > mostWaiting) throw TripsTooMuch()
        }

        /** The trips here that came from a GPX file, read once. */
        private val marked by lazy { here.filter { store.partials.of(it) != null }.mapNotNull(store::entry).toMutableList() }

        /** Whether a trip that is here has more than half of [span] in its time. */
        private val isThere = { span: LongRange ->
            // One received from others is no ride of the rider's: a ride at the same hours is not taken for it.
            val all = spans ?: store.entries().filterNot { it.received }.mapTo(ArrayList()) { it.id..it.endMs }.also { spans = it }
            all.any { minOf(it.last, span.last) - maxOf(it.first, span.first) > (span.last - span.first) / 2 }
        }

        fun take(id: Long, bytes: () -> ByteArray) {
            val (bike, took) = bikes.take(id, seam?.takeIf { it.first == id }?.second)
            val arrived = Arrived(id, early.remove(id), hidden.remove(id).orEmpty(), cameWith.remove(id), origins.remove(id).orEmpty(), bike)
            waiting -= took
            val came = arrived.came
            // It was here already, and nothing of it is taken in but its motorcycle ([TripCopyBikes.stays]).
            fun stays() {
                had++
                if (!synchronized(store) { bikes.stays(id, bike, TripOrigins.RECEIVED in arrived.marks) }) lack(TripsLack.ROOM)
            }
            waiting -= sizeOf(arrived.note) + sizeOf(came) + arrived.cuts.size * EACH + arrived.marks.size * EACH
            when {
                id in added -> Unit
                // One recorded here stays. A part of a ride takes the place of nothing: further down it is found to be here.
                id in here && store.partials.of(id) == null -> stays()
                else -> {
                    val whole = bytes()
                    val reading = readingIn(id, whole, keepPoints = true)
                    val endMs = reading.entry(store.offsetMin).endMs
                    if (arrived.marks.isNotEmpty()) {
                        // Received from others: it takes the place of no part of a ride, and no ride of the rider's stands for it.
                        put(arrived, whole)
                    } else if (came != null && isThere(id..endMs)) {
                        stays()
                    } else {
                        put(arrived, whole, partsOf(id, reading, endMs, marked) { store.read(it) })
                    }
                }
            }
            val made = seam?.takeIf { it.first == id && id in added }?.second
            seam = null
            if (made != null && !keepSeam(store, id, made)) lack(TripsLack.ROOM)
            val pinned = pins?.takeIf { it.first == id && id in added }?.second
            pins = null
            if (pinned != null && !keepPins(store, id, pinned)) lack(TripsLack.ROOM)
            done(added.size + had)
        }

        /**
         * Holding the store for this one trip alone, and not while the copy is read: an erasing never has to wait for long. The trip takes the place of the [parts] of it that are here, with what is hidden of
         * them and what the rider wrote on them.
         */
        private fun put(arrived: Arrived, bytes: ByteArray, parts: List<Long> = emptyList()) = synchronized(store) {
            val id = arrived.id
            val came = arrived.came
            check(store.emptied == emptied)
            val there = store.fileOf(id).exists()
            // Another copy read at the same time brought it.
            if (there && id !in parts) {
                had++
                return@synchronized
            }
            val hiding = arrived.cuts + parts.flatMap(store.cuts::of)
            // One that the copy says nothing of keeps the motorcycle that the parts it replaces had.
            val received = TripOrigins.RECEIVED in arrived.marks
            val told = received || bikes.setApart(bikes.ofWhole(arrived.bike, parts))
            val label = bikes.ofWhole(arrived.bike, parts)
            val written = store.partials.merged(arrived.note, parts, store.notes)
            // What is hidden comes first: a trip is never here without it.
            val kept = told && store.keepBeside(id, hiding, came, arrived.marks) && bikes.keep(id, label)
            val why = if (kept) keep(id, bytes, written, if (received) emptyList() else places) else TripsLack.ROOM
            if (why == null) {
                added += id
                if (parts.isNotEmpty()) marked.removeAll { it.id in parts }
                // A whole trip has no mark: neither that of a part that it replaces, nor one left with no trip by REau ended before it wrote it.
                if (came == null) store.partials.erase(id)
                for (part in parts) if (part != id) store.erase(part)
            } else {
                if (!there) {
                    store.cuts.erase(id)
                    store.partials.erase(id)
                    store.origins.erase(id)
                    store.bikes.erase(id)
                }
                lack(why)
            }
        }
    }

    /** A trip of the file: what came before it, and, when it came from a GPX file, the note it came with there. */
    private class Arrived(val id: Long, val note: TripNote?, val cuts: List<TripCut>, val came: TripNote?, val marks: Set<String>, val bike: TripLabel?)

    private fun sizeOf(note: TripNote?) = if (note == null) 0 else note.content().length + EACH

    /** Keeps the trip whose file has these [bytes], with its [note]; null when it did, else why not. [places] are those that may have been marked on it. */
    private fun keep(id: Long, bytes: ByteArray, note: TripNote?, places: List<TripPlaceMark>): TripsLack? {
        val records = (bytes.size - TripFormat.HEADER_BYTES) / TripFormat.RECORD_BYTES
        val trip = if (records > 0 && !TripFormat.isNewer(bytes)) readingIn(id, bytes).entry(store.offsetMin) else null
        return when {
            TripFormat.isNewer(bytes) -> TripsLack.NEWER
            trip == null -> TripsLack.BROKEN
            trip.totals.meters < TripRules.LEAST_TRIP_M && places.none { it.atMs in id..trip.endMs + TripRules.PAUSE_MS } -> TripsLack.SHORT
            put(trip, bytes, records * TripFormat.RECORD_BYTES, note) -> null
            else -> TripsLack.ROOM
        }
    }

    /**
     * Writes the [trip], with the first [covered] bytes of the records in [bytes], and before it its [note]: REau may be ended between the two, and a note with no trip goes ([TripNotes]), while a trip that is here is given
     * its name by no other copy.
     */
    private fun put(trip: TripEntry, bytes: ByteArray, covered: Int, note: TripNote?): Boolean {
        val file = store.fileOf(trip.id)
        file.parentFile?.mkdirs()
        val done = (note == null || store.notes.write(trip.id, note, ahead = true)) && file.writeWhole {
            it.write(TripFormat.header(TripHeader(trip.startOffsetMin, trip.endOffsetMin, trip.totals, covered)))
            it.write(bytes, TripFormat.HEADER_BYTES, covered)
        }
        if (!done && !file.exists()) store.notes.erase(trip.id)
        return done
    }

    companion object {
        /** The folder of REau's own part in the zip. */
        private const val OWN = "reau/"
        private const val TRIP = ".trip"
        private const val NOTE = ".note"

        /** The book of the motorcycles, as the copy has it ([BikeCopy]), and the most that is read of it or of the motorcycle of one trip. */
        private const val BIKES = "bikes"
        private const val MOST_BOOK = 256 * 1024

        /** The file of a trip with no times, in the copy. */
        private const val BARE = ".notimes"

        /** From 1970 to the year 9999, in milliseconds: what can be shown as the start of a trip. */
        val STARTS = 1..253_402_300_799_999

        /** The longest trip there may be ([TripRules.LONGEST_MS]) is of twelve megabytes. */
        private const val MOST_TRIP = 16 * 1024 * 1024

        /** What a trip was made of is as long as it, and a little more. */
        private const val MOST_SEAM = MOST_TRIP + 1024 * 1024

        /** What a note takes in memory besides its characters, in characters. */
        private const val EACH = 100
        private const val BUFFER = 16 * 1024

        /** The name for the file of a copy made on [day], "2026-12-28". */
        fun fileName(day: String): String = "REau_trips_$day.zip"

        /** All that is left of this, if it is no more than [most] bytes; what is more is of no copy, and ends the reading. */
        private fun InputStream.all(most: Int): ByteArray {
            val all = ByteArrayOutputStream()
            val some = ByteArray(BUFFER)
            while (true) {
                val size = read(some)
                if (size < 0) return all.toByteArray()
                all.write(some, 0, size)
                check(all.size() <= most)
            }
        }
    }
}

/** What is written beside a trip that comes, before it: what is hidden of it, that it is a part, and where it came from. False when some did not go. */
private fun TripStore.keepBeside(id: Long, hiding: List<TripCut>, came: TripNote?, marks: Set<String>): Boolean =
    cuts.add(id, hiding, ahead = true) && (came == null || partials.mark(id, came)) && marks.all { origins.mark(id, it) }
