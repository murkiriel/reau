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
         * What the activity's orientation goes back to when the full screen closes: always this fixed value, the one the manifest gives REau's activity (none: unspecified), and never what was read on the way
         * in (a screen opened again after the process died would read its own lock and leave the whole app on its side).
         */
        const val RESTORED = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

        /** How long the display is given to turn to the position asked before its rotation is believed (the request goes through the system, and the first rotation read is the old one). */
        const val SETTLE_MS = 1_200L

        /**
         * The edge for the bar from asked to real: with the display's [rotation] not yet [settled] (the wait after the request is not over) it is the asked position's own edge, whatever the rotation
         * says (it is still the one from before the request); settled, it is the real one ([barEdgeFor]). A maker that obeys never changes the edge; one that ignores the position changes it once.
         */
        fun barEdgeNow(asked: PodOrientation, settled: Boolean, rotation: Int?): BarEdge = if (settled) barEdgeFor(asked, rotation) else asked.barEdge

        /**
         * The edge for the bar: the phone's top edge as the display REALLY is ([rotation], `Display.getRotation()`), which is the asked position unless the maker ignored it; with no reading, the asked [asked]'s own.
         */
        fun barEdgeFor(asked: PodOrientation, rotation: Int?): BarEdge = entries.firstOrNull { it.displayRotation == rotation }?.barEdge ?: asked.barEdge

        /** The position for [degrees]; anything that is not one of the four is the default. */
        fun ofDegrees(degrees: Int): PodOrientation = entries.firstOrNull { it.degrees == degrees } ?: DEFAULT
    }
}
