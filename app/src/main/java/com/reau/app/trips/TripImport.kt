@file:Suppress("MatchingDeclarationName")

package com.reau.app.trips

/** What came of taking in trips of a file that was opened: how many are here now, how many were here already, and how many could not be written. */
internal class TripTaken(val added: Int, val had: Int, val failed: Int)

/**
 * Keeps the [offers] that the rider chose, each marked as received from others ([TripOrigins]) before its file is there: REau ended in between leaves a mark of no trip, and never a trip with no mark. One that was
 * taken in before is not taken in twice. A timed one is named a millisecond after it began, so that a copy that has the rider's own ride of that moment still brings it back.
 */
internal fun TripStore.takeIn(offers: List<TripOffer>): TripTaken = synchronized(this) {
    // With a change left to be done, what is written now could be undone by it.
    if (!journal.finish()) return@synchronized TripTaken(0, 0, offers.size)
    var added = 0
    var had = 0
    for (offer in offers) {
        val there = takenAs(offer)
        when {
            there != null -> {
                had++
                // Taken in before the waypoints of a file were kept, it gets them now.
                if (pins.of(there).isEmpty()) pins.write(there, offer.pins)
            }
            keepOffer(offer) -> added++
        }
    }
    TripTaken(added, had, offers.size - added - had)
}

/**
 * The received trip that has the very same places, the first record aside, which has the phone's clock; null when none has. Its speeds are not looked at: one taken in before they were read has none.
 */
private fun TripStore.takenAs(offer: TripOffer): Long? {
    val length = (TripFormat.HEADER_BYTES + offer.records.size).toLong()
    fun same(bytes: ByteArray) = (TripFormat.RECORD_BYTES until offer.records.size).all {
        TripFormat.isSpeed(it) || bytes[TripFormat.HEADER_BYTES + it] == offer.records[it]
    }
    return ids().filter(origins::isReceived).firstOrNull { fileOf(it).length() == length && runCatching { same(fileOf(it).readBytes()) }.getOrDefault(false) }
}

private fun TripStore.keepOffer(offer: TripOffer): Boolean {
    var id = offer.entry.id + if (offer.entry.untimed) 0 else 1
    while (fileOf(id).exists()) id++
    val note = offer.entry.note
    val marks = if (offer.entry.untimed) TripOrigins.MARKS else listOf(TripOrigins.RECEIVED)
    val header = TripHeader(offer.entry.startOffsetMin, offer.entry.endOffsetMin, offer.entry.totals, offer.records.size)
    fileOf(id).parentFile?.mkdirs()
    // A trip of someone else is of no motorcycle of the rider's.
    bikes.erase(id)
    val beside = marks.all { origins.mark(id, it) } && (note.isEmpty || notes.write(id, note, ahead = true)) && pins.write(id, offer.pins)
    val done = beside && fileOf(id).writeWhole {
        it.write(TripFormat.header(header))
        it.write(offer.records)
    }
    if (!done) {
        origins.erase(id)
        notes.erase(id)
        pins.erase(id)
    }
    return done
}
