package com.reau.app.trips

import com.reau.app.data.RideDiagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Where the recording stands, for the page. */
internal enum class TripMoment {
    /** REau is off, or the trips are not wanted. */
    OFF,

    /** The dash or the Pod is still to connect, or has been gone for so long, with the bike standing, that what moves now may be something else. */
    WAITING,

    /** The GPS says nothing that can be used. */
    SEARCHING,

    /** Nothing lacks but the bike moving. */
    READY,

    /** The bike moves, and its way is being recorded. */
    MOVING,

    /** In the middle of a trip, the bike stands. */
    STANDING,

    /** A file could not be written, or Android gave no GPS. It tries again by itself. */
    FAILED,
}

/**
 * What the page is told: the [moment], what keeps the trips from being recorded, if anything does, the trip under way ([current], by its [TripEntry.id]), a number that goes up whenever the files may say
 * something else than before, and the trip that the recorder may still write to ([held]), which is also one that stands with nothing recorded while its pause is not over. Its text says no more than the moment: when a
 * trip began goes nowhere but its file and the page.
 */
internal data class TripStatus(
    val moment: TripMoment = TripMoment.OFF, val hindrance: TripHindrance? = null, val current: Long? = null, val changes: Int = 0, val held: Long? = null,
    /** The rider erased the trip under way: where the bike is is not kept until another begins. */
    val placeDropped: Boolean = false,
    /** The trip that a tap on "Marcar" marks in ([TripRecorder.mark]), which is the one whose places the main screen counts: the last one, while its pause is not over. */
    val markable: Long? = null,
) {
    override fun toString(): String = "TripStatus $moment"

    /** Whether the trip [id] is not over: it is being recorded, or the recorder may go on with it, as with the bike switched off a moment ago and REau still on. */
    fun mayChange(id: Long): Boolean = id == current || id == held

    /** With no recording under way, what [facts] say would be in the way of one; the recording under way says it by itself. */
    fun seenOff(facts: TripFacts): TripStatus = if (moment == TripMoment.OFF) copy(hindrance = TripGpsRule.hindrance(facts)) else this
}

/**
 * The recording of the trips from Ligar to Desligar, with no Android in it. It has the GPS listened to when the [TripGpsRule] says so, tells the bike's movement from the wavering of the readings
 * ([TripMotion]) and has the trips written ([TripBoundary], [TripWriter]), all of it on one thread. A failure never leaves it: everything is let go, the page says that nothing is recorded, and it tries again
 * [REST_MS] later.
 *
 * The log hears of the GPS, which takes battery, and of what keeps the recording from going on, by its name. Of a trip it hears nothing: not that there is one, nor when, nor where.
 */
@Suppress("TooManyFunctions") // one for each thing that comes from outside (Ligar, a change, the clock, the GPS, Desligar, an erasing), and what they share
internal class TripRecorder(
    private val store: TripStore,
    private val phone: TripPhone,
    private val status: MutableStateFlow<TripStatus>,
    private val log: (String) -> Unit,
) {
    private val writer = TripWriter(store, phone)
    private val boundary = TripBoundary(writer)
    private val motion = TripMotion()
    private val room = TripRoom(phone::freeBytes)

    /** The last sign of a ride: Ligar, the panel connected, the bike moving (not what may be something else), and with the Pod whatever says that the rider is there. */
    private var signMs = phone.sinceStartMs()

    /** When the last reading that could be used came, since the GPS was asked for. */
    private var heardMs: Long? = null
    private var listening = false
    private var panelSeen = false
    private var panel = TripPanel.SILENT
    private var podOnClock = false

    /** The dash or the Pod was linked at the last look. */
    private var linked = false

    /** When the link, and the Pod's clock, were last seen to go ([TripClock.sinceStartMs]); null while they never did. */
    private var linkLostMs: Long? = null
    private var clockLostMs: Long? = null

    /** A new connection dropped the place: the next good reading goes to its file at once. */
    private var atOnce = false
    private var hindrance: TripHindrance? = null
    private var restUntilMs: Long? = null
    private var ended = false
    private var ticks = 0

    /** The last good reading with the dash or the Pod connected that is still to be written ([TripParked]). */
    private var spot: TripFix? = null

    /** The last reading that could be used. */
    private var good: TripFix? = null

    /** The rider erased the trip under way: nothing of where the bike is is kept until another begins. */
    private var spotErased = false

    /** "Onde estacionei" was off at the last look: no place is kept, and the one there was is gone. */
    private var spotOff = false

    /** The motorcycle of the connection there is or was last, by its number; null until it is known. A new connection is not known until it says. */
    private var ride: Int? = null

    /** The place kept of the motorcycle that has just connected is still to be taken away, since which one it is was not known then. */
    private var dropDue = false

    /** The session is the Pod's: the place that is written and taken away is that panel's alone. Kept from while it runs, since at Desligar the projection says nothing of it any more. */
    private var pod = false

    /**
     * When the bike was last seen covering ground ([TripGround]), on the phone's clock ([TripClock.sinceStartMs]); null while it was not, since Ligar. What moves is the bike for as long as its way is written ([TripBoundary]),
     * and always with the Pod on its clock, when there is no telling. Read from other threads.
     */
    @Volatile var movedMs: Long? = null
        private set
    private val ground = TripGround()

    /** Ligar: the trip of a moment ago may go on, and what the phone ended in the middle is put in order. */
    fun begin() = guarded {
        writer.resume(boundary)
        writer.settle()
        tell(filesChanged = true)
        look()
    }

    /** The projection, the settings or the phone may have changed. */
    fun look() {
        // Also while the recording rests from a failure: a connection that came and went in that time is one all the same.
        heedConnection()
        guarded { now ->
            val facts = phone.facts().copy(room = room.look())
            if (facts.linked) {
                panelSeen = true
                signMs = now
            }
            panel = TripPanel.of(facts, panelSeen)
            // Before anything goes to a trip: what another motorcycle does is not added to this one's.
            heedBike(now)
            // On this thread, the one that writes it, so that no reading on its way puts it back. Turned on again, the next good reading is written at once.
            if (facts.keepsSpot) atOnce = atOnce || spotOff else dropSpot()
            spotOff = !facts.keepsSpot
            if (panel != TripPanel.HERE) keepSpot()
            heed(now)
            phone.riderSignMs()?.let { signMs = maxOf(signMs, it) }
            val before = hindrance
            hindrance = TripGpsRule.hindrance(facts)
            if (hindrance != null && hindrance != before) log("not recording: $hindrance")
            // With the panel and nothing to follow the bike by, what was kept of where it is says nothing any more.
            if (hindrance != null && panel == TripPanel.HERE) dropSpot(byHandToo = false)
            val wanted = TripGpsRule.wantsGps(facts, quietMs = now - signMs)
            if (wanted && !listening) listen()
            if (!wanted && listening) letGo()
            labelBike(now)
            tell()
        }
    }

    /** Every [TICK_MS]: the phone is looked at again, the points go from the memory to the file, and a trip whose pause is over is closed. */
    fun tick() {
        look()
        guarded { now ->
            val wrote = writer.flush(toDisk = ++ticks % TICKS_PER_DISK == 0)
            if (ticks % TICKS_PER_DISK == 0) keepSpot()
            val over = writer.current != null && boundary.isOver(now)
            if (over) writer.finish()
            tell(filesChanged = wrote || over)
        }
    }

    /** A reading of the GPS. */
    fun take(fix: TripFix) {
        // Whatever went wrong before, the GPS does not stay on with REau off.
        if (!phone.isOn()) end()
        if (!listening) return phone.stopGps()
        guarded { now ->
            heed(now)
            heedBike(now)
            val moved = motion.moving
            boundary.take(motion.take(fix, now, panel))
            labelBike(now)
            if (motion.last === fix) {
                heardMs = now
                good = fix
                markSpot(fix, stopped = moved && !motion.moving)
                if (motion.moving && (boundary.open || !panelSeen)) signMs = now
                if (ground.covers(fix, motion.moving) && (boundary.open || podOnClock)) movedMs = now
            }
            tell()
        }
    }

    /** Desligar, or the switch off. A second one does nothing. */
    fun end() {
        if (ended) return
        ended = true
        runCatching {
            if (listening) letGo()
            // Before the trip is closed, and with either switch off none of it stays.
            if (phone.facts().let { it.wanted && it.keepsSpot }) keepSpot() else dropSpot()
            writer.finish()
        }.onFailure {
            writer.abandon()
            log("${RideDiagnostics.WARN}the end was not written: ${it.javaClass.simpleName}")
        }
        status.update { TripStatus(changes = it.changes + 1) }
    }

    /** The rider marks where the bike is now: only with a trip under way and a good reading of now, and at the reading's own time, so that it falls within the trip. */
    fun mark(): TripMarking {
        val now = phone.sinceStartMs()
        val fix = good?.takeIf { !ended && listening && TripRules.isGood(it, now) }
        val trip = markable(now)
        val zero = writer.zeroMs
        return when {
            fix == null -> TripMarking(TripMarked.NO_POSITION)
            trip == null || zero == null -> TripMarking(TripMarked.NO_TRIP)
            else -> keepMark(trip, fix, fix.atMs + zero)
        }
    }

    /** The trip that is being written or, with its file closed, may still be gone on with; none once its pause is over, whether the file was closed by then or not. */
    private fun markable(nowMs: Long): Long? = writer.latest?.takeIf { !boundary.isOver(nowMs) }

    private fun keepMark(trip: Long, fix: TripFix, atMs: Long): TripMarking {
        // A file of the marks that fails stops no recording.
        val marking = runCatching { store.mark(trip, TripPlaceMark.of(fix, atMs, phone.offsetMin(atMs))) }.getOrDefault(TripMarking(TripMarked.NOT_KEPT))
        if (marking.mark != null) tell(filesChanged = true)
        return marking
    }

    /** The rider erases the trip [id], or all of them (null), also the one being recorded: the next movement begins another. True when all that was to go is gone. */
    fun erase(id: Long?): Boolean = drop(id).also { tell(filesChanged = true) }

    /** The trips [ids], and then [after] them, told as one change. */
    fun erase(ids: List<Long>, after: (TripStore) -> Boolean): Boolean {
        val gone = ids.map(::drop).all { it }
        return (after(store) && gone).also { tell(filesChanged = true) }
    }

    private fun drop(id: Long?): Boolean {
        // Also one with its file closed that might still go on: nothing more is marked in it, nor written to it.
        if (id == null || id == writer.latest) {
            // A trip of another motorcycle than the one connected leaves the place of this one.
            val others = ride != null && id != null && store.bikes.of(id).let { it != null && it != ride }
            if (!others) {
                spot = null
                spotErased = true
            }
            writer.forget()
            boundary.forget()
        }
        return store.eraseAsked(id)
    }

    /**
     * With a new connection the bike may be taken anywhere, also with no good reading to say where to: what was kept is of before it, and the first good reading makes it again. A Pod that comes already on its clock
     * is one too; the Pod that was linked and goes to its clock is not. REau turned on, or opened again, with the panel there is one as well. A connection gone for no longer than [BLINK_MS] is the same one: the link
     * flickered, or the rider switched the bike off and on, and what was kept stays. Nothing that goes wrong leaves it.
     */
    private fun heedConnection() {
        if (ended) return
        runCatching {
            val facts = phone.facts()
            val now = phone.sinceStartMs()
            if (facts.running) pod = facts.podMode
            if (linked && !facts.linked) linkLostMs = now
            if (podOnClock && !facts.podOnClock) clockLostMs = now
            val came = facts.linked || facts.podOnClock && !podOnClock
            if (!linked && came) {
                spotErased = false
                if (wasAway(facts, now)) {
                    ride = phone.bike()
                    dropDue = ride == null
                    dropSpot()
                    atOnce = true
                } else if (ride != null && phone.bike() == null) {
                    // A link that flickered, or another motorcycle: until it is known which, nothing goes to the place of the one before.
                    keepSpot()
                    spot = null
                    ride = null
                }
            }
            linked = facts.linked
            podOnClock = facts.podOnClock
        }
    }

    /** Which motorcycle is connected, once it is known. */
    private fun heedBike(now: Long) {
        val live = if (linked) phone.bike() else null
        if (live == null) return
        if (live != ride) {
            // The last reading of the one before is its own.
            if (ride != null) {
                keepSpot()
                spot = null
            }
            ride = live
        }
        if (dropDue) {
            dropDue = false
            dropSpot()
            atOnce = true
        }
        labelBike(now)
    }

    /** Marks the trip that is on, or may go on, with its motorcycle. One of another motorcycle is over: the next movement begins a trip of its own. */
    private fun labelBike(now: Long) {
        val bike = ride ?: return
        val trip = writer.current ?: writer.latest?.takeIf { boundary.mayGoOn(now) } ?: return
        when (store.bikes.of(trip)) {
            bike -> Unit
            null -> store.bikes.set(trip, bike)
            else -> {
                writer.finish()
                boundary.another()
            }
        }
    }

    /** Whether what now connects is the first since the recorder began, or was gone for long. Time on the Pod's clock counts as gone for the link, and not for the clock. */
    private fun wasAway(facts: TripFacts, now: Long): Boolean {
        val lost = if (facts.linked) linkLostMs else listOfNotNull(linkLostMs, clockLostMs).maxOrNull()
        return lost == null || now - lost > BLINK_MS
    }

    /** A good reading: it is where the bike is, with the panel there. At once to its file when it is the first after a new connection, or the bike [stopped], so that it is there when the phone ends REau afterwards. */
    private fun markSpot(fix: TripFix, stopped: Boolean) {
        if (writer.current != null) spotErased = false
        if (panel == TripPanel.HERE && !spotErased && !spotOff) spot = fix
        if (stopped || atOnce) keepSpot()
    }

    /** Writes where the bike is, if there is news of it. The page hears of it only with the panel gone: with it there, the place is not on show. */
    private fun keepSpot() {
        val fix = spot ?: return
        val atMs = fix.atMs + (writer.zeroMs ?: (phone.wallMs() - phone.sinceStartMs()))
        // What the rider marked by hand since this reading stays: the next good reading with the panel is newer than both.
        val kept = store.parkedAt(ride, pod).keepSeen(TripParked.of(fix, atMs, phone.offsetMin(atMs)))
        if (kept != true) {
            // Held off, it is not tried again; not written, it is.
            if (kept == null) spot = null
            return
        }
        spot = null
        atOnce = false
        // What was written while it was not known which motorcycle it was is older than this.
        if (ride != null) store.parkedLoose(pod).forget()
        if (panel != TripPanel.HERE) status.update { it.copy(changes = it.changes + 1) }
    }

    /** Takes away where the bike is; what the rider marked by hand stays unless [byHandToo], since it is not the recorder's to say that it is stale. */
    private fun dropSpot(byHandToo: Boolean = true) {
        spot = null
        val file = store.parkedAt(ride, pod)
        val there = file.read() ?: return
        if (there.byHand && !byHandToo) return
        file.forget()
        status.update { it.copy(changes = it.changes + 1) }
    }

    /** The trip's limits hear what the panel says, once it has connected. */
    private fun heed(now: Long) {
        if (panel == TripPanel.GONE) boundary.gone(now) else if (panelSeen) boundary.connected(now)
    }

    private fun listen() {
        if (!phone.startGps()) return rest("no GPS given")
        listening = true
        heardMs = null
        log("the GPS is on")
    }

    private fun letGo() {
        listening = false
        phone.stopGps()
        log("the GPS is off")
        boundary.take(motion.end())
    }

    /** Does [step], with the time now, unless the recording is over or rests from a failure. */
    private fun guarded(step: (Long) -> Unit) {
        val now = phone.sinceStartMs()
        if (ended || now < (restUntilMs ?: now)) return
        restUntilMs = null
        // The class of the error is all that is said: its message may have the name of the file, which is when the trip began.
        runCatching { step(now) }.onFailure { rest(it.javaClass.simpleName) }
    }

    private fun rest(why: String) {
        restUntilMs = phone.sinceStartMs() + REST_MS
        if (panel == TripPanel.HERE) dropSpot(byHandToo = false)
        listening = false
        phone.stopGps()
        motion.end()
        writer.abandon()
        log("${RideDiagnostics.WARN}not recording: $why; tried again in ${REST_MS / 60_000} min")
        tell()
    }

    private fun tell(filesChanged: Boolean = false) {
        val now = phone.sinceStartMs()
        val moment = momentAt(now)
        val current = writer.current.takeIf { moment in UNDER_WAY }
        val held = writer.latest?.takeIf { writer.current != null || boundary.mayGoOn(now) }
        status.update { TripStatus(moment, hindrance, current, if (filesChanged) it.changes + 1 else it.changes, held, spotErased, markable(now)) }
    }

    private fun momentAt(now: Long): TripMoment = when {
        ended -> TripMoment.OFF
        restUntilMs != null -> TripMoment.FAILED
        !boundary.open || !listening -> TripMoment.WAITING
        now - (heardMs ?: Long.MIN_VALUE / 2) > TripRules.LOST_MS -> TripMoment.SEARCHING
        motion.moving -> TripMoment.MOVING
        writer.current != null -> TripMoment.STANDING
        else -> TripMoment.READY
    }

    companion object {
        /** The most that an app ended by the phone loses of a trip. */
        const val TICK_MS = 10_000L

        /** One tick in this many has the phone put on its disk what was written: the most that a phone switched off at once loses. */
        private const val TICKS_PER_DISK = 6
        const val REST_MS = 5 * 60_000L

        /** A dash or a Pod gone for no longer than this and back is not a new connection, for where the bike is. */
        private const val BLINK_MS = 2 * 60_000L

        private val UNDER_WAY = setOf(TripMoment.SEARCHING, TripMoment.MOVING, TripMoment.STANDING)
    }
}
