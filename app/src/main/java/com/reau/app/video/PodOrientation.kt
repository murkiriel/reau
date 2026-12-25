package com.reau.app.video

import android.content.pm.ActivityInfo
import android.view.Surface

/**
 * Where the phone is held for the Tripper Pod's full-screen picture of Android Auto: the rider's fixed choice in the settings, one of four positions (the owner's decision of 12/12/2026), which counts from the next
 * Ligar and is the picture's alone (the other screens of REau are as they always were). The degrees are the system's rotation, counter-clockwise from the phone's natural upright position:
 *
 * - [DEG_0]: upright, the top of the phone up (the default);
 * - [DEG_90]: on its side, the top of the phone to the left;
 * - [DEG_180]: upright and upside down, the top of the phone down;
 * - [DEG_270]: on its side, the top of the phone to the right.
 *
 * Upright positions ask Android Auto for an upright frame (720x1280), on-its-side ones for a landscape frame (1280x720) with its margin on the height. The fixed bar of the screen sits at the edge of the
 * phone's natural top ([barEdge]), where the camera's cutout is, so it covers the cutout and the picture never lies under it.
 *
 * On a display whose natural position is on its side (tablets, some foldables) `Display.getRotation()` numbers the positions otherwise: a rotation that was read goes through [phoneRotation] before it is
 * compared with [displayRotation].
 */
enum class PodOrientation(
    val degrees: Int,
    /** The value the activity is locked to while the full screen is open (`Activity.requestedOrientation`). */
    val activityOrientation: Int,
    /** The `Display.getRotation()` the system shows once the activity is in this position. */
    val displayRotation: Int,
    val landscape: Boolean,
    val barEdge: BarEdge,
) {
    DEG_0(0, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Surface.ROTATION_0, false, BarEdge.TOP),
    DEG_90(90, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Surface.ROTATION_90, true, BarEdge.LEFT),
    DEG_180(180, ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT, Surface.ROTATION_180, false, BarEdge.BOTTOM),
    DEG_270(270, ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE, Surface.ROTATION_270, true, BarEdge.RIGHT),
    ;

    /** What the activity had on the way in: its own orientation request and the display's rotation (null when it was not read). */
    data class Saved(val requested: Int, val rotation: Int?)

    /** What closing the screen does to the activity's orientation: [hold] first, when there is one, and [finally] at the end. */
    data class Restore(val hold: Int?, val finally: Int)

    /** The edge of the window the thin bar is on. */
    enum class BarEdge {
        TOP, LEFT, BOTTOM, RIGHT;

        /** Whether the bar is a column at the side (the phone on its side) and not a row. */
        val vertical: Boolean get() = this == LEFT || this == RIGHT
    }

    /** Whether the bar is a column at the side (the phone on its side) and not a row. */
    val barVertical: Boolean get() = barEdge.vertical

    companion object {
        val DEFAULT = DEG_0

        /**
         * The request the activity ends with when the full screen closes, when it had none of its own on the way in (the manifest gives REau's activity none: unspecified). What was read on the way in is given back
         * ([saved], [PodOrientationRestorer]) except a lock of this screen's own, which is this value instead (a screen opened again after the process died would read its own lock and leave the whole app on its side).
         */
        const val RESTORED = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

        /** The most the display is given, after the full screen closes, to come back to the rotation it had before, while the activity is held there; then the activity is let go of anyway. */
        const val HOLD_MAX_MS = 1_500L

        /**
         * Whether [value] is one of the four fixed orientations this screen puts on the activity: `SCREEN_ORIENTATION_PORTRAIT` (the 0 degrees position), `LANDSCAPE` (90), `REVERSE_PORTRAIT` (180) and
         * `REVERSE_LANDSCAPE` (270), the [activityOrientation] of each [PodOrientation]. REau's activity asks none of them of its own (the manifest gives it none and nothing else in the app sets one), so one found
         * on the way in is a lock left by a screen that died with the process (the system keeps the request), not the activity's own request.
         */
        fun isOurLock(value: Int): Boolean = entries.any { it.activityOrientation == value }

        /** The fixed orientation that takes the display to [rotation] (`Display.getRotation()`), or null when [rotation] is none of the four. */
        fun lockFor(rotation: Int?): Int? = entries.firstOrNull { it.displayRotation == rotation }?.activityOrientation

        /**
         * The system's [rotation] in the numbers of a phone, the ones of [displayRotation]: itself on a display that is naturally upright. On a [naturalLandscape] one Android's default is upright at 270, on its
         * side at 0, upside down at 90 and on the other side at 180: one quarter turn behind. Anything that is not one of the four stays as it is.
         */
        fun phoneRotation(rotation: Int?, naturalLandscape: Boolean): Int? =
            if (naturalLandscape && rotation != null && rotation in Surface.ROTATION_0..Surface.ROTATION_270) (rotation + 1) % entries.size else rotation

        /**
         * What the activity had on the way in, kept to be given back: its own request ([found], `Activity.requestedOrientation`) and the rotation the display had ([rotation]). A [found] that is one of this screen's
         * own locks (the system keeps it across a process that died) is not the activity's request: it gives back the fixed [RESTORED] and the upright rotation, never what was found.
         */
        fun saved(found: Int, rotation: Int?): Saved = if (isOurLock(found)) Saved(RESTORED, Surface.ROTATION_0) else Saved(found, rotation)

        /**
         * How the activity goes back when the screen closes ([rotationNow] is the display's): its own request ([Saved.requested]) at the end; before that, when the display is not at the rotation it had on the way in
         * and that request would not itself take it there, the activity is held at the fixed orientation of that rotation ([Restore.hold]) until the display is there ([holdOver]). An unspecified request alone does not
         * bring a display that was turned by the lock back: the system waits for the sensor, and the home screen stayed on its side until the phone was turned (seen on a phone, position 90).
         */
        fun restorePlan(saved: Saved, rotationNow: Int?, naturalLandscape: Boolean = false): Restore {
            val hold = lockFor(phoneRotation(saved.rotation, naturalLandscape))?.takeIf { rotationNow != saved.rotation && it != saved.requested }
            return Restore(hold, saved.requested)
        }

        /** Whether the hold at the end of the screen is over: the display is at the rotation it had ([rotationNow] is [Saved.rotation]), or [waitedMs] reached [HOLD_MAX_MS]. */
        fun holdOver(saved: Saved, rotationNow: Int?, waitedMs: Long): Boolean = rotationNow == saved.rotation || waitedMs >= HOLD_MAX_MS

        /** How long the display's rotation must have stood still, after its last change, to be believed when it is not the one asked (a slow turn passes through no other state than its end). */
        const val SETTLE_MS = 1_200L

        /** How long, with no change at all of the display's rotation since the request, before a rotation that is not the one asked is believed to be a maker that ignored it. */
        const val IGNORED_MS = 3_000L

        /**
         * The edge for the bar from asked to real: the asked position's own while the display shows the asked rotation, or shows another one that may still be moving; the real one ([barEdgeFor]) when
         * the display shows another rotation than asked and it has stood still: [SETTLE_MS] after its last change ([sinceChangeMs]), or, with no change since the request, [IGNORED_MS] after it ([sinceRequestMs]).
         * A maker that obeys never changes the edge, even if the turn is slow; one that ignores the position changes it once.
         */
        fun barEdgeNow(asked: PodOrientation, rotation: Int?, sinceRequestMs: Long, sinceChangeMs: Long?): BarEdge {
            if (rotation == asked.displayRotation) return asked.barEdge
            val steady = if (sinceChangeMs != null) sinceChangeMs >= SETTLE_MS else sinceRequestMs >= IGNORED_MS
            return if (steady) barEdgeFor(asked, rotation) else asked.barEdge
        }

        /** How long from now until [barEdgeNow] may answer another edge with nothing changing: null when it never will (the rotation is the asked one, or unknown, or already believed). */
        fun barEdgeWaitMs(asked: PodOrientation, rotation: Int?, sinceRequestMs: Long, sinceChangeMs: Long?): Long? {
            if (rotation == null || rotation == asked.displayRotation) return null
            val left = if (sinceChangeMs != null) SETTLE_MS - sinceChangeMs else IGNORED_MS - sinceRequestMs
            return left.takeIf { it > 0 }
        }

        /**
         * The edge for the bar: the phone's top edge as the display REALLY is ([rotation], `Display.getRotation()`), which is the asked position unless the maker ignored it; with no reading, the asked [asked]'s own.
         */
        fun barEdgeFor(asked: PodOrientation, rotation: Int?): BarEdge = entries.firstOrNull { it.displayRotation == rotation }?.barEdge ?: asked.barEdge

        /** The position for [degrees]; anything that is not one of the four is the default. */
        fun ofDegrees(degrees: Int): PodOrientation = entries.firstOrNull { it.degrees == degrees } ?: DEFAULT
    }
}
