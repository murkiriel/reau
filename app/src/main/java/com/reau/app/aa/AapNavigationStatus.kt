// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 Vincenzo Buonomano and the MOTO-HUB contributors.
// Part of MOTO-HUB. Free software under the GNU AGPL v3; see LICENSE.
// Navigation-status (instrument cluster) channel support, following the message flow of
// headunit-revived (AGPLv3): aap/AapNavigation.kt, trimmed to a data feed — no notifications.
//
// Copied into REau from MOTO-HUB: apps/android/app/src/main/java/io/motohub/android/aa/AapNavigationStatus.kt, commit
// 725a541. Changes: package; the snapshots go to the [onGuidance] function given to the class instead of MOTO-HUB's
// process-wide AaNavigationGuidance object (its Snapshot is NavGuidance.kt here); detekt suppressions (the file keeps
// its origin's name, the dispatcher its origin's length). The parsing of the messages and the legacy-turn table are
// unchanged but for three things: the legacy roundabout follows the driving side (it was always clockwise); a
// distance shown as zero with no meters is 0 (it kept the one before); the types 43 to 50 are read. [onDistanceSettled] is REau's.
// The two "Nav:" log lines no longer write the street name.
@file:Suppress("MatchingDeclarationName")

package com.reau.app.aa

import com.reau.app.aa.proto.NavigationStatus
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType
import com.reau.app.dash.DashTrial
import com.reau.app.dash.DashTrials

/**
 * Parses the ID_NAV channel. Google Maps speaks the modern messages (NavigationState /
 * NavigationCurrentPosition); the legacy NextTurnDetail / NextTurnDistanceEvent pair is kept
 * because other AA nav apps still send it — headunit-revived observed both dialects in the
 * wild. Every change of the guidance goes to [onGuidance]. [onDistanceSettled] is called, after it, when the distance of the last one is to be taken as its maneuver's own ([SettledDistance]).
 * [onNoRoute] is called at every status "inactive", a repeated one too, which [onGuidance] does not hear when the guidance was inactive already (as at the start of a session).
 */
internal class AapControlNavigation(
    private val onDistanceSettled: () -> Unit = {},
    private val onNoRoute: () -> Unit = {},
    private val onGuidance: (NavGuidance) -> Unit,
) : AapControl {

    private var current = NavGuidance.INACTIVE
    private val settledDistance = SettledDistance()

    @Suppress("LongMethod", "CyclomaticComplexMethod") // one branch per message type, as in MOTO-HUB
    override fun execute(message: AapMessage): Int {
        if (message.type != NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_CURRENT_POSITION_VALUE) settledDistance.startOver()
        when (message.type) {
            NavigationStatus.MsgType.INSTRUMENT_CLUSTER_START_VALUE -> {
                AaLog.i("Nav: instrument cluster start")
                publish(NavGuidance.INACTIVE)
            }
            NavigationStatus.MsgType.INSTRUMENT_CLUSTER_STOP_VALUE -> {
                AaLog.i("Nav: instrument cluster stop")
                publish(NavGuidance.INACTIVE)
            }
            NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATUS_VALUE -> runParsing("status") {
                val status = message.parse(NavigationStatus.NavigationClusterStatus.newBuilder()).buildPartial()
                val statusEnum = status.status
                AaLog.i("Nav: cluster status %s", statusEnum)
                val active = statusEnum == NavigationStatus.NavigationClusterStatus.NavigationStatusEnum.ACTIVE ||
                    statusEnum == NavigationStatus.NavigationClusterStatus.NavigationStatusEnum.REROUTING
                publish(
                    if (active) {
                        current.copy(
                            active = true,
                            rerouting = statusEnum ==
                                NavigationStatus.NavigationClusterStatus.NavigationStatusEnum.REROUTING
                        )
                    } else {
                        // Guidance ended: drop the last turn with it rather than freezing it. The "inactive" status is told apart from the rest (an equal value, another object).
                        if (statusEnum == NavigationStatus.NavigationClusterStatus.NavigationStatusEnum.INACTIVE) {
                            NavGuidance.INACTIVE_BY_STATUS
                        } else {
                            NavGuidance.INACTIVE
                        }
                    }
                )
                if (statusEnum == NavigationStatus.NavigationClusterStatus.NavigationStatusEnum.INACTIVE) onNoRoute()
            }
            NavigationStatus.MsgType.NEXTTURNDETAILS_VALUE -> runParsing("turn detail") {
                val detail = message.parse(NavigationStatus.NextTurnDetail.newBuilder()).buildPartial()
                // An absent side reads as LEFT, the first of the list: the log says that it did not come.
                AaLog.i("Nav: next turn event=%s side=%s", detail.nextTurn, if (detail.hasSide()) detail.side else "absent")
                publish(
                    current.copy(
                        active = true,
                        maneuverType = legacyTurnToManeuverType(detail),
                        roundaboutExitNumber = if (detail.hasTurnNumber()) detail.turnNumber else 0,
                        road = detail.road.orEmpty().ifBlank { current.road }
                    )
                )
            }
            NavigationStatus.MsgType.NEXTTURNDISTANCEANDTIME_VALUE -> runParsing("turn distance") {
                val event = message.parse(NavigationStatus.NextTurnDistanceEvent.newBuilder()).buildPartial()
                publish(
                    current.copy(
                        active = true,
                        distanceToManeuverMeters = if (event.hasDistanceMeters()) event.distanceMeters else -1,
                        timeToManeuverSeconds = if (event.hasTimeToTurnSeconds()) event.timeToTurnSeconds else -1
                    )
                )
            }
            NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATE_VALUE -> runParsing("state") {
                val state = message.parse(NavigationStatus.NavigationState.newBuilder()).buildPartial()
                val step = state.stepsList.firstOrNull() ?: return@runParsing
                val maneuver = if (step.hasManeuver()) step.maneuver else null
                val after = state.stepsList.getOrNull(1)?.takeIf { it.hasManeuver() }?.maneuver
                val road = step.takeIf { it.hasRoad() }?.road?.name.orEmpty()
                    .ifBlank { step.takeIf { it.hasCue() }?.cue?.alternateTextList?.firstOrNull().orEmpty() }
                AaLog.i("Nav: state steps=%d maneuver=%s", state.stepsCount, maneuver?.let { if (it.hasType()) it.type else typeOf(it) })
                publish(
                    current.copy(
                        active = true,
                        maneuverType = maneuver?.let(::typeOf) ?: current.maneuverType,
                        roundaboutExitNumber = maneuver
                            ?.takeIf { it.hasRoundaboutExitNumber() }?.roundaboutExitNumber ?: 0,
                        road = road.ifBlank { current.road },
                        nextManeuverType = after?.let(::typeOf) ?: -1,
                        nextRoundaboutExit = after?.takeIf { it.hasRoundaboutExitNumber() }?.roundaboutExitNumber ?: 0,
                        destination = routeText(state.destinationsList.firstOrNull()?.address, current.destination),
                    )
                )
            }
            NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_CURRENT_POSITION_VALUE -> runParsing("position") {
                val position = message.parse(NavigationStatus.NavigationCurrentPosition.newBuilder()).buildPartial()
                val stepDistance = position.takeIf { it.hasStepDistance() }?.stepDistance
                val destination = position.destinationDistancesList.firstOrNull()
                logPosition(position)
                val toStep = stepDistance?.takeIf { it.hasDistance() }?.let { metersSaid(it.distance, current.distanceToManeuverMeters) }
                // The destination is not nearer than the maneuver: a 0 to it with meters still to the maneuver is not the arrival (one recorded ride said it at a route's start).
                val toDestination = destination?.takeIf { it.hasDistance() }?.let { metersSaid(it.distance, current.distanceRemainingMeters) }
                    ?.takeIf { it > 0 || (toStep ?: 0) == 0 }
                publish(
                    current.copy(
                        active = true,
                        distanceToManeuverMeters = toStep ?: current.distanceToManeuverMeters,
                        timeToManeuverSeconds = stepDistance
                            ?.takeIf { it.hasTimeToStepSeconds() }
                            ?.timeToStepSeconds?.toInt() ?: current.timeToManeuverSeconds,
                        distanceRemainingMeters = toDestination ?: current.distanceRemainingMeters,
                        timeToArrivalSeconds = destination
                            ?.takeIf { it.hasTimeToArrivalSeconds() }
                            ?.timeToArrivalSeconds ?: current.timeToArrivalSeconds,
                        estimatedTimeAtArrival = destination
                            ?.takeIf { it.hasEstimatedTimeAtArrival() }
                            ?.estimatedTimeAtArrival ?: current.estimatedTimeAtArrival,
                        currentRoad = routeText(position.takeIf { it.hasCurrentRoad() }?.currentRoad?.name, current.currentRoad),
                    )
                )
                if (stepDistance?.hasDistance() == true && settledDistance.settles(stepDistance.distance)) onDistanceSettled()
            }
            else -> AaLog.i("Nav: unhandled message type %d", message.type)
        }
        return 0
    }

    // The ride log says what the position messages carry, once in POSITION_LOG_MS: a ride had a route and no
    // speed in the whole log, and the speed is the distance to the maneuver going down.
    private var lastPositionLogMs = Long.MIN_VALUE / 2

    private fun logPosition(position: NavigationStatus.NavigationCurrentPosition) {
        val now = System.nanoTime() / 1_000_000L
        if (now - lastPositionLogMs < POSITION_LOG_MS) return
        lastPositionLogMs = now
        AaLog.i("Nav: position %s", positionSummary(position))
    }

    /**
     * A text of the route for the trial [DashTrial.ROUTE_PLACE]: what this message [said], else what was [before]; blank with the trial off, so the guidance is then
     * what it always was, and is published when it always was.
     */
    private fun routeText(said: String?, before: String): String =
        if (DashTrials.on(DashTrial.ROUTE_PLACE)) said?.takeIf { it.isNotBlank() } ?: before else ""

    private fun publish(snapshot: NavGuidance) {
        if (!snapshot.active) settledDistance.forget()
        if (snapshot == current) return
        current = snapshot
        onGuidance(snapshot)
    }

    // As in MOTO-HUB: a message that breaks the parser costs that message only, never the read loop.
    @Suppress("TooGenericExceptionCaught")
    private inline fun runParsing(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            AaLog.e("Nav: failed to parse $what: $e")
        }
    }

    /**
     * The legacy roundabout with an exit: its side is the driving side, so a stated one gives the direction (left: clockwise, right: counterclockwise).
     * With no side said (absent or UNSPECIFIED) the direction is not said either: the plain "enter" type, which REau draws by the driving side it knows.
     */
    private fun legacyRoundabout(detail: NavigationStatus.NextTurnDetail): Int {
        return when {
            !detail.hasSide() || detail.side == NavigationStatus.NextTurnDetail.Side.UNSPECIFIED -> NavigationType.ROUNDABOUT_ENTER.number
            detail.side == NavigationStatus.NextTurnDetail.Side.LEFT -> NavigationType.ROUNDABOUT_ENTER_AND_EXIT_CW.number
            else -> NavigationType.ROUNDABOUT_ENTER_AND_EXIT_CCW.number
        }
    }

    /**
     * Folds the legacy (event, side) pair into the modern NavigationType vocabulary the
     * parcel speaks, so downstream consumers only ever deal with one enum.
     * A turn with no side said (absent or UNSPECIFIED) is a straight arrow: the road and the distance still go, and no side is made up.
     * It is not -1, which would leave the arrow of the turn before on the dash. A U-turn goes by the side of the traffic
     * ([NavGuidance.U_TURN_NO_SIDE]) and a merge has a type of its own for it.
     */
    @Suppress("CyclomaticComplexMethod") // a plain lookup, one branch per legacy event (as in MOTO-HUB)
    private fun legacyTurnToManeuverType(detail: NavigationStatus.NextTurnDetail): Int {
        val left = detail.side == NavigationStatus.NextTurnDetail.Side.LEFT
        val sideSaid = detail.hasSide() && detail.side != NavigationStatus.NextTurnDetail.Side.UNSPECIFIED
        fun pick(leftType: NavigationStatus.NavigationManeuver.NavigationType,
                 rightType: NavigationStatus.NavigationManeuver.NavigationType) =
            (if (!sideSaid) NavigationType.STRAIGHT else if (left) leftType else rightType).number
        if (!detail.hasNextTurn()) return -1
        return when (detail.nextTurn) {
            NavigationStatus.NextTurnDetail.NextEvent.DEPART ->
                NavigationStatus.NavigationManeuver.NavigationType.DEPART.number
            NavigationStatus.NextTurnDetail.NextEvent.NAME_CHANGE ->
                NavigationStatus.NavigationManeuver.NavigationType.NAME_CHANGE.number
            NavigationStatus.NextTurnDetail.NextEvent.SLIGHT_TURN -> pick(
                NavigationStatus.NavigationManeuver.NavigationType.TURN_SLIGHT_LEFT,
                NavigationStatus.NavigationManeuver.NavigationType.TURN_SLIGHT_RIGHT
            )
            NavigationStatus.NextTurnDetail.NextEvent.TURN -> pick(
                NavigationStatus.NavigationManeuver.NavigationType.TURN_NORMAL_LEFT,
                NavigationStatus.NavigationManeuver.NavigationType.TURN_NORMAL_RIGHT
            )
            NavigationStatus.NextTurnDetail.NextEvent.SHARP_TURN -> pick(
                NavigationStatus.NavigationManeuver.NavigationType.TURN_SHARP_LEFT,
                NavigationStatus.NavigationManeuver.NavigationType.TURN_SHARP_RIGHT
            )
            NavigationStatus.NextTurnDetail.NextEvent.U_TURN -> if (!sideSaid) NavGuidance.U_TURN_NO_SIDE else pick(
                NavigationStatus.NavigationManeuver.NavigationType.U_TURN_LEFT,
                NavigationStatus.NavigationManeuver.NavigationType.U_TURN_RIGHT
            )
            NavigationStatus.NextTurnDetail.NextEvent.ON_RAMP -> pick(
                NavigationStatus.NavigationManeuver.NavigationType.ON_RAMP_NORMAL_LEFT,
                NavigationStatus.NavigationManeuver.NavigationType.ON_RAMP_NORMAL_RIGHT
            )
            NavigationStatus.NextTurnDetail.NextEvent.OFFRAMP -> pick(
                NavigationStatus.NavigationManeuver.NavigationType.OFF_RAMP_NORMAL_LEFT,
                NavigationStatus.NavigationManeuver.NavigationType.OFF_RAMP_NORMAL_RIGHT
            )
            NavigationStatus.NextTurnDetail.NextEvent.FORK -> pick(
                NavigationStatus.NavigationManeuver.NavigationType.FORK_LEFT,
                NavigationStatus.NavigationManeuver.NavigationType.FORK_RIGHT
            )
            NavigationStatus.NextTurnDetail.NextEvent.MERGE -> if (!sideSaid) NavigationType.MERGE_SIDE_UNSPECIFIED.number else pick(
                NavigationStatus.NavigationManeuver.NavigationType.MERGE_LEFT,
                NavigationStatus.NavigationManeuver.NavigationType.MERGE_RIGHT
            )
            NavigationStatus.NextTurnDetail.NextEvent.ROUNDABOUT_ENTER ->
                NavigationStatus.NavigationManeuver.NavigationType.ROUNDABOUT_ENTER.number
            NavigationStatus.NextTurnDetail.NextEvent.ROUNDABOUT_EXIT ->
                NavigationStatus.NavigationManeuver.NavigationType.ROUNDABOUT_EXIT.number
            // The side is the driving side; when driving on the right (what Waze sends for right-hand traffic),
            // the roundabout turns counterclockwise. Copied from MOTO-HUB it was always clockwise.
            NavigationStatus.NextTurnDetail.NextEvent.ROUNDABOUT_ENTER_AND_EXIT -> legacyRoundabout(detail)
            NavigationStatus.NextTurnDetail.NextEvent.STRAIGHT ->
                NavigationStatus.NavigationManeuver.NavigationType.STRAIGHT.number
            NavigationStatus.NextTurnDetail.NextEvent.FERRY_BOAT ->
                NavigationStatus.NavigationManeuver.NavigationType.FERRY_BOAT.number
            NavigationStatus.NextTurnDetail.NextEvent.FERRY_TRAIN ->
                NavigationStatus.NavigationManeuver.NavigationType.FERRY_TRAIN.number
            NavigationStatus.NextTurnDetail.NextEvent.DESTINATION ->
                NavigationStatus.NavigationManeuver.NavigationType.DESTINATION.number
            else -> -1
        }
    }

    companion object {
        private const val POSITION_LOG_MS = 5_000L
        private const val MAX_SHOWN_VALUE = 12

        /**
         * "step=250m time=12s destination=3200m"; "none" for what the message did not carry, "(no meters)" for a distance with only a display text.
         * Diagnostic only, nothing that goes to the Pod or the dash reads this: when Android Auto also says the text it shows, the line has it as
         * "step=120m (shown 100 m)" or "step=(no meters, shown 0.2 km)", to tell whether Google Maps sends the distance only as text.
         */
        internal fun positionSummary(position: NavigationStatus.NavigationCurrentPosition): String {
            fun meters(has: Boolean, distance: NavigationStatus.NavigationDistance): String {
                if (!has) return "none"
                val shown = shownText(distance)
                return when {
                    distance.hasMeters() -> "${distance.meters}m" + if (shown.isEmpty()) "" else " (shown $shown)"
                    shown.isEmpty() -> "(no meters)"
                    else -> "(no meters, shown $shown)"
                }
            }
            val step = position.takeIf { it.hasStepDistance() }?.stepDistance
            val destination = position.destinationDistancesList.firstOrNull()
            val stepText = meters(step?.hasDistance() == true, step?.distance ?: NavigationStatus.NavigationDistance.getDefaultInstance())
            val destinationText = meters(destination?.hasDistance() == true, destination?.distance ?: NavigationStatus.NavigationDistance.getDefaultInstance())
            val time = step?.takeIf { it.hasTimeToStepSeconds() }?.let { "${it.timeToStepSeconds}s" } ?: "none"
            // What Android Auto says of the arrival, when it does: the ride of 25/11/2026 could not tell whether the one-minute flicker of the
            // time left came from these seconds or from the arrival time, because the log did not have them.
            val left = destination?.takeIf { it.hasTimeToArrivalSeconds() }?.let { " arrival=${it.timeToArrivalSeconds}s" }.orEmpty()
            val clock = destination?.takeIf { it.hasEstimatedTimeAtArrival() }?.let { " eta=${it.estimatedTimeAtArrival}" }.orEmpty()
            return "step=$stepText time=$time destination=$destinationText$left$clock"
        }

        private val NEWER_TYPES = 43..50

        /**
         * The number of [maneuver]'s type. The generated class ends at 42; Android Auto also sends the ones the Android for Cars library added after it (43 to 46, the roundabouts entered or
         * left with no exit said; 47 to 50, the ferries by side: Waze sent a 43 on 22/12/2026), which the parser keeps apart as an unknown value. Any other unknown is 0, as ever.
         */
        internal fun typeOf(maneuver: NavigationStatus.NavigationManeuver): Int = if (maneuver.hasType()) {
            maneuver.type.number
        } else {
            maneuver.unknownFields.getField(NavigationStatus.NavigationManeuver.TYPE_FIELD_NUMBER).varintList.lastOrNull()
                ?.takeIf { it in NEWER_TYPES }?.toInt() ?: NavigationType.UNKNOWN.number
        }

        /**
         * The meters [distance] says, to the maneuver or to the destination; null when it says none. Android Auto leaves the number out when it is zero and only shows "0 m" (22/12/2026:
         * in the rides no message ever carried a zero): that is a 0, but only for a count that had begun ([before]) - a departure, which has no distance yet, comes with no meters too.
         */
        internal fun metersSaid(distance: NavigationStatus.NavigationDistance, before: Int): Int? = when {
            distance.hasMeters() -> distance.meters
            before >= 0 && distance.displayValue.let { shown -> shown.any(Char::isDigit) && shown.none { it.isDigit() && it.digitToInt() != 0 } } -> 0
            else -> null
        }

        /** The text Android Auto shows for a distance ("0.2 km", "100 m"): its display value, short, and the unit when it says one; empty when it says neither. */
        private fun shownText(distance: NavigationStatus.NavigationDistance): String {
            val value = distance.takeIf { it.hasDisplayValue() }?.displayValue.orEmpty().trim().filter { !it.isISOControl() }.take(MAX_SHOWN_VALUE)
            val unit = distance.takeIf { it.hasDisplayUnits() }?.let {
                when (it.displayUnits) {
                    NavigationStatus.NavigationDistance.DistanceUnits.METERS -> "m"
                    NavigationStatus.NavigationDistance.DistanceUnits.KILOMETERS, NavigationStatus.NavigationDistance.DistanceUnits.KILOMETERS_P1 -> "km"
                    NavigationStatus.NavigationDistance.DistanceUnits.MILES, NavigationStatus.NavigationDistance.DistanceUnits.MILES_P1 -> "mi"
                    NavigationStatus.NavigationDistance.DistanceUnits.FEET -> "ft"
                    NavigationStatus.NavigationDistance.DistanceUnits.YARDS -> "yd"
                    else -> ""
                }
            }.orEmpty()
            return listOf(value, unit).filter { it.isNotEmpty() }.joinToString(" ")
        }
    }
}
