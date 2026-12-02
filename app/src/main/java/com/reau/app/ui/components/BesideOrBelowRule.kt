package com.reau.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

/**
 * The rule of a line with a text at the left and another at the right (a title and its badge, a label and its value): side by side while the
 * words of both fit their share, one under the other when they do not, so no word is ever broken in the middle ("Pra / esquer / da", the
 * banca of 02/12/2026: font scale 2.0 on a 1080 by 2400 phone). The measuring is the caller's, in px, as the texts are drawn
 * ([BesideOrBelow] reads it from the texts themselves); here only the decision, which the JVM tests hold.
 */
internal object BesideOrBelowRule {
    /** How the room is shared when side by side. */
    enum class Split {
        /** The end keeps the width of its line (a badge, a count, a hint: short); the start takes what is left. */
        END_NATURAL,

        /** Each takes half of the room less the gap (a title and a value, as the settings' rows always were). */
        HALVES,
    }

    /** [beside]: whether they go side by side; [endPx]: the width the end gets then. */
    data class Plan(val beside: Boolean, val endPx: Int)

    /**
     * [startWordPx] and [endWordPx]: the widest word of each (what a line breaker cannot cut); [endLinePx]: the end on one line; [gapPx]: between them;
     * [roomPx]: the whole line. A word that fills its share exactly fits.
     */
    @Suppress("LongParameterList") // the five measures of one line are the inputs of one decision; a holder class would only rename them
    fun plan(split: Split, startWordPx: Int, endWordPx: Int, endLinePx: Int, gapPx: Int, roomPx: Int): Plan = when (split) {
        Split.END_NATURAL -> {
            val end = minOf(endLinePx, roomPx)
            Plan(startWordPx + gapPx + end <= roomPx, end)
        }
        Split.HALVES -> {
            val half = ((roomPx - gapPx) / 2).coerceAtLeast(0)
            Plan(startWordPx <= half && endWordPx <= half, half)
        }
    }
}

/**
 * [start] and [end] (one thing each) on one line, or [end] under [start] when [BesideOrBelowRule] says the words of one would be cut: the widest
 * word of each is the texts' own minimum width (the line breaker's), the end's line is its maximum. Side by side the look is the same as a [androidx.compose.foundation.layout.Row]'s
 * ([verticalAlignment] places them; with [BesideOrBelowRule.Split.END_NATURAL] the end at the right edge); stacked, both at the left, [stackGap] apart.
 */
@Composable
internal fun BesideOrBelow(
    split: BesideOrBelowRule.Split,
    gap: Dp,
    modifier: Modifier = Modifier,
    stackGap: Dp = gap,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    start: @Composable () -> Unit,
    end: @Composable () -> Unit,
) {
    Layout(content = {
        Box(propagateMinConstraints = true) { start() }
        Box(propagateMinConstraints = true) { end() }
    }, modifier = modifier) { (first, second), constraints ->
        val room = constraints.maxWidth
        val gapPx = gap.roundToPx()
        val plan = if (constraints.hasBoundedWidth) {
            BesideOrBelowRule.plan(
                split, first.minIntrinsicWidth(Constraints.Infinity), second.minIntrinsicWidth(Constraints.Infinity),
                second.maxIntrinsicWidth(Constraints.Infinity), gapPx, room,
            )
        } else {
            // No width to share (never in the app's columns): as a Row would, each at its own size.
            BesideOrBelowRule.Plan(true, Constraints.Infinity)
        }
        if (plan.beside) {
            val endFixed = split == BesideOrBelowRule.Split.HALVES && constraints.hasBoundedWidth
            val endPlaced = second.measure(Constraints(minWidth = if (endFixed) plan.endPx else 0, maxWidth = plan.endPx))
            val startRoom = if (constraints.hasBoundedWidth) (room - gapPx - endPlaced.width).coerceAtLeast(0) else Constraints.Infinity
            val startPlaced = first.measure(Constraints(minWidth = if (constraints.hasBoundedWidth) startRoom else 0, maxWidth = startRoom))
            val height = maxOf(startPlaced.height, endPlaced.height)
            val width = if (constraints.hasBoundedWidth) room else startPlaced.width + gapPx + endPlaced.width
            layout(width, height) {
                startPlaced.placeRelative(0, verticalAlignment.align(startPlaced.height, height))
                endPlaced.placeRelative(width - endPlaced.width, verticalAlignment.align(endPlaced.height, height))
            }
        } else {
            val loose = Constraints(maxWidth = room)
            val startPlaced = first.measure(loose)
            val endPlaced = second.measure(loose)
            val stack = stackGap.roundToPx()
            layout(room, startPlaced.height + stack + endPlaced.height) {
                startPlaced.placeRelative(0, 0)
                endPlaced.placeRelative(0, startPlaced.height + stack)
            }
        }
    }
}
