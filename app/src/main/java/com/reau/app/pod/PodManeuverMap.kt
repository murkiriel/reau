package com.reau.app.pod

import com.reau.app.aa.NavGuidance
import com.reau.app.dash.nav.DrivingSide

/**
 * Android Auto's maneuver types (NavigationManeuver.NavigationType, 0 to 42, and the 43 to 50 that came after) as the pod's icon codes, the byte 2 of the navigation frame.
 * The table of icon codes follows the protocol document of WazeTripper (Apache-2.0, see the NOTICE); no code of that project is copied.
 *
 * The pod draws its own fixed glyphs. Seen drawn on real pods: the turns 0x14 to 0x19, the forks 0x05 and 0x06, the ramps off 0x07, 0x2D and 0x2E, keep
 * left and right 0x28 and 0x27 (mirrored branches), the U-turn 0x1A, straight 0x09, the destination 0x00, the roundabouts 0x0A to 0x13 and 0x31 to 0x3A with
 * the exit, the merge Y 0x1B and recalculating 0x1C. The merges 0x03 and 0x04 and the ramps on 0x1D to 0x22 draw converging branches with no clear side. The
 * codes 0x2B and 0x2C draw nothing as a big icon, and nothing shows them to be right as a small arrow. Every code not named here is still to be checked on a
 * pod.
 * - A merge with no side (29) is the merge Y (0x1B), which the pod draws and which is seen on the wire.
 * - Turns by sharpness and side, forks, merges (the side is the side the rider moves to), ramps, the slight ramp off, arrivals, ferries.
 * - Roundabouts: counter-clockwise is 0x31 plus the exit, clockwise 0x0A plus the exit (the exit 1 to 9; 0 is the plain circle, more than 9 is 9). The
 *   direction Android Auto states (32..35, and 43..46 with no exit) is kept; the types that do not state it (30, 31) follow the side of the road.
 * - Keep left/right (3, 4) is 0x28/0x27 as the big icon. As the small arrow it is the slight turn 0x18/0x19 (what is seen on the wire);
 *   the generic 0x2B/0x2C are an experiment for the bench ([nextIconFor] with `genericKeep`).
 * - Nothing for 0 (unknown) and 51 on: [iconFor] is null and the screen keeps what it had ([PodNavAdapter]).
 */
object PodManeuverMap {
    const val ARRIVE = 0x00
    const val ARRIVE_LEFT = 0x01
    const val ARRIVE_RIGHT = 0x02
    const val MERGE_FROM_LEFT = 0x03
    const val MERGE_FROM_RIGHT = 0x04
    const val FORK_RIGHT = 0x05
    const val FORK_LEFT = 0x06
    const val OFF_RAMP_RIGHT = 0x07
    const val OFF_RAMP_LEFT = 0x08
    const val STRAIGHT = 0x09
    const val ROUNDABOUT_CW = 0x0A
    const val TURN_LEFT = 0x14
    const val TURN_RIGHT = 0x15
    const val SHARP_LEFT = 0x16
    const val SHARP_RIGHT = 0x17
    const val SLIGHT_LEFT = 0x18
    const val SLIGHT_RIGHT = 0x19
    const val UTURN_RIGHT = 0x1A
    const val RECALCULATING = 0x1C
    const val ON_RAMP_RIGHT = 0x1D
    const val ON_RAMP_LEFT = 0x1E
    const val ON_RAMP_SLIGHT_RIGHT = 0x1F
    const val ON_RAMP_SLIGHT_LEFT = 0x20
    const val ON_RAMP_SHARP_RIGHT = 0x21
    const val ON_RAMP_SHARP_LEFT = 0x22
    const val KEEP_RIGHT = 0x27
    const val KEEP_LEFT = 0x28
    const val MERGE_UNSIDED = 0x1B
    const val KEEP_LEFT_SMALL = 0x2B
    const val KEEP_RIGHT_SMALL = 0x2C
    const val OFF_RAMP_SLIGHT_RIGHT = 0x2D
    const val OFF_RAMP_SLIGHT_LEFT = 0x2E
    const val ROUNDABOUT_CCW = 0x31
    const val DEPART = 0x3C
    const val UTURN_LEFT = 0x3D
    const val FERRY = 0x3E
    const val RAIL = 0x3F
    const val NO_DATA = 0x42
    const val LOW_BATTERY = 0x44

    /** "No icon": the pod's unknown. */
    const val UNKNOWN = 0xFF

    private const val MAX_EXIT = 9

    private val BY_TYPE: Map<Int, Int> = mapOf(
        1 to DEPART,
        2 to STRAIGHT,
        3 to KEEP_LEFT, 4 to KEEP_RIGHT,
        5 to SLIGHT_LEFT, 6 to SLIGHT_RIGHT,
        7 to TURN_LEFT, 8 to TURN_RIGHT,
        9 to SHARP_LEFT, 10 to SHARP_RIGHT,
        11 to UTURN_LEFT, 12 to UTURN_RIGHT,
        13 to ON_RAMP_SLIGHT_LEFT, 14 to ON_RAMP_SLIGHT_RIGHT,
        15 to ON_RAMP_LEFT, 16 to ON_RAMP_RIGHT,
        17 to ON_RAMP_SHARP_LEFT, 18 to ON_RAMP_SHARP_RIGHT,
        19 to UTURN_LEFT, 20 to UTURN_RIGHT,
        21 to OFF_RAMP_SLIGHT_LEFT, 22 to OFF_RAMP_SLIGHT_RIGHT,
        23 to OFF_RAMP_LEFT, 24 to OFF_RAMP_RIGHT,
        25 to FORK_LEFT, 26 to FORK_RIGHT,
        27 to MERGE_FROM_RIGHT, 28 to MERGE_FROM_LEFT,
        29 to MERGE_UNSIDED,
        36 to STRAIGHT,
        37 to FERRY, 38 to RAIL,
        47 to FERRY, 48 to FERRY, 49 to RAIL, 50 to RAIL,
        39 to ARRIVE, 40 to ARRIVE, 41 to ARRIVE_LEFT, 42 to ARRIVE_RIGHT,
    )

    private val ROUNDABOUT_CLOCKWISE = setOf(32, 33, 43, 44)
    private val ROUNDABOUT_COUNTER = setOf(34, 35, 45, 46)
    private val ROUNDABOUT_NO_DIRECTION = setOf(30, 31)

    /** Whether [type] is one of the types that has an icon. */
    fun knows(type: Int): Boolean = type in BY_TYPE || type in ROUNDABOUT_CLOCKWISE || type in ROUNDABOUT_COUNTER || type in ROUNDABOUT_NO_DIRECTION ||
            type == NavGuidance.U_TURN_NO_SIDE

    /** The roundabout icon: [exit] 0..9 (clamped), [clockwise] or not. */
    fun roundabout(exit: Int, clockwise: Boolean): Int = (if (clockwise) ROUNDABOUT_CW else ROUNDABOUT_CCW) + exit.coerceIn(0, MAX_EXIT)

    /** The big icon for Android Auto's maneuver [type], or null when it has none. [drivingSide] only decides the roundabouts that have no direction and the U-turn that has no side. */
    fun iconFor(type: Int, roundaboutExit: Int = 0, drivingSide: DrivingSide = DrivingSide.RIGHT_HAND): Int? = when (type) {
        in ROUNDABOUT_CLOCKWISE -> roundabout(roundaboutExit, clockwise = true)
        in ROUNDABOUT_COUNTER -> roundabout(roundaboutExit, clockwise = false)
        in ROUNDABOUT_NO_DIRECTION -> roundabout(roundaboutExit, drivingSide.roundaboutClockwise)
        NavGuidance.U_TURN_NO_SIDE -> if (drivingSide == DrivingSide.LEFT_HAND) UTURN_RIGHT else UTURN_LEFT
        else -> BY_TYPE[type]
    }

    /**
     * The icon of the small arrow, the maneuver after the next: the same as the big one, except that keep left/right are the slight turns 0x18/0x19 (or, with
     * [genericKeep], the generic 0x2B/0x2C, an experiment: nothing shows a pod draws them small) and that the departure (0x3C, which the pod draws as
     * another thing when small) and the types with no icon have none (null).
     */
    fun nextIconFor(
        type: Int, roundaboutExit: Int = 0, drivingSide: DrivingSide = DrivingSide.RIGHT_HAND, genericKeep: Boolean = false,
    ): Int? = when (type) {
        3 -> if (genericKeep) KEEP_LEFT_SMALL else SLIGHT_LEFT
        4 -> if (genericKeep) KEEP_RIGHT_SMALL else SLIGHT_RIGHT
        else -> iconFor(type, roundaboutExit, drivingSide)?.takeIf { it != DEPART }
    }
}
