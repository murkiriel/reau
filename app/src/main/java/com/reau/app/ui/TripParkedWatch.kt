package com.reau.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.reau.app.trips.TripFix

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

/**
 * Whether the compass is to be trusted: not with Android's accuracy low or worse, nor with an error over [MOST_DEGREES] of its own saying. Once off, it is trusted again only after it was clearly good (under
 * [BACK_DEGREES]) for [BACK_MS] on end, so that one at the edge does not make the arrow blink.
 */
internal class CompassTrust {
    private var poor = false
    private var goodSinceMs: Long? = null

    fun poor(reading: CompassReading, nowMs: Long): Boolean {
        val degrees = reading.errorRad?.takeIf { it >= 0f }?.let { Math.toDegrees(it.toDouble()) }
        if (reading.accuracy <= ACCURACY_LOW || degrees != null && degrees > MOST_DEGREES) {
            poor = true
            goodSinceMs = null
        } else if (poor) {
            val since = if (degrees != null && degrees > BACK_DEGREES) null else goodSinceMs ?: nowMs
            goodSinceMs = since
            if (since != null && nowMs - since >= BACK_MS) poor = false
        }
        return poor
    }

    private companion object {
        /** Android's SensorManager.SENSOR_STATUS_ACCURACY_LOW. */
        const val ACCURACY_LOW = 1
        const val MOST_DEGREES = 45.0
        const val BACK_DEGREES = 35.0
        const val BACK_MS = 2_000L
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
    var poor by mutableStateOf(false)
        private set
    private var magnetic by mutableStateOf<Float?>(null)
    private var declination by mutableFloatStateOf(0f)
    private var trust = CompassTrust()
    private var stops = emptyList<() -> Unit>()

    fun start() {
        stop()
        val gps = phone.listen(PARKED_WATCH_MS) {
            fix = it
            nowMs = phone.nowMs()
            declination = phone.declination(it)
        } ?: return
        // With no reading of the place there is no way to point at, so no compass without the GPS.
        stops = listOfNotNull(gps, phone.compass(::turned))
    }

    fun tick() {
        nowMs = phone.nowMs()
    }

    fun stop() {
        stops.forEach { it() }
        stops = emptyList()
        fix = null
        magnetic = null
        poor = false
        trust = CompassTrust()
    }

    /** Where the top of the screen points from true north; null with no compass, one that points nowhere or one not to be trusted. */
    fun heading(): Float? = if (poor) null else magnetic?.let { TripParkedLook.turn(it + declination) }

    private fun turned(reading: CompassReading) {
        poor = trust.poor(reading, phone.nowMs())
        magnetic = reading.heading?.let { TripParkedLook.eased(magnetic, it) }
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
