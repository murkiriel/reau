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
 * The rule of a title with its badges (the chip and the (i)) after it: the badges stay beside the title while the title takes no more
 * lines beside them than [maxLines] (or than it takes alone, if it needs more than that anyway); otherwise they go under it, where
 * the title has the whole line (the "Legenda do joystick no painel" of a 360 dp phone at font 1,15 took three lines beside its chip, its (i) and its
 * switch, banca of 02/12/2026). Heights are in px, as the texts are drawn: [lineHeightPx] one line, [besideHeightPx] the title in the room
 * the badges leave, [aloneHeightPx] the title in the whole line.
 */
internal fun badgesBeside(lineHeightPx: Int, besideHeightPx: Int, aloneHeightPx: Int, maxLines: Int = TITLE_MAX_LINES): Boolean =
    besideHeightPx <= maxOf(maxLines * lineHeightPx, aloneHeightPx)

private const val TITLE_MAX_LINES = 2

/**
 * A title and what goes after it (its badges): beside it, or under it when [badgesBeside] says the title would take too many lines. Side by
 * side the badges follow the title's last word (the title takes its own width, at most what the badges leave); stacked, both at the left,
 * [stackGap] apart. With no [badges] the title has the whole line.
 */
@Composable
internal fun TitleWithBadges(gap: Dp, stackGap: Dp, title: @Composable () -> Unit, badges: (@Composable () -> Unit)?) {
    Layout(content = {
        Box(propagateMinConstraints = true) { title() }
        if (badges != null) Box(propagateMinConstraints = true) { badges() }
    }) { measurables, constraints ->
        val room = constraints.maxWidth
        val titleBox = measurables[0]
        val badgesBox = measurables.getOrNull(1)
        if (badgesBox == null) {
            val placed = titleBox.measure(Constraints(maxWidth = room))
            return@Layout layout(placed.width, placed.height) { placed.placeRelative(0, 0) }
        }
        val gapPx = gap.roundToPx()
        val badgesWidth = minOf(badgesBox.maxIntrinsicWidth(Constraints.Infinity), room)
        val besideRoom = (room - gapPx - badgesWidth).coerceAtLeast(0)
        val beside = badgesBeside(
            lineHeightPx = titleBox.maxIntrinsicHeight(Constraints.Infinity),
            besideHeightPx = titleBox.maxIntrinsicHeight(besideRoom),
            aloneHeightPx = titleBox.maxIntrinsicHeight(room),
        )
        if (beside) {
            val titlePlaced = titleBox.measure(Constraints(maxWidth = besideRoom))
            val badgesPlaced = badgesBox.measure(Constraints(maxWidth = badgesWidth))
            val height = maxOf(titlePlaced.height, badgesPlaced.height)
            layout(titlePlaced.width + gapPx + badgesPlaced.width, height) {
                titlePlaced.placeRelative(0, (height - titlePlaced.height) / 2)
                badgesPlaced.placeRelative(titlePlaced.width + gapPx, (height - badgesPlaced.height) / 2)
            }
        } else {
            val titlePlaced = titleBox.measure(Constraints(maxWidth = room))
            val badgesPlaced = badgesBox.measure(Constraints(maxWidth = room))
            val stack = stackGap.roundToPx()
            layout(maxOf(titlePlaced.width, badgesPlaced.width), titlePlaced.height + stack + badgesPlaced.height) {
                titlePlaced.placeRelative(0, 0)
                badgesPlaced.placeRelative(0, titlePlaced.height + stack)
            }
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
