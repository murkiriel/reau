package com.reau.app.trips

/** Where the points of a trip go: a file ([TripStore]), or the list of a test. */
internal interface TripBook {
    /** A new trip starts at [atMs] (the clock of [TripFix.atMs]); the one before it, if any, is over. */
    fun begin(atMs: Long)

    fun add(mark: TripMark)
}

/**
 * Where a trip begins and ends. It begins at the first movement once the dash or the Pod has connected in this Ligar ([connected]): only then it is a ride with this bike. Movement from before that is
 * kept for a while in the memory alone, and if the panel connects the trip begins where the bike left from. It ends at the last movement: a pause of up to [TripRules.PAUSE_MS] is part of it, whatever
 * happened meanwhile (the panel lost, Desligar and Ligar, the app ended by the phone), and after a longer one the next movement begins another trip. Not thread safe, like [TripMotion].
 *
 * A panel that goes ([gone]) does not end it, since the link alone may have fallen: what moves is still the bike, until it has stood for [TripRules.ALONE_MS] with no panel. What moves from then on may be the
 * rider in something else, and waits in the memory as before the first connection.
 */
internal class TripBoundary(private val book: TripBook) {
    /** Whether what moves is written: it is known to be this bike. */
    var open = false
        private set

    /** What moved while not [open], the last [TripRules.EARLY_MS] of it. */
    private val early = ArrayDeque<TripMark>()

    /** When the phone was last known to be with the bike: the panel said so, or it moved on with no long stop since. Null before the panel has connected. */
    private var bikeMs: Long? = null

    /** When the trip that is on, or that a short pause may still continue, started and was last added to. */
    private var startMs = 0L
    private var lastMs: Long? = null

    /** The trip of an earlier Ligar, or of the app before the phone ended it, that the [book] will go on writing if the bike moves in time. */
    fun resume(startMs: Long, lastMs: Long) {
        this.startMs = startMs
        this.lastMs = lastMs
    }

    /** Whether what moves at [nowMs] is of another trip than the last. */
    fun isOver(nowMs: Long): Boolean = lastMs?.let { nowMs - it > TripRules.PAUSE_MS } ?: true

    /**
     * Whether the last trip may still be added to at [nowMs]: a movement is told of up to [TripRules.CREPT_MS] after it began, and what waits in the memory may yet turn out to be the bike.
     */
    fun mayGoOn(nowMs: Long): Boolean {
        val soonest = minOf(nowMs - TripRules.CREPT_MS, early.firstOrNull()?.fix?.atMs ?: nowMs)
        return lastMs?.let { soonest - it <= TripRules.PAUSE_MS } ?: false
    }

    /** The trip was erased: the next movement begins another. */
    fun forget() {
        lastMs = null
        early.clear()
    }

    /** What moves from now on is another motorcycle: it begins a trip of its own. What waits in the memory stays. */
    fun another() {
        lastMs = null
    }

    /**
     * At [nowMs] the panel is connected, or is a Pod on its clock, which ended its link by itself and says nothing of the bike. What waited in the memory goes to the trip; but not what waited for a panel that was [gone],
     * unless it went on until just now: a bike that left before its panel was back did, and whatever the rider took with the bike parked was over long before.
     */
    fun connected(nowMs: Long) {
        if (!open && (bikeMs == null || early.any { nowMs - it.fix.atMs <= TripRules.BACK_MS })) early.forEach(::write)
        early.clear()
        open = true
        bikeMs = nowMs
    }

    /** At [nowMs] the panel that was connected is not. */
    fun gone(nowMs: Long) {
        open = open && nowMs - (bikeMs ?: nowMs) <= TripRules.ALONE_MS
    }

    fun take(marks: List<TripMark>) {
        if (open) return marks.forEach(::write)
        early += marks
        val newest = early.lastOrNull()?.fix?.atMs ?: return
        while (newest - early.first().fix.atMs > TripRules.EARLY_MS) early.removeFirst()
    }

    private fun write(mark: TripMark) {
        val at = mark.fix.atMs
        val continues = lastMs?.let { at - it <= TripRules.PAUSE_MS && at - startMs <= TripRules.LONGEST_MS } ?: false
        if (!continues) {
            // Nothing moved since the last trip was over, so there is nothing to stop.
            if (mark.kind == TripKind.STOP) return
            startMs = at
            book.begin(at)
        }
        lastMs = at
        bikeMs = at
        book.add(mark)
    }
}
