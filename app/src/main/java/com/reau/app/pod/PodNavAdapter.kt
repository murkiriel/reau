package com.reau.app.pod

import com.reau.app.aa.NavGuidance
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType
import com.reau.app.dash.nav.AaManeuvers
import com.reau.app.dash.nav.ArrivalClock
import com.reau.app.dash.nav.DrivingSide
import com.reau.app.dash.nav.NextManeuverGate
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
 *   with its hysteresis, reset with each route), and the bottom line the rider chose. A distance of 0 is a distance (the turn is here, band 4).
 * - Recalculating: the status screen, whose icon is the low battery (1 to 10 %), else no data (no network), else the recalculating one.
 * - A departure at 0 m is a departure with no distance yet: right after a recalculation (and with a route asked for over another) Google Maps shows "0" with no meters for the departure, about 1.5 s
 *   before the first maneuver, and the receiver reads it as 0 because a count had begun. It also forgets the distances seen (what came with that departure until then was the count of the route
 *   left behind), so the rule below applies and the pod stays on the recalculating screen. A 0 m at any other maneuver, the arrival ones included, is a distance.
 * - A new maneuver that still says the distance of the one before (or a recalculated route the distance of the one left behind) says no distance until its own comes or that one is said again ([settled]), for
 *   [PodDistanceWait.LIMIT_MS] at most: the rule below for a distance that is not known then keeps the pod on the previous screen, so a new arrow is never drawn with an old distance while the new one is on its way.
 * - A distance that is not known is never drawn as 0 m (a test key that sent it as 0 m was tried on a real pod and taken out): the pod's frame cannot say "unknown" (a zero is "0 m"). It happens when the distance has not come yet (Waze sent it 16 s
 *   late; Google Maps sends none for the departure) or when it goes missing:
 *   - Before any distance was seen in this route, or after the route ended, after a recalculation or after the arrival (each of them forgets the distances seen): no navigation
 *     screen, as if the route had not begun (the pod's clock or compass, or the status screen that was running), for as long as the distance does not come. The first frame of a
 *     route, of a new one right after an arrival and of one after a recalculation is a maneuver with a real distance.
 *   - After a distance was seen in this route: the same maneuver (the same icon as the last screen with a distance) keeps the last known distance, and another maneuver sends no new
 *     frame, so the pod stays on the previous screen, which the session repeats each second (so the pod's watchdog of about 5 s keeps being fed). Both end after [HOLD_MS] with no
 *     distance, so a stale arrow or distance never stays for ever: the pod's clock or compass comes then.
 * - A maneuver with a distance and no icon (unknown, 51 on): the last icon drawn is held for [HOLD_MS]; after that the unknown icon, so an arrow that is not true never stays for ever. Not
 *   across a recalculation or a route's end: the arrow of the route left behind is not the new one's.
 * - A route that has just ended (or that Android Auto says "inactive" about, which is how a recalculation reaches us): the status screen for [WAIT_MS],
 *   then the compass if there is a heading, else the pod's clock. Not after an arrival (the last screen was an arrival maneuver [ARRIVED_M] or less away, or the route ended at its destination with the
 *   arrival never said, [atDestination]): the rider got there, nothing is being recalculated, so the compass or the clock comes at once, with no status screen.
 * - After a route has ended, an active guidance with no maneuver type at all (a position that comes alone, a moment after the "inactive") is not a route coming back: it is ignored, as if
 *   it had not come, so it neither shows the unknown icon at 0 m nor starts the status wait again. A new route announces its maneuver type first, and that is shown at once.
 * - A route that never was: the compass or the clock.
 *
 * It keeps the state of the route (whether it is going, the held icon, the gate, the last distance known); [screen] feeds it a guidance and [refresh] asks again for the same one
 * at a later time (the holds end with the clock, not with a new guidance). Not for several threads.
 */
@Suppress("TooManyFunctions") // the route's one state and the small steps of each rule (the distance kept, the icon held, the bottom line), which share it
class PodNavAdapter(
    private val clockMs: () -> Long,
    private val wallClock: () -> LocalTime = { LocalTime.now() },
    private val options: () -> PodNavOptions = { PodNavOptions() },
) {
    private var last: NavGuidance = NavGuidance.INACTIVE
    private val wait = PodDistanceWait()
    private var routeGoing = false

    /** The route ended and nothing of a new one has come since (no active guidance, no recalculation): an active guidance with no maneuver type is then a stray position. */
    private var routeEnded = false
    private var inactiveSinceMs = NEVER
    private var heldIcon = NO_ICON
    private var heldAtMs = NEVER
    private var nextOn = false

    /** The last screen of this route that had a real distance, with what it was made of; null before one, and after the route ended, a recalculation or the arrival. */
    private var known: Known? = null

    /** Whether the last screen with a distance was an arrival maneuver [ARRIVED_M] or less away: the route's end that follows is the rider's arrival, not a lost route. */
    private var arrived = false

    /** Whether the distance to a turn has gone down on this route: by then the app has said how far the destination is, if it says that at all. */
    private var cameNearer = false

    private class Known(val icon: Int, val meters: Int, val total: Int, val atMs: Long, val screen: PodScreen.Nav) {
        /** The screen as it was sent, its distances in the unit of now: the rider may have changed it since. */
        fun screen(imperial: Boolean): PodScreen.Nav = screen.copy(
            distance = PodProtocol.distanceOf(meters, imperial),
            bottom = if (screen.bottom is PodBottom.Total) PodBottom.Total(PodProtocol.distanceOf(total, imperial)) else screen.bottom,
        )
    }

    /** Forgets the route and everything held of it (a new ride with the same adapter). */
    fun reset() {
        routeEnded = false
        last = NavGuidance.INACTIVE
        routeGoing = false
        inactiveSinceMs = NEVER
        heldIcon = NO_ICON
        heldAtMs = NEVER
        nextOn = false
        known = null
        arrived = false
        cameNearer = false
        wait.reset()
    }

    /** The screen for [said]: note it, then decide. */
    fun screen(said: NavGuidance): PodScreen {
        val now = clockMs()
        val guidance = read(said, now)
        // A position that comes alone after the route's end is no route: it is taken as the "inactive" that went before (nothing changes, the wait is not started over).
        if (strayAfterTheEnd(guidance)) return screen(NavGuidance.INACTIVE)
        forgetBefore(guidance)
        if (guidance.active && !withheld(guidance)) {
            routeGoing = true
            inactiveSinceMs = NEVER
            noteIcon(guidance, now)
            if (guidance.distanceToManeuverMeters >= 0) nextOn = NextManeuverGate.shown(guidance.distanceToManeuverMeters, nextOn)
        } else if (routeGoing) {
            routeGoing = false
            // After an arrival there is no status screen to wait on: the end of the route is the rider's, not a recalculation (any other end keeps the wait).
            inactiveSinceMs = if (arrived) NEVER else now
            nextOn = false
            routeEnded = true
        }
        // The route's end took what it needed of the arrival: a later route with no distance yet waits like any other.
        if (!guidance.active) arrived = false
        last = guidance
        val screen = decide(guidance, now)
        // A navigation screen made of a guidance that says its distance (a recalculation is no navigation screen).
        if (screen is PodScreen.Nav && guidance.active && guidance.distanceToManeuverMeters >= 0) noteDistance(guidance, screen, now)
        return screen
    }

    /**
     * [g] as it is taken: a departure at 0 m says no distance, and the distances seen before it are not its own; a distance that is still the old maneuver's says none either, and the last screen with a
     * distance is then held from now.
     */
    private fun read(g: NavGuidance, now: Long): NavGuidance {
        val before = wait.said
        // A route that ends at its destination, or while an arrival a few metres away waits for its distance, ends there: no recalculating screen, one already going on included.
        if (!g.active && (wait.awaitingArrival || atDestination(before))) {
            arrived = true
            inactiveSinceMs = NEVER
        }
        cameNearer = g.active && (cameNearer || g.distanceToManeuverMeters in 0 until before.distanceToManeuverMeters)
        val waiting = wait.holds(g, now)
        val departing = g.active && g.maneuverType == DEPART_TYPE && g.distanceToManeuverMeters == 0
        if (departing) known = null else if (waiting) known = known?.let { Known(it.icon, it.meters, it.total, now, it.screen) }
        return if (departing || waiting) g.copy(distanceToManeuverMeters = -1) else g
    }

    /**
     * Whether a route that ends after [said] ends at its destination. Android Auto often never says the arrival: the route ends with its last turn still on. It is there with [THERE_M] or less to go; with an
     * app that says neither that nor the time of arrival, it is there with the last turn [LAST_TURN_M] or less away, unless it has only begun. In the recorded rides, a recalculation that ends the route and
     * begins another came with 890 m to go at least.
     */
    private fun atDestination(said: NavGuidance): Boolean = when {
        said.rerouting || said.maneuverType < 0 -> false
        said.distanceRemainingMeters >= 0 -> said.distanceRemainingMeters <= THERE_M
        said.estimatedTimeAtArrival.isNotEmpty() -> false
        else -> cameNearer && said.distanceToManeuverMeters in 0..LAST_TURN_M
    }

    /** The end of a route and a recalculation forget the distances seen and the arrow held: what comes next starts with none. */
    private fun forgetBefore(g: NavGuidance) {
        if (!g.active || g.rerouting) {
            known = null
            heldIcon = NO_ICON
        }
        if (g.active && g.rerouting) arrived = false
    }

    /**
     * Whether [g] is a position that comes alone after the route ended: active again with no maneuver type at all (what the receiver delivers for a position message that follows the
     * "inactive", which dropped the type). Any other active guidance (a maneuver type, or a recalculation) is a route coming, and ends the "route ended".
     */
    private fun strayAfterTheEnd(g: NavGuidance): Boolean {
        if (!routeEnded || !g.active) return false
        if (g.rerouting || g.maneuverType >= 0) {
            routeEnded = false
            return false
        }
        return true
    }

    /** A distance was shown: it is what a later guidance with none keeps, unless this was the arrival (the next route starts with none). */
    private fun noteDistance(g: NavGuidance, screen: PodScreen.Nav, now: Long) {
        arrived = screen.icon in ARRIVAL_ICONS && g.distanceToManeuverMeters <= ARRIVED_M
        known = if (arrived) null else Known(screen.icon, g.distanceToManeuverMeters, g.distanceRemainingMeters, now, screen)
    }

    /** Whether [g] is an active guidance that says no distance when none was seen in this route: nothing true to draw on a navigation screen, whatever its icon says. */
    private fun withheld(g: NavGuidance): Boolean = g.active && !g.rerouting && g.distanceToManeuverMeters < 0 && known == null

    /** What the phone says of the route when [screen] is what the last guidance gave: it changes nothing of what the Pod gets. */
    fun routeOf(screen: PodScreen): PodRoute = when {
        screen is PodScreen.Nav -> PodRoute.ARROWS
        // The Pod says that a route is being recalculated, and goes on saying it until the new distance comes: no other words for as long.
        screen is PodScreen.Status -> PodRoute.NONE
        last.active && !stillArriving() -> PodRoute.WAITING_DISTANCE
        else -> PodRoute.NONE
    }

    /** Whether the rider got there and the last guidance is still that arrival (or names no maneuver): no distance is waited for. A route that goes on to another maneuver does wait. */
    private fun stillArriving(): Boolean {
        if (!arrived) return false
        val icon = PodManeuverMap.iconFor(last.maneuverType, last.roundaboutExitNumber, options().drivingSide)
        return icon == null || icon in ARRIVAL_ICONS
    }

    /** How long a new maneuver still waits for its distance, for the loop to come back at that moment; null when none waits. */
    fun waitLeftMs(): Long? = wait.leftMs(clockMs())

    /** The screen now that the distance of the last guidance is to be taken as its maneuver's own ([com.reau.app.aa.SettledDistance]): no wait for it goes on. */
    fun settled(): PodScreen {
        wait.settle()
        return screen(wait.said)
    }

    /** The screen for the last guidance at the time now (for the holds that end with time). */
    fun refresh(): PodScreen {
        val now = clockMs()
        return if (wait.expired(now)) screen(wait.said) else decide(last, now)
    }

    private fun noteIcon(g: NavGuidance, now: Long) {
        if (g.rerouting) return
        val icon = PodManeuverMap.iconFor(g.maneuverType, g.roundaboutExitNumber, options().drivingSide) ?: return
        heldIcon = icon
        heldAtMs = now
    }

    private fun decide(g: NavGuidance, now: Long): PodScreen {
        val o = options()
        val kept = if (g.active && !g.rerouting && g.distanceToManeuverMeters < 0) keptScreen(g, now, o) else null
        return when {
            g.active && g.rerouting -> PodScreen.Status(waitingIcon(o), o.night)
            g.active && g.distanceToManeuverMeters >= 0 -> navScreen(g, now, o, g.distanceToManeuverMeters)
            kept != null -> kept
            inactiveSinceMs != NEVER && now - inactiveSinceMs < WAIT_MS -> PodScreen.Status(waitingIcon(o), o.night)
            o.headingDegrees != null -> PodScreen.Compass(PodCompass.ofHeading(o.headingDegrees), o.night)
            else -> PodScreen.Clock
        }
    }

    /**
     * A guidance with no distance after one was seen in this route: the same maneuver as the last screen with a distance keeps that distance, another one leaves the pod on that
     * screen; null, for the idle screens, when none was seen or the last one is older than [HOLD_MS].
     */
    private fun keptScreen(g: NavGuidance, now: Long, o: PodNavOptions): PodScreen.Nav? {
        val k = known?.takeIf { now - it.atMs <= HOLD_MS } ?: return null
        return if (iconOf(g, now, o) == k.icon) navScreen(g, now, o, k.meters) else k.screen(o.imperial)
    }

    private fun waitingIcon(o: PodNavOptions): Int = when {
        o.batteryPercent in 1..LOW_BATTERY_MAX -> PodManeuverMap.LOW_BATTERY
        o.noNetwork -> PodManeuverMap.NO_DATA
        else -> PodManeuverMap.RECALCULATING
    }

    /** The icon of [g]: its own, else the held one while it is held, else the unknown one. */
    private fun iconOf(g: NavGuidance, now: Long, o: PodNavOptions): Int =
        PodManeuverMap.iconFor(g.maneuverType, g.roundaboutExitNumber, o.drivingSide)
            ?: heldIcon.takeIf { it != NO_ICON && heldAtMs != NEVER && now - heldAtMs <= HOLD_MS } ?: PodManeuverMap.UNKNOWN

    private fun navScreen(g: NavGuidance, now: Long, o: PodNavOptions, meters: Int): PodScreen.Nav {
        val icon = iconOf(g, now, o)
        val next = if (nextOn && g.nextManeuverType >= 0) {
            PodManeuverMap.nextIconFor(g.nextManeuverType, g.nextRoundaboutExit, o.drivingSide, o.genericKeepArrows)
        } else {
            null
        }
        return PodScreen.Nav(
            icon = icon,
            distance = PodProtocol.distanceOf(meters, o.imperial),
            proximity = o.proximity.band(meters),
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
        val digits = ArrivalClock.digits(g.estimatedTimeAtArrival, wallClock())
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

        /** The arrival maneuvers' icons, and how near the end of the route they are when the route is taken as arrived. */
        private val ARRIVAL_ICONS = setOf(PodManeuverMap.ARRIVE, PodManeuverMap.ARRIVE_LEFT, PodManeuverMap.ARRIVE_RIGHT)
        private const val ARRIVED_M = 20

        /** How far the destination, or the last turn when the destination is never said, can be when the route ends there. */
        private const val THERE_M = 200
        private const val LAST_TURN_M = 50
        private val DEPART_TYPE = NavigationType.DEPART.number
        private const val NEVER = -1L
        private const val NO_ICON = -1
        private const val HALF_MINUTE_S = 30L
        private const val SECONDS_PER_MINUTE = 60L
        private const val MINUTES_PER_HOUR = 60L
        private const val MAX_MINUTES = 255L * MINUTES_PER_HOUR + 59
    }
}
