package com.reau.app.trips

/**
 * Whether the bike moves, one reading of the GPS after another, and what of the readings makes a trip: the ones to refuse, the start and the stop (each dated from its first reading), and a place that
 * changes all at once. One for each time the rider turns REau on; not thread safe, it lives on the recorder's thread.
 */
internal class TripMotion {
    var moving = false
        private set

    /** The last good reading, which the next is compared with. */
    var last: TripFix? = null
        private set

    /** A reading too far from [last] to be true. Alone it is an error of the GPS; when the next one agrees with it, the place did change. */
    private var elsewhere: TripFix? = null

    /** The readings that may be the beginning of a start or of a stop, until there are enough of them to say. */
    private val held = ArrayList<TripFix>()

    /** The place changed all at once while the bike stood: its next movement is a [TripKind.JUMP]. */
    private var displaced = false
    private val queue = TripQueue()

    /** What [fix], arriving at [nowMs] with the [panel] saying so, adds: nothing, itself, or also the ones held before it. */
    fun take(fix: TripFix, nowMs: Long, panel: TripPanel): List<TripMark> {
        val before = last
        return when {
            !TripRules.isGood(fix, nowMs) || before != null && fix.atMs <= before.atMs -> emptyList()
            before != null && TripRules.isImpossible(before, fix) -> seenElsewhere(fix)
            else -> follow(before, fix, panel)
        }
    }

    /** The recording ends here: a stop that was beginning is one. */
    fun end(): List<TripMark> {
        val stop = if (moving) held.firstOrNull()?.let { TripMark(TripKind.STOP, it) } else null
        if (moving) queue.stoppedAt(stop?.fix ?: last)
        moving = false
        held.clear()
        return listOfNotNull(stop)
    }

    private fun follow(before: TripFix?, fix: TripFix, panel: TripPanel): List<TripMark> {
        elsewhere = null
        last = fix
        val gap = TripRules.isGap(before, fix)
        val speed = TripRules.speedAt(before, fix)
        // Under the ground a bike stops unseen, and with its panel gone too the walk out would go on as the ride: it has to start again, which one that only went through a tunnel does at once.
        val stop = if (gap && panel == TripPanel.GONE) end() else emptyList()
        return stop + if (moving) whileMoving(fix, speed, gap) else whileStanding(fix, speed, gap, panel)
    }

    private fun whileMoving(fix: TripFix, speed: Float?, gap: Boolean): List<TripMark> {
        // What was held before a stretch with no GPS was no stop: too few readings.
        val marks = if (gap) released() else ArrayList()
        if (speed == null || speed >= TripRules.STOP_MPS) {
            marks += released()
            marks += TripMark(TripKind.MOVE, fix)
            return marks
        }
        held += fix
        if (held.size >= TripRules.STOP_READINGS) marks += end()
        return marks
    }

    private fun whileStanding(fix: TripFix, speed: Float?, gap: Boolean, panel: TripPanel): List<TripMark> {
        val fast = speed != null && speed > if (panel == TripPanel.HERE) TripRules.GO_MPS else TripRules.ALONE_GO_MPS
        if (gap || !fast) held.clear()
        if (fast) held += fix
        val crept = queue.crept(fix, panel)
        return when {
            crept.isNotEmpty() -> started(seenAgain(crept))
            held.size >= TripRules.GO_READINGS -> started(released())
            else -> emptyList()
        }
    }

    private fun started(marks: ArrayList<TripMark>): List<TripMark> {
        moving = true
        if (displaced) marks[0] = marks[0].copy(kind = TripKind.JUMP)
        displaced = false
        return marks
    }

    /** The [readings] since the stop, of a bike now known to have crept: it moves from the first that says so, and again after each stop among them. */
    private fun seenAgain(readings: List<TripFix>): ArrayList<TripMark> {
        held.clear()
        val marks = ArrayList<TripMark>()
        var before: TripFix? = null
        for (fix in readings) {
            moving = moving || TripRules.goes(fix)
            if (moving) marks += whileMoving(fix, TripRules.speedAt(before, fix), TripRules.isGap(before, fix))
            before = fix
        }
        return marks
    }

    private fun seenElsewhere(fix: TripFix): List<TripMark> {
        val agrees = elsewhere?.let { !TripRules.isImpossible(it, fix) } ?: false
        elsewhere = fix
        return if (agrees) placeChanged(fix) else emptyList()
    }

    private fun placeChanged(fix: TripFix): List<TripMark> {
        elsewhere = null
        last = fix
        if (moving) return released().apply { add(TripMark(TripKind.JUMP, fix)) }
        held.clear()
        queue.foundAt(fix)
        displaced = true
        return emptyList()
    }

    /** The readings held, as movement after all. */
    private fun released(): ArrayList<TripMark> {
        val marks = held.mapTo(ArrayList()) { TripMark(TripKind.MOVE, it) }
        held.clear()
        return marks
    }
}

/**
 * Tells a bike that goes as slowly as a walk, in a queue, from one that stands ([TripRules.CREPT_M]). A walk is all it could be when the bike has not moved yet, or when its panel is gone or says nothing, so then it tells
 * nothing.
 */
private class TripQueue {
    /** Where the bike has stood since it last moved; null while it never did. */
    private var from: TripFix? = null

    /** The readings since then, the last [TripRules.CREPT_MS] of them. */
    private val readings = ArrayDeque<TripFix>()

    fun stoppedAt(fix: TripFix?) {
        from = fix
        readings.clear()
    }

    /** The place changed all at once: it is from there that the bike would creep. */
    fun foundAt(fix: TripFix) {
        if (from != null) stoppedAt(fix)
    }

    /** The readings kept, if by [fix] they are of a bike that goes after all; else none. */
    fun crept(fix: TripFix, panel: TripPanel): List<TripFix> {
        val from = from
        if (from == null || panel != TripPanel.HERE) {
            readings.clear()
            return emptyList()
        }
        readings += fix
        while (fix.atMs - readings.first().atMs > TripRules.CREPT_MS) readings.removeFirst()
        val goes = TripRules.goes(fix) && TripGeo.meters(from, fix) >= TripRules.CREPT_M && readings.count(TripRules::goes) >= TripRules.CREPT_READINGS
        return if (goes) readings.toList() else emptyList()
    }
}

/**
 * Whether the bike covers ground, for what must tell a ride from a parked bike: the GPS wavering around one looks like a start now and then. It does when it moves [TripRules.AROUND_M] away from where it was when it last did,
 * or from where it has stood since; so a queue that goes a few metres at a time does too, a little later.
 */
internal class TripGround {
    private var from: TripFix? = null
    private var standsSinceMs: Long? = null

    /** Whether [fix], a good reading with the bike [moving] or not, says that it did. */
    fun covers(fix: TripFix, moving: Boolean): Boolean {
        standsSinceMs = if (moving) null else standsSinceMs ?: fix.atMs
        val far = moving && from?.let { TripGeo.meters(it, fix) >= TripRules.AROUND_M } ?: false
        val parked = standsSinceMs?.let { fix.atMs - it >= PARKED_MS } ?: false
        if (far || parked || from == null) from = fix
        return far
    }

    private companion object {
        /** Long for a red light or a queue. */
        const val PARKED_MS = 5 * 60_000L
    }
}
