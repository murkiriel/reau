package com.reau.app.pod

import com.reau.app.aa.NavGuidance
import com.reau.app.dash.nav.AaManeuvers
import com.reau.app.dash.nav.DrivingSide
import com.reau.app.dash.nav.NextManeuverGate
import com.reau.app.dash.protocol.DashCommands
import java.time.LocalTime

/**
 * What the bottom line of the navigation screen shows. [TOTAL_DISTANCE] and [ARRIVAL_TIME] are the two seen on the wire. [REMAINING_TIME]
 * is EXPERIMENTAL: on the wire a zero in the third byte is the time of arrival, so the pod may draw a duration as a clock time; the bench (E5) decides.
 */
enum class PodBottomMode { TOTAL_DISTANCE, ARRIVAL_TIME, REMAINING_TIME }

/**
 * How the proximity band (the high nibble of byte 6 of the navigation frame) is made. [LONG_RAMP] is the table seen on the wire (and the one the pod's own
 * photographs fit), and the default. [OFF] is always 0, which a pod also takes. A third table, the one that lit the band only in the last 10 m, was seen
 * contradicted by the wire and by photographs of a pod, and was taken out.
 *
 * What the pod draws for the bands 5 and 6 (more than 100 m) is still to be checked on a pod (E5).
 */
enum class PodProximityTable {
    /** Always 0. */
    OFF,

    /** The whole approach: 4 to 20 m, 3 to 40, 2 to 60, 1 to 80, 0 to 100, 6 to 500, 5 beyond. */
    LONG_RAMP;

    /** The band for a maneuver [meters] away. */
    fun band(meters: Int): Int = when (this) {
        OFF -> 0
        LONG_RAMP -> when {
            meters <= 20 -> 4
            meters <= 40 -> 3
            meters <= 60 -> 2
            meters <= 80 -> 1
            meters <= 100 -> 0
            meters <= 500 -> 6
            else -> 5
        }
    }
}

/** What the adapter reads from the rider's settings and the phone, once per screen ([PodNavAdapter] takes it as a function so a change counts at once). */
data class PodNavOptions(
    val drivingSide: DrivingSide = DrivingSide.RIGHT_HAND,
    val night: Boolean = false,
    /** The time of arrival goes as 1..12 with an AM/PM flag: the phone's own setting ([PodClockFormat.ofPhone]), read by whoever builds the options. */
    val twelveHour: Boolean = false,
    val imperial: Boolean = false,
    val bottom: PodBottomMode = PodBottomMode.TOTAL_DISTANCE,
    val proximity: PodProximityTable = PodProximityTable.LONG_RAMP,
    /** The phone has been without a network for a while: the recalculating icon is the "no data" one. */
    val noNetwork: Boolean = false,
    /** The phone's battery in percent, -1 when not known; 1 to 10 turns the waiting screens into the low-battery icon. */
    val batteryPercent: Int = -1,
    /** The heading in degrees: with no route, the compass shows it. Null (the default) shows nothing with no route. */
    val headingDegrees: Float? = null,
    /** Bytes 8 to 10 of the navigation frame; experimental when not the default. */
    val layout: PodNavLayout = PodNavLayout.FILLER,
    /** EXPERIMENTAL: the generic 0x2B/0x2C as the small arrow of keep left and right, which nothing shows a pod draws. */
    val genericKeepArrows: Boolean = false,
)

/**
 * Android Auto's guidance ([NavGuidance]) as what the pod shows ([PodScreen]). One rule per case:
 * - A route that is going: the maneuver's icon, its distance, the small arrow of the maneuver after the next when it is within 500 m ([NextManeuverGate],
 *   with its hysteresis, reset with each route), and the bottom line the rider chose. A distance that is not known, after the first one, is 0 m with no proximity band.
 * - Recalculating: the status screen, whose icon is the low battery (1 to 10 %), else no data (no network), else the recalculating one.
 * - A route that is announced and whose maneuver has no distance yet (the status "active" comes first, then the icon, and the distance some seconds later, or never: Google
 *   Maps sends none for the departure): no navigation screen, as if the route had not begun (the pod's clock, or the status screen that was running). The pod's frame cannot say
 *   "distance unknown" (a zero is "0 m"), so the first frame the pod gets of the route is a maneuver with a real distance, never an arrow at an invented 0 m, and it waits for as
 *   long as the distance does not come. This holds only before the first real maneuver of a route: once one was shown, a passing guidance with no distance is still drawn (0 m, no
 *   band), and one with neither type nor distance is a maneuver with no icon (the next rule), whose arrow that was held stays for [HOLD_MS]. A route that ended for good (the wait of
 *   [WAIT_MS] over) or a [reset] starts the count again.
 * - A maneuver with no icon (unknown, 43 to 45): the last icon drawn is held for [HOLD_MS] with the new distances; after that the unknown icon, so an arrow
 *   that is not true never stays for ever.
 * - A route that has just ended (or that Android Auto says "inactive" about, which is how a recalculation reaches us): the status screen for [WAIT_MS],
 *   then the compass if there is a heading, else the pod's clock.
 * - A route that never was: the compass or the clock.
 *
 * It keeps the state of the route (whether it is going, the held icon, the gate); [screen] feeds it a guidance and [refresh] asks again for the same one
 * at a later time (the holds end with the clock, not with a new guidance). Not for several threads.
 */
class PodNavAdapter(
    private val clockMs: () -> Long,
    private val wallClock: () -> LocalTime = { LocalTime.now() },
    private val options: () -> PodNavOptions = { PodNavOptions() },
) {
    private var last: NavGuidance = NavGuidance.INACTIVE
    private var routeGoing = false
    private var inactiveSinceMs = NEVER
    private var heldIcon = NO_ICON
    private var heldAtMs = NEVER
    private var nextOn = false

    /** Whether a real maneuver was shown in this route (see the class's rules): before it, a guidance with no icon and no distance is no route yet. */
    private var maneuverSeen = false

    /** Forgets the route and everything held of it (a new ride with the same adapter). */
    fun reset() {
        last = NavGuidance.INACTIVE
        routeGoing = false
        inactiveSinceMs = NEVER
        heldIcon = NO_ICON
        heldAtMs = NEVER
        nextOn = false
        maneuverSeen = false
    }

    /** The screen for [guidance]: note it, then decide. */
    fun screen(guidance: NavGuidance): PodScreen {
        val now = clockMs()
        // A route that went quiet for the whole wait is over: the next one starts with no maneuver seen.
        if (guidance.active && inactiveSinceMs != NEVER && now - inactiveSinceMs >= WAIT_MS) maneuverSeen = false
        if (guidance.active && !noManeuverYet(guidance, maneuverSeen)) {
            if (!guidance.rerouting) maneuverSeen = true
            routeGoing = true
            inactiveSinceMs = NEVER
            noteIcon(guidance, now)
            if (guidance.distanceToManeuverMeters >= 0) nextOn = NextManeuverGate.shown(guidance.distanceToManeuverMeters, nextOn)
        } else if (routeGoing) {
            routeGoing = false
            inactiveSinceMs = now
            nextOn = false
        }
        last = guidance
        return decide(guidance, now)
    }

    /** The screen for the last guidance at the time now (for the holds that end with time). */
    fun refresh(): PodScreen = decide(last, clockMs())

    private fun noteIcon(g: NavGuidance, now: Long) {
        if (g.rerouting) return
        val icon = PodManeuverMap.iconFor(g.maneuverType, g.roundaboutExitNumber, options().drivingSide) ?: return
        heldIcon = icon
        heldAtMs = now
    }

    private fun decide(g: NavGuidance, now: Long): PodScreen {
        val o = options()
        return when {
            g.active && g.rerouting -> PodScreen.Status(waitingIcon(o), o.night)
            g.active && !noManeuverYet(g, maneuverSeen) -> navScreen(g, now, o)
            inactiveSinceMs != NEVER && now - inactiveSinceMs < WAIT_MS -> PodScreen.Status(waitingIcon(o), o.night)
            o.headingDegrees != null -> PodScreen.Compass(PodCompass.ofHeading(o.headingDegrees), o.night)
            else -> PodScreen.Clock
        }
    }

    private fun waitingIcon(o: PodNavOptions): Int = when {
        o.batteryPercent in 1..LOW_BATTERY_MAX -> PodManeuverMap.LOW_BATTERY
        o.noNetwork -> PodManeuverMap.NO_DATA
        else -> PodManeuverMap.RECALCULATING
    }

    private fun navScreen(g: NavGuidance, now: Long, o: PodNavOptions): PodScreen.Nav {
        val own = PodManeuverMap.iconFor(g.maneuverType, g.roundaboutExitNumber, o.drivingSide)
        val icon = own ?: heldIcon.takeIf { it != NO_ICON && heldAtMs != NEVER && now - heldAtMs <= HOLD_MS } ?: PodManeuverMap.UNKNOWN
        val meters = g.distanceToManeuverMeters
        val next = if (nextOn && g.nextManeuverType >= 0) {
            PodManeuverMap.nextIconFor(g.nextManeuverType, g.nextRoundaboutExit, o.drivingSide, o.genericKeepArrows)
        } else {
            null
        }
        return PodScreen.Nav(
            icon = icon,
            distance = PodProtocol.distanceOf(meters, o.imperial),
            proximity = if (meters < 0) 0 else o.proximity.band(meters),
            night = o.night,
            next = next ?: PodScreen.NO_NEXT,
            bottom = bottomOf(g, o),
            layout = o.layout,
        )
    }

    private fun bottomOf(g: NavGuidance, o: PodNavOptions): PodBottom = when (o.bottom) {
        PodBottomMode.TOTAL_DISTANCE ->
            if (g.distanceRemainingMeters < 0) PodBottom.None else PodBottom.Total(PodProtocol.distanceOf(g.distanceRemainingMeters, o.imperial))
        PodBottomMode.ARRIVAL_TIME -> arrival(g, o.twelveHour)
        PodBottomMode.REMAINING_TIME -> remaining(g)
    }

    /** The time of arrival from the text Android Auto gives; else the time now plus the time left; else nothing. */
    private fun arrival(g: NavGuidance, twelveHour: Boolean): PodBottom {
        val digits = DashCommands.etaDigits(g.estimatedTimeAtArrival)
        return when {
            digits != null -> PodBottom.Arrival(digits.substring(0, 2).toInt(), digits.substring(2).toInt(), twelveHour)
            g.timeToArrivalSeconds < 0 -> PodBottom.None
            else -> wallClock().plusSeconds(g.timeToArrivalSeconds + HALF_MINUTE_S).let { PodBottom.Arrival(it.hour, it.minute, twelveHour) }
        }
    }

    /** The time left: the seconds Android Auto gives, else the ones the time of arrival says (some navigation apps give only that), rounded to the minute. */
    private fun remaining(g: NavGuidance): PodBottom {
        val seconds = g.timeToArrivalSeconds.takeIf { it >= 0 } ?: AaManeuvers.remainingFromEta(g.estimatedTimeAtArrival, wallClock()) ?: return PodBottom.None
        val minutes = ((seconds + HALF_MINUTE_S) / SECONDS_PER_MINUTE).coerceAtMost(MAX_MINUTES)
        return PodBottom.Remaining((minutes / MINUTES_PER_HOUR).toInt(), (minutes % MINUTES_PER_HOUR).toInt())
    }

    companion object {
        /** How long the last icon is held when the maneuver has none. */
        const val HOLD_MS = 10_000L

        /** How long the status screen stays after the route goes quiet (Android Auto's recalculations last 1 to 7 s). */
        const val WAIT_MS = 8_000L

        private const val LOW_BATTERY_MAX = 10
        private const val NEVER = -1L
        private const val NO_ICON = -1
        private const val HALF_MINUTE_S = 30L
        private const val SECONDS_PER_MINUTE = 60L
        private const val MINUTES_PER_HOUR = 60L
        private const val MAX_MINUTES = 255L * MINUTES_PER_HOUR + 59
    }
}

/**
 * Whether [g] is announced as active and has no distance to its maneuver: there is nothing true to draw on a navigation screen yet, whatever the icon says. The frame of the pod has
 * no way to say "distance unknown" (only a value and a unit, and a zero is "0 m"), so the screen waits for the distance, as long as it takes (Waze sent it 16 s late, and Google
 * Maps sends none for the departure). Only before the first real maneuver of the route ([seen] false): after it, a passing guidance with no distance keeps being drawn (0 m, no band).
 */
private fun noManeuverYet(g: NavGuidance, seen: Boolean): Boolean = !seen && g.active && !g.rerouting && g.distanceToManeuverMeters < 0
