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
 */
internal class TripBoundary(private val book: TripBook) {
    private var connected = false
    private val early = ArrayDeque<TripMark>()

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

    /** The trip was erased: the next movement begins another. */
    fun forget() {
        lastMs = null
        early.clear()
    }

    fun connected() {
        connected = true
        early.forEach(::write)
        early.clear()
    }

    fun take(marks: List<TripMark>) {
        if (connected) return marks.forEach(::write)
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
        book.add(mark)
    }
}
