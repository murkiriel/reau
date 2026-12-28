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
        moving = false
        held.clear()
        return listOfNotNull(stop)
    }

    private fun follow(before: TripFix?, fix: TripFix, panel: TripPanel): List<TripMark> {
        elsewhere = null
        last = fix
        val gap = before != null && fix.atMs - before.atMs > TripRules.LOST_MS
        val speed = TripRules.speedOf(fix) ?: before?.takeIf { !gap }?.let { speedBetween(it, fix) }
        // Under the ground a bike stops unseen, and with its panel gone too the walk out would go on as the ride: it has to start again, which one that only went through a tunnel does at once.
        val stop = if (gap && panel == TripPanel.GONE) end() else emptyList()
        return stop + if (moving) whileMoving(fix, speed, gap) else whileStanding(fix, speed, gap)
    }

    private fun whileMoving(fix: TripFix, speed: Float?, gap: Boolean): List<TripMark> {
        // What was held before a stretch with no GPS was no stop: too few readings.
        val marks = if (gap) released(TripKind.MOVE) else ArrayList()
        if (speed == null || speed >= TripRules.STOP_MPS) {
            marks += released(TripKind.MOVE)
            marks += TripMark(TripKind.MOVE, fix)
            return marks
        }
        held += fix
        if (held.size >= TripRules.STOP_READINGS) marks += end()
        return marks
    }

    private fun whileStanding(fix: TripFix, speed: Float?, gap: Boolean): List<TripMark> {
        val fast = speed != null && speed > TripRules.GO_MPS
        if (gap || !fast) held.clear()
        if (fast) held += fix
        if (held.size < TripRules.GO_READINGS) return emptyList()
        moving = true
        val first = if (displaced) TripKind.JUMP else TripKind.MOVE
        displaced = false
        return released(first)
    }

    private fun seenElsewhere(fix: TripFix): List<TripMark> {
        val agrees = elsewhere?.let { !TripRules.isImpossible(it, fix) } ?: false
        elsewhere = fix
        return if (agrees) placeChanged(fix) else emptyList()
    }

    private fun placeChanged(fix: TripFix): List<TripMark> {
        elsewhere = null
        last = fix
        if (moving) return released(TripKind.MOVE).apply { add(TripMark(TripKind.JUMP, fix)) }
        held.clear()
        displaced = true
        return emptyList()
    }

    /** The readings held, as movement after all; the first of them is [first]. */
    private fun released(first: TripKind): ArrayList<TripMark> {
        val marks = held.mapIndexedTo(ArrayList()) { i, fix -> TripMark(if (i == 0) first else TripKind.MOVE, fix) }
        held.clear()
        return marks
    }

    private fun speedBetween(from: TripFix, to: TripFix): Float = (TripGeo.meters(from, to) / ((to.atMs - from.atMs) / 1000.0)).toFloat()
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
