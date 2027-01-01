package com.reau.app.ui

import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.trips.TripFix
import com.reau.app.trips.TripMoment
import com.reau.app.trips.TripParked
import com.reau.app.trips.TripRules
import com.reau.app.trips.TripStatus
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** What the second line of the card "Onde estacionei" is about. */
internal enum class ParkedSays {
    /** The point is not read yet: the card holds its place. */
    LOADING,

    /** The rider asked for the place of the phone, and it is not known yet. */
    LOOKING,

    /** The dash or the Pod is connected and the recorder keeps the point by itself. */
    AUTO,

    /** No point is kept. */
    NOTHING,

    /** The point that is kept, with how far it is when that is known. */
    POINT,

    /** The same point, while the phone is asked where it is and has not said it well enough yet ([ParkedWatch.seeking]). */
    FINDING,

    /** The dash or the Pod is connected, and the GPS says nothing that the recorder can use. */
    SEARCHING,
}

/**
 * The card "Onde estacionei": [point], how far it is ([meters]) and which way it is from true north ([bearing]), each null when not known, and how far the [compass] of the phone is to be trusted, null on a phone
 * that gives none. Where the screen points is not in it: that changes many times a second, and only the drawing reads it ([parkedArrow]). It is in no text. [near] is the bike close by, by a good reading alone.
 */
internal class ParkedCard(
    val says: ParkedSays, val point: TripParked? = null, val meters: Int? = null, val bearing: Float? = null, val compass: CompassSays? = CompassSays.GOOD,
    val near: Boolean = false,
) {
    /** A light goes round the dial: the place of the phone is being looked for, by the rider's tap or by itself. */
    val seeking: Boolean get() = says == ParkedSays.LOOKING || says == ParkedSays.FINDING

    /** The compass is off where there would be an arrow: the rider is told how to set it. */
    val poor: Boolean get() = bearing != null && compass != null && compass != CompassSays.GOOD
}

/** The point as it was read from its file: there is none when [point] is null, which is not the same as not read yet. */
internal class ParkedRead(val point: TripParked?)

/**
 * What the phone says while the card is on show: the last reading of the GPS, the time of now on the clock of the readings, and how far the [compass] is to be trusted, null on a phone that gives none; and whether
 * the card said the last time that the bike is close by ([wasNear]).
 */
internal class ParkedSight(
    val fix: TripFix? = null, val nowMs: Long = 0, val compass: CompassSays? = CompassSays.GOOD, val wasNear: Boolean = false, val seeking: Boolean = false,
)

/** Keeps whether the bike was close by from one reading to the next: a card that says nothing of how far it is changes nothing. */
internal class ParkedNear {
    private var was = false

    /** The next card, which [card] makes by being told whether the last one that said how far had the bike close by. */
    fun next(card: (wasNear: Boolean) -> ParkedCard): ParkedCard = card(was).also { if (it.meters != null) was = it.near }
}

/**
 * The drawing of the card: the dial that a light goes round while the place of the phone is looked for; the bike itself close by; far, the compass that turns, or its "?" when it is not to be trusted at all; and the compass standing still with no way to point at (no good reading, a phone
 * with no compass, no point, connected).
 */
internal enum class ParkedFace { STILL, SEEKING, NEAR, TURNING, UNSURE }

internal fun parkedFace(card: ParkedCard): ParkedFace = when {
    card.near -> ParkedFace.NEAR
    card.seeking -> ParkedFace.SEEKING
    card.bearing == null || card.compass == null -> ParkedFace.STILL
    card.compass == CompassSays.WRONG -> ParkedFace.UNSURE
    else -> ParkedFace.TURNING
}

/** Which way the arrow points, clockwise from the top of the screen, for a bike at [bearing] with that top pointing at [heading], both from true north; null with either not known. */
internal fun parkedArrow(bearing: Float?, heading: Float?): Float? = if (bearing == null || heading == null) null else TripParkedLook.turn(bearing - heading)

/** Which way the bike is, for who does not see the arrow. */
internal enum class ParkedSide { AHEAD, RIGHT, BEHIND, LEFT }

/** How the tap on "update" ends. */
internal enum class ParkedUpdate { SAVED, NOT_USED, NO_PERMISSION, LOCATION_OFF, NO_FIX, NOT_SAVED, STOPPED }

/** The rules of the card "Onde estacionei", apart from the screen. */
internal object TripParkedLook {
    /** Closer than this to the bike, or than the error of the reading when that is more, a direction says nothing. */
    private const val NEAR_M = 15f

    /** How much farther than it came a bike that is close by has to be to be so no more, so that readings about the limit do not change the drawing each time. */
    private const val NEAR_SLACK_M = 5f

    /** A compass that wavers by less than this is left where it is. */
    private const val STILL_DEGREES = 3f

    /** How much of each new reading of the compass is taken. */
    private const val TAKEN = 0.5f

    /** Under this length, the top and the back of the phone together point nowhere on the ground. */
    private const val LEAST_FLAT = 0.25f

    private const val FULL_TURN = 360f
    private const val QUARTER = 90f
    private const val EIGHTH = 45f
    private const val METRES_PER_KM = 1_000
    private const val FEET_PER_METRE = 3.28084
    private const val MOST_FEET = 1_000

    /** The room that the words need beside the dial and the two buttons at the usual size of letters, and what these and the gaps take. */
    private const val LEAST_WORDS_DP = 110f
    private const val BESIDE_DP = 170f

    /**
     * From when the card is on the main screen, by what [projection] says, on [com.reau.app.util.MonotonicClock]: 0 is at once, null is not as it stands. There with the projection off, and with no panel to connect to (the
     * server for the browser alone, and the wallpaper mode). Else not while it is coming up, nor with the dash or the Pod connected (a Pod on its clock is still there), and again once the panel that had connected has been
     * gone for [PANEL_GONE_MS], as with the bike parked and the rider walking away before REau turns itself off: a short loss does not make it blink. The projection says all of it, so a screen made anew has the same
     * answer.
     */
    fun shownFromMs(projection: Projection): Long? {
        val noPanel = !projection.podMode && (projection.networkServer || projection.card)
        val connected = if (projection.podMode) projection.podWasReady else projection.dashWasReady
        val gone = connected && !projection.podOnClock
        val goneAtMs = if (projection.podMode) projection.podLostAtMs else projection.dashGoneAtMs
        return when {
            projection.phase == Phase.STOPPED || noPanel -> 0
            !gone -> null
            else -> goneAtMs?.plus(PANEL_GONE_MS)
        }
    }

    /**
     * What the card says of a connected bike while the recorder is at it: that it keeps the point by itself, only while it is putting points there, or that it looks for the GPS. Null when nothing can be promised:
     * not [linked], something in the way, the recording not under way, or the trip under way erased.
     */
    fun kept(linked: Boolean, status: TripStatus): ParkedSays? {
        if (!linked || status.hindrance != null || status.placeDropped) return null
        return when (status.moment) {
            TripMoment.READY, TripMoment.MOVING, TripMoment.STANDING -> ParkedSays.AUTO
            TripMoment.SEARCHING -> ParkedSays.SEARCHING
            TripMoment.OFF, TripMoment.WAITING, TripMoment.FAILED -> null
        }
    }

    /**
     * The card for the point as [read], with the rider's tap under way ([looking]) or not, and what the phone says ([sight]). A reading that is old or unsure of itself ([TripRules.isGood]) says nothing, and with the bike
     * [linked] neither how far nor which way is told.
     */
    fun card(read: ParkedRead?, looking: Boolean, linked: Boolean, status: TripStatus, sight: ParkedSight): ParkedCard {
        val point = read?.point
        val kept = kept(linked, status)
        return when {
            looking -> ParkedCard(ParkedSays.LOOKING, point)
            kept != null -> ParkedCard(kept, point)
            point == null -> ParkedCard(if (read == null) ParkedSays.LOADING else ParkedSays.NOTHING)
            else -> seen(point, linked, sight)
        }
    }

    /** The card of a [point] with how far and which way it is, when the phone says enough for that. */
    private fun seen(point: TripParked, linked: Boolean, sight: ParkedSight): ParkedCard {
        val fix = sight.fix?.takeIf { !linked && TripRules.isGood(it, sight.nowMs) }
            ?: return ParkedCard(if (sight.seeking && !linked) ParkedSays.FINDING else ParkedSays.POINT, point)
        val meters = point.metersFrom(fix)
        val limit = maxOf(NEAR_M, fix.errorM ?: NEAR_M)
        val far = meters > if (sight.wasNear) limit + NEAR_SLACK_M else limit
        val bearing = if (far) point.bearingFrom(fix).toFloat() else null
        return ParkedCard(ParkedSays.POINT, point, meters.roundToInt(), bearing, sight.compass, near = !far)
    }

    /** [degrees] from 0 to under 360. */
    fun turn(degrees: Float): Float = ((degrees % FULL_TURN) + FULL_TURN) % FULL_TURN

    /**
     * Where the top of the screen points from magnetic north, in degrees, by the rotation matrix of the phone ([matrix], 3 by 3, from the phone to east, north and up) and by how the screen is turned ([quarters] of a
     * turn, as Android's Surface.ROTATION_*). The top of the screen and the back of the phone are added: lying flat the first tells the way, held upright the second, and in between they agree. Null when they point
     * nowhere on the ground.
     */
    fun heading(matrix: FloatArray, quarters: Int): Float? {
        // The top of the screen in the phone's own axes: +y, +x, -y and -x, by the quarters it is turned.
        val (x, y) = when (quarters) {
            1 -> 1 to 0
            2 -> 0 to -1
            QUARTERS_LEFT -> -1 to 0
            else -> 0 to 1
        }
        val east = x * matrix[0] + y * matrix[1] - matrix[2]
        val north = x * matrix[3] + y * matrix[4] - matrix[5]
        if (hypot(east, north) < LEAST_FLAT) return null
        return turn(Math.toDegrees(atan2(east, north).toDouble()).toFloat())
    }

    /** The compass at [now], after it said [before]: eased the short way round, and left alone while it only wavers. */
    fun eased(before: Float?, now: Float): Float {
        if (before == null) return now
        val step = turn(now - before + FULL_TURN / 2) - FULL_TURN / 2
        return if (abs(step) < STILL_DEGREES) before else turn(before + step * TAKEN)
    }

    /** The quarter that the arrow at [degrees] points into. */
    fun side(degrees: Float): ParkedSide = ParkedSide.entries[(turn(degrees + EIGHTH) / QUARTER).toInt() % ParkedSide.entries.size]

    /** [meters] as the rider reads it: metres or feet while it is near, kilometres or miles from then on. */
    fun distance(numbers: TripNumbers, meters: Int): String {
        val near = if (numbers.miles) meters * FEET_PER_METRE < MOST_FEET else meters < METRES_PER_KM
        return if (near) numbers.height(meters) else numbers.distance(meters.toLong())
    }

    /** Whether the buttons go under the words: in a card [widthDp] wide, with letters [fontScale] times their size, the words would have too little room beside them. */
    fun stacked(widthDp: Float, fontScale: Float): Boolean = widthDp - BESIDE_DP < LEAST_WORDS_DP * fontScale

    private const val QUARTERS_LEFT = 3

    /** How long the panel has to have been gone for the card to come back. */
    const val PANEL_GONE_MS = 30_000L
}

/** What keeps the phone's place from being asked for the card, if anything does. */
internal fun parkedBlocker(useLocation: Boolean, fine: Boolean, locationOn: Boolean): ParkedUpdate? = when {
    !useLocation -> ParkedUpdate.NOT_USED
    !fine -> ParkedUpdate.NO_PERMISSION
    !locationOn -> ParkedUpdate.LOCATION_OFF
    else -> null
}

/** Asks for the place of now and keeps it. With no good reading, or with a file that cannot be written, the point that was there stays. */
internal suspend fun parkedUpdate(fresh: suspend () -> TripFix?, keep: suspend (TripFix) -> Boolean): ParkedUpdate {
    val fix = fresh() ?: return ParkedUpdate.NO_FIX
    return if (keep(fix)) ParkedUpdate.SAVED else ParkedUpdate.NOT_SAVED
}
