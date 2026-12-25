package com.reau.app.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.video.PodOrientation
import com.reau.app.video.PodScreenSpec
import com.reau.app.video.PodVideo
import com.reau.app.video.PodVideoPlan

// The pure geometry of the Pod's full screen: what the picture and the bar take of the window ([BarLayout] puts it on the screen).

/**
 * The bar's thickness in pixels: the [plan]'s own, and with no plan yet the one the plan will have for this [phone] (the thicker of the bar and the cutout it covers), so the picture's area does not change size
 * when the plan arrives.
 */
internal fun podBarPx(plan: PodVideo?, phone: PodScreenSpec): Int = plan?.barPx ?: PodVideoPlan.barThickness(phone)

/**
 * The room the picture leaves: the bar's own [thickness] at the bar's edge and nothing at the others. It never reads the system's bars: in the immersive mode they come and go (the navigation bar is
 * there for an instant when the window opens), and a picture that follows them changes the size of its surface, which the system does not always take the crop back from (a strip of background was left
 * under the picture on a phone).
 */
internal fun pictureGap(edge: PodOrientation.BarEdge, thickness: Dp): PaddingValues = PaddingValues(
    start = if (edge == PodOrientation.BarEdge.LEFT) thickness else 0.dp, end = if (edge == PodOrientation.BarEdge.RIGHT) thickness else 0.dp,
    top = if (edge == PodOrientation.BarEdge.TOP) thickness else 0.dp, bottom = if (edge == PodOrientation.BarEdge.BOTTOM) thickness else 0.dp,
)

/** The box of the bar: its [thickness] and, where a system bar shows ([pads]), as much more as that bar is, so the buttons (which keep out from under it) have their thickness. */
internal fun barRoom(edge: PodOrientation.BarEdge, thickness: Dp, pads: BarPads): Dp = thickness + pads.at(edge)

/** The room inside the bar's box that keeps its buttons out from under the system's bars: the one of each system bar that the box reaches (a column: its own edge's side and the top and the bottom; a row: both sides and its own edge's top or bottom). */
internal fun barInner(edge: PodOrientation.BarEdge, pads: BarPads): PaddingValues =
    if (edge.vertical) {
        PaddingValues(
            start = if (edge == PodOrientation.BarEdge.LEFT) pads.left else 0.dp, end = if (edge == PodOrientation.BarEdge.RIGHT) pads.right else 0.dp,
            top = pads.top, bottom = pads.bottom,
        )
    } else {
        PaddingValues(
            start = pads.left, end = pads.right,
            top = if (edge == PodOrientation.BarEdge.TOP) pads.top else 0.dp, bottom = if (edge == PodOrientation.BarEdge.BOTTOM) pads.bottom else 0.dp,
        )
    }
