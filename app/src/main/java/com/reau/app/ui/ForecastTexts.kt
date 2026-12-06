package com.reau.app.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer

/**
 * The texts of one line of the Clima screen's hours or days, as [ForecastLayout.Widths] will measure them; [pill] and [second] null: none. A data class on purpose: the lines are
 * rebuilt at each recomposition, and the `remember` of [forecastTwoLines] only hits (no measuring again of ~5 texts per line) when equal lines are equal.
 */
internal data class ForecastTexts(val label: String, val pill: String?, val chance: String, val first: String, val second: String?)

/**
 * Whether the lines of a group are drawn on two lines each ([ForecastLayout.twoLines]), by the measure of their texts at the styles the lines use and the
 * system's font scale: the widest line of the group decides, so the lines are alike. [groupDp] is the group's width (the card, with no screen padding).
 */
@Composable
internal fun forecastTwoLines(lines: List<ForecastTexts>, groupDp: Float): Boolean {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val base = LocalTextStyle.current
    val typography = MaterialTheme.typography
    return remember(lines, groupDp, density, base, typography) {
        val labelStyle = base.merge(typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
        val chanceStyle = base.merge(typography.bodyMedium)
        val firstStyle = base.merge(typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
        val pillStyle = base.merge(typography.labelSmall)
        fun wide(text: String?, style: TextStyle) = if (text.isNullOrEmpty()) 0 else measurer.measure(text, style, softWrap = false, maxLines = 1).size.width
        ForecastLayout.twoLines(
            lines.map {
                ForecastLayout.Widths(
                    wide(it.label, labelStyle), wide(it.pill, pillStyle), wide(it.chance, chanceStyle),
                    wide(it.first, firstStyle), wide(it.second, chanceStyle),
                )
            },
            density.density, groupDp,
        )
    }
}
