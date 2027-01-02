package com.reau.app.trips

import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.PodAway
import com.reau.app.service.Projection

/** What Android lets REau know of the place. */
internal enum class PlaceAccess { NONE, APPROXIMATE, PRECISE }

/** What keeps the trips from being recorded although the rider asked for them; the page says it, the first in this order. */
internal enum class TripHindrance {
    NO_PERMISSION,

    /** Android gives a place blurred to some kilometres. */
    ONLY_APPROXIMATE,

    /** REau's own "Usar a localização" is off. */
    LOCATION_NOT_USED,

    /** The phone's Location is off. */
    PHONE_LOCATION_OFF,

    /** The phone is almost out of room. */
    NO_ROOM,

    /** The network server is on and REau looks for no dash: there is no bike. */
    SERVER_ONLY,

    /** The service that is running has no location type: Android fixes it when the service starts, by the permission of that moment. */
    TURN_ON_AGAIN,
}

/** What the dash or the Pod says of the phone being with the bike. */
internal enum class TripPanel {
    /** It is connected. */
    HERE,

    /** Nothing: it is yet to connect since Ligar, or it is a Pod on its clock, or gone from there. */
    SILENT,

    /** It was connected and is not: the bike was switched off, or the link alone fell. */
    GONE,
    ;

    companion object {
        /** By the [facts] of now, and by whether it was [seen] connected since Ligar. */
        fun of(facts: TripFacts, seen: Boolean): TripPanel = when {
            facts.linked -> HERE
            seen && !facts.podOnClock -> GONE
            else -> SILENT
        }
    }
}

/** What decides whether the GPS is listened to for the trips, each read where it lives: the settings, the phone and the projection. */
internal data class TripFacts(
    /** "Gravar os trajetos". */
    val wanted: Boolean = false,
    val useLocation: Boolean = true,
    val place: PlaceAccess = PlaceAccess.PRECISE,
    val phoneLocation: Boolean = true,
    val room: Boolean = true,
    val running: Boolean = false,
    val serviceLocates: Boolean = true,
    val serverOnly: Boolean = false,
    /** The dash or the Pod is connected now. */
    val linked: Boolean = false,
    /**
     * The Pod went back to its clock for lack of a route, which is also what it does when the bike is switched off; found missing since or not ([Projection.podAtRest]). A Pod lost with a route on is not, nor does it
     * become so when the route is over: the rider who ends it on the phone has most likely left the bike.
     */
    val podOnClock: Boolean = false,
    /** "Onde estacionei" is on: where the bike is left is kept. */
    val keepsSpot: Boolean = true,
    /** The session is the Pod's, as it was started: which place of the two it keeps. */
    val podMode: Boolean = false,
) {
    /** These facts with what [state] says of the projection. */
    fun with(state: Projection): TripFacts = copy(
        running = state.phase == Phase.RUNNING,
        serverOnly = state.networkServer && !state.podMode && !state.card,
        linked = state.phase == Phase.RUNNING && if (state.podMode) state.podLinked else state.dash == DashLink.READY,
        podOnClock = state.podAtRest,
        podMode = state.podMode,
    )
}

/**
 * When the GPS is on for the trips: while REau projects with the dash or the Pod connected, and, with them gone, while the bike moves and for a while more (not while something moves that may not be the bike:
 * [TripBoundary]). Otherwise it is off, and so it is with the switch off, or with anything of [TripHindrance] in the way.
 */
internal object TripGpsRule {
    /**
     * How long the GPS stays on with the panel gone and the bike standing, and after Ligar for a panel that does not come. Longer than [TripRules.ALONE_MS]: a bike that leaves after that is still seen, and the way it
     * makes until its panel is back is not lost.
     */
    const val QUIET_MS = 8 * 60_000L

    /**
     * The same with the Pod on its clock, when a ride with no route and a bike switched off look alike: the hour after which REau turns itself off with the Pod gone. With "Sem limite" picked, or the Pod connected,
     * REau stays on past it and the GPS does not, for the battery: a bike that leaves after a longer stop is seen from the next sign of the rider on (a route, a touch on REau, a call), or from the Pod connecting.
     */
    const val ON_CLOCK_MS = PodAway.ON_CLOCK_STOP_MS

    fun hindrance(facts: TripFacts): TripHindrance? = when {
        facts.place == PlaceAccess.NONE -> TripHindrance.NO_PERMISSION
        facts.place == PlaceAccess.APPROXIMATE -> TripHindrance.ONLY_APPROXIMATE
        !facts.useLocation -> TripHindrance.LOCATION_NOT_USED
        !facts.phoneLocation -> TripHindrance.PHONE_LOCATION_OFF
        !facts.room -> TripHindrance.NO_ROOM
        facts.running && facts.serverOnly -> TripHindrance.SERVER_ONLY
        facts.running && !facts.serviceLocates -> TripHindrance.TURN_ON_AGAIN
        else -> null
    }

    /** Whether to listen to the GPS, [quietMs] after the last sign of a ride: Ligar, the panel connected, or the bike moving. */
    fun wantsGps(facts: TripFacts, quietMs: Long): Boolean =
        facts.wanted && facts.running && hindrance(facts) == null && (facts.linked || quietMs <= if (facts.podOnClock) ON_CLOCK_MS else QUIET_MS)
}
