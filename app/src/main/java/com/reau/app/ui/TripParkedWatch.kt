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

/**
 * The GPS and the compass of the card, from [start] to [stop]. Each value is a state of its own, so that who does not read [heading] is not drawn again at each turn of the phone.
 */
internal class ParkedWatch(private val phone: ParkedPhone) {
    var fix by mutableStateOf<TripFix?>(null)
        private set
    var nowMs by mutableLongStateOf(0L)
        private set

    /** The place of the phone is being looked for: from the start, or from a good reading grown old, until a good one comes, and for [SEEK_MS] at most, so that nothing moves on the screen for ever under a roof. */
    var seeking by mutableStateOf(false)
        private set
    private var soughtMs: Long? = null
    private var compass by mutableStateOf(CompassSays.GOOD)

    private var given by mutableStateOf(false)

    /** How far the compass is to be trusted; null while the phone gives none. */
    val says: CompassSays? get() = compass.takeIf { given }
    private var magnetic by mutableStateOf<Float?>(null)
    private var declination by mutableFloatStateOf(0f)
    private var trust = CompassTrust()
    private var stops = emptyList<() -> Unit>()

    fun start() {
        stop()
        val gps = phone.listen(PARKED_WATCH_MS, ::heard) ?: return
        // With no reading of the place there is no way to point at, so no compass without the GPS.
        val sensor = phone.compass(::turned)
        given = sensor != null
        stops = listOfNotNull(gps, sensor)
        tick()
    }

    fun tick() {
        nowMs = phone.nowMs()
        seek()
    }

    private fun seek() {
        val good = fix?.let { TripRules.isGood(it, nowMs) } == true
        val since = if (good) null else soughtMs ?: nowMs
        soughtMs = since
        seeking = since != null && nowMs - since < SEEK_MS
    }

    fun stop() {
        stops.forEach { it() }
        stops = emptyList()
        given = false
        fix = null
        seeking = false
        soughtMs = null
        magnetic = null
        compass = CompassSays.GOOD
        trust = CompassTrust()
    }

    /** Where the top of the screen points from true north; null with no compass, one that points nowhere or one not to be trusted. */
    fun heading(): Float? = if (compass == CompassSays.WRONG) null else magnetic?.let { TripParkedLook.turn(it + declination) }

    /** A reading that is not good does not take the place of a good one while that one is of now: one on the edge of the error would change the card at each reading. */
    private fun heard(reading: TripFix) {
        nowMs = phone.nowMs()
        if (!TripRules.isGood(reading, nowMs) && fix?.let { TripRules.isGood(it, nowMs) } == true) return
        fix = reading
        declination = phone.declination(reading)
        seek()
    }

    private fun turned(reading: CompassReading) {
        compass = trust.judge(reading, phone.nowMs())
        magnetic = reading.heading?.let { TripParkedLook.eased(magnetic, it) }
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
