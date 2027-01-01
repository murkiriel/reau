package com.reau.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import com.reau.app.trips.TripFix
import com.reau.app.trips.TripRules

/** How often the GPS is read for the card, and how often the card looks at how old the last reading is. */
internal const val PARKED_WATCH_MS = 2_000L

/** One reading of the compass: where the top of the screen points from magnetic north, null when nowhere on the ground, Android's accuracy of it, and the error it says of itself, in radians, or null. */
internal class CompassReading(val heading: Float?, val accuracy: Int, val errorRad: Float?)

/** What the card asks of the phone while it is on show; a test has its own. Each start gives back what stops it, or null when the phone does not give it. */
internal interface ParkedPhone {
    fun listen(periodMs: Long, heard: (TripFix) -> Unit): (() -> Unit)?

    fun compass(turned: (CompassReading) -> Unit): (() -> Unit)?

    /** How many degrees true north is from magnetic north at [fix]. */
    fun declination(fix: TripFix): Float

    /** Now, on the clock of the readings. */
    fun nowMs(): Long
}

/** How far the compass is to be trusted: it points; it points, but the rider is told to set it ([DOUBTED]); or it draws no arrow ([WRONG]). */
internal enum class CompassSays { GOOD, DOUBTED, WRONG }

/**
 * Whether the compass is to be trusted. An error of its own saying decides alone: over [MOST_DEGREES] there is no arrow. With none, Android's accuracy low or worse takes the arrow; low, not for good: some phones
 * never say more, so after [DOUBT_MS] the arrow is back with the warning. Unreliable, or less, never is. Once off, it is trusted again after it was clearly good (under [BACK_DEGREES]) for [BACK_MS] on end, or no worse than the limit for
 * [FAIR_MS], so that one at the edge does not make the arrow blink.
 */
internal class CompassTrust {
    private var says = CompassSays.GOOD
    private var lowSinceMs: Long? = null
    private var fairSinceMs: Long? = null
    private var goodSinceMs: Long? = null

    fun judge(reading: CompassReading, nowMs: Long): CompassSays {
        val degrees = reading.errorRad?.takeIf { it >= 0f }?.let { Math.toDegrees(it.toDouble()) }
        val off = if (degrees == null) reading.accuracy <= ACCURACY_LOW else degrees > MOST_DEGREES
        if (off) {
            fairSinceMs = null
            goodSinceMs = null
            // Known to be wrong, it stays so; only said to be unsure, it is waited for so long and no more.
            val low = if (degrees == null && reading.accuracy == ACCURACY_LOW) lowSinceMs ?: nowMs else null
            lowSinceMs = low
            says = if (low != null && nowMs - low >= DOUBT_MS) CompassSays.DOUBTED else CompassSays.WRONG
        } else if (says != CompassSays.GOOD) {
            if (recovered(degrees, nowMs)) {
                says = CompassSays.GOOD
                lowSinceMs = null
            }
        }
        return says
    }

    /** Nobody heard the compass for a while: what was off has to be well for the whole time again, as no reading says that it was meanwhile. The wait for a low one goes on. */
    fun unheard() {
        fairSinceMs = null
        goodSinceMs = null
    }

    /** Whether, with this reading too, what was off has been well enough for long enough. */
    private fun recovered(degrees: Double?, nowMs: Long): Boolean {
        val fair = fairSinceMs ?: nowMs
        fairSinceMs = fair
        val good = if (degrees != null && degrees > BACK_DEGREES) null else goodSinceMs ?: nowMs
        goodSinceMs = good
        return good != null && nowMs - good >= BACK_MS || nowMs - fair >= FAIR_MS
    }

    private companion object {
        /** Android's SensorManager.SENSOR_STATUS_ACCURACY_LOW. */
        const val ACCURACY_LOW = 1
        const val MOST_DEGREES = 45.0
        const val BACK_DEGREES = 35.0
        const val BACK_MS = 2_000L
        const val FAIR_MS = 6_000L
        const val DOUBT_MS = 15_000L
    }
}

/** The compass as it was last heard: where it pointed, from magnetic north, whether it was to be trusted, and what that was judged by, which goes on from there. */
internal class ParkedWay(val magnetic: Float?, val says: CompassSays, val trust: CompassTrust)

/**
 * The last good reading of the card's GPS, kept in memory alone while the app lives, for a card that comes back after the rider looked at another screen: for [KEPT_MS] it says where the phone is until the GPS does, and
 * [way] the same of the compass. With the point that was read ([pointOf]) the card is drawn from its first moment as it was, and not as an empty one that fills up.
 */
internal class ParkedKept {
    private var last: TripFix? = null
    private var point: Pair<Any, ParkedRead>? = null

    /** What the compass said last; it is worth no more than the place ([lent]). */
    var way: ParkedWay? = null

    /** The point last read for the card that [card] tells from the others; it is read again at once, so it stands for a moment alone. */
    fun pointOf(card: Any): ParkedRead? = point?.takeIf { it.first == card }?.second

    fun keepPoint(card: Any, read: ParkedRead) {
        point = card to read
    }

    fun keep(fix: TripFix) {
        last = fix
    }

    /** The motorcycle may take the phone elsewhere, or the rider wants no place read: what was read says nothing any more. */
    fun forget() {
        last = null
        way = null
        point = null
    }

    /** The reading as one of [nowMs]; null with none, or with one too old to say where the phone is. */
    fun lent(nowMs: Long): TripFix? = last?.takeIf { nowMs - it.atMs in 0..KEPT_MS }?.copy(atMs = nowMs)

    override fun toString(): String = "ParkedKept"

    companion object {
        /** In a minute a rider on foot goes some 80 m, and the GPS, just switched off, is back in a few seconds. */
        const val KEPT_MS = 60_000L

        /** The one of the app's card. */
        val shared = ParkedKept()
    }
}

/**
 * The GPS and the compass of the card, from [start] to [stop]. Each value is a state of its own, so that who does not read [heading] is not drawn again at each turn of the phone.
 */
internal class ParkedWatch(private val phone: ParkedPhone, private val kept: ParkedKept = ParkedKept()) {
    var fix by mutableStateOf<TripFix?>(null)
        private set
    var nowMs by mutableLongStateOf(0L)
        private set

    /** The place of the phone is being looked for: from the start until the first good reading, and for [SEEK_MS] at most. Once for each start: under a roof, where a good one comes now and then, nothing moves for ever. */
    var seeking by mutableStateOf(false)
        private set
    private var startedMs = 0L
    private var found = false

    /** What [fix] says is the reading [kept] from before this start. */
    private var lent = false
    private var compass by mutableStateOf(CompassSays.GOOD)

    private var given by mutableStateOf(false)

    /** How far the compass is to be trusted; null while the phone gives none. */
    val says: CompassSays? get() = compass.takeIf { given }
    private var magnetic by mutableStateOf<Float?>(null)
    private var declination by mutableFloatStateOf(0f)
    private var trust = CompassTrust()
    private var stops = emptyList<() -> Unit>()

    /** The compass was heard since this start: what it says is eased from there, and not from where the phone pointed before it. */
    private var turnedOnce = false

    fun start() {
        stop()
        val gps = phone.listen(PARKED_WATCH_MS, ::heard)
        if (gps == null) {
            clear()
            return
        }
        // With no reading of the place there is no way to point at, so no compass without the GPS.
        val sensor = phone.compass(::turned)
        given = sensor != null
        if (sensor == null) magnetic = null
        stops = listOfNotNull(gps, sensor)
        startedMs = phone.nowMs()
        found = false
        lent = true
        tick()
    }

    fun tick() {
        nowMs = phone.nowMs()
        if (lent) lend()
        seek()
    }

    /** Until the GPS says something good, or the reading kept is too old. */
    private fun lend() {
        val before = kept.lent(nowMs)
        // It got too old with no good reading yet: from now on the place is looked for, and the card says so.
        if (before == null && fix != null) startedMs = nowMs
        lent = before != null
        fix = before
    }

    private fun seek() {
        if (!lent && fix?.let { TripRules.isGood(it, nowMs) } == true) found = true
        seeking = !found && !lent && nowMs - startedMs < SEEK_MS
    }

    /** Lets go of both. What is drawn stays as it was for who comes back soon ([recall]). */
    fun stop() {
        stops.forEach { it() }
        stops = emptyList()
        recall()
    }

    /**
     * What was last heard, while it still says where the phone is, and nothing once it is too old: so that the card is right from its first drawing, before [start] is called and the GPS and the compass are heard.
     */
    fun recall() {
        clear()
        nowMs = phone.nowMs()
        val before = kept.lent(nowMs) ?: return
        fix = before
        declination = phone.declination(before)
        val way = kept.way ?: return
        given = true
        magnetic = way.magnetic
        compass = way.says
        trust = way.trust.also { it.unheard() }
    }

    private fun clear() {
        given = false
        turnedOnce = false
        fix = null
        lent = false
        seeking = false
        magnetic = null
        compass = CompassSays.GOOD
        trust = CompassTrust()
    }

    /** Where the top of the screen points from true north; null with no compass, one that points nowhere or one not to be trusted. */
    fun heading(): Float? = if (compass == CompassSays.WRONG) null else magnetic?.let { TripParkedLook.turn(it + declination) }

    /** A reading that is not good does not take the place of a good one while that one is of now: one on the edge of the error would change the card at each reading. */
    private fun heard(reading: TripFix) {
        nowMs = phone.nowMs()
        val good = TripRules.isGood(reading, nowMs)
        if (!good && fix?.let { TripRules.isGood(it, nowMs) } == true) return
        if (good) kept.keep(reading)
        lent = false
        fix = reading
        declination = phone.declination(reading)
        seek()
    }

    private fun turned(reading: CompassReading) {
        compass = trust.judge(reading, phone.nowMs())
        magnetic = reading.heading?.let { TripParkedLook.eased(magnetic.takeIf { turnedOnce }, it) }
        turnedOnce = true
        kept.way = ParkedWay(magnetic, compass, trust)
    }

    private companion object {
        /** As long as the wait for the place after the rider's tap. */
        const val SEEK_MS = 30_000L
    }
}

/**
 * The wait for the place of now after the rider's tap. The screen going away ends it, and that is told once at the return ([take]); not so once the writing has begun, which goes on and says how it went.
 */
internal class ParkedWait(interrupted: Boolean = false) {
    var looking by mutableStateOf(false)
        private set
    var interrupted by mutableStateOf(interrupted)
        private set
    var writing = false
        private set

    fun start() {
        looking = true
        interrupted = false
    }

    /** Asks for the place and keeps it. */
    suspend fun run(fresh: suspend () -> TripFix?, keep: suspend (TripFix) -> Boolean): ParkedUpdate {
        val how = parkedUpdate(fresh) {
            writing = true
            keep(it)
        }
        writing = false
        looking = false
        return how
    }

    /** The screen is gone: true when the wait is to be ended, with nothing written. */
    fun screenGone(): Boolean {
        if (!looking || writing) return false
        looking = false
        interrupted = true
        return true
    }

    /** Whether there is an ended wait to tell of; it is told of once. */
    fun take(): Boolean = interrupted.also { interrupted = false }
}

/**
 * A wait ended by the screen going away is still told of after the card is made again. One still under way counts as ended: at a change of page the state is saved before the wait is cancelled.
 */
internal val ParkedWaitSaver = Saver<ParkedWait, Boolean>(save = { it.interrupted || it.looking && !it.writing }, restore = { ParkedWait(it) })
