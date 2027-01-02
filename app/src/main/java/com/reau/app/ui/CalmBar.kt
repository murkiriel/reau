package com.reau.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp

/** A bar for what goes on with no count: a part of it goes from one side to the other, again and again, at the pace of all that repeats in REau ([CalmLoop]), which Android's own bar does not keep. */
@Composable
internal fun CalmBar(modifier: Modifier = Modifier) {
    val way = rememberCalmLoop(ROUND_MS)
    val (ink, track) = MaterialTheme.colorScheme.run { primary to secondaryContainer }
    Canvas(modifier.height(4.dp).progressSemantics()) {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = round)
        val (from, to) = calmBarAt(way.value)
        drawRoundRect(ink, Offset(from * size.width, 0f), Size((to - from) * size.width, size.height), round)
    }
}

/** Where the part that goes by begins and ends, of a bar of 1, with [way] done: it comes in at one end and goes out whole at the other. */
internal fun calmBarAt(way: Float): Pair<Float, Float> = (way * (1f + PART) - PART).let { it.coerceAtLeast(0f) to (it + PART).coerceAtMost(1f) }

private const val PART = 0.35f
private const val ROUND_MS = 1_600
