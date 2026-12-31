package com.reau.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * One number of a trip, or of many: its icon, the [value] with the figures large and the units small, and what it is. [filled] is the one that stands out. A screen reader
 * says the tile as one thing.
 */
@Composable
internal fun KpiTile(
    @DrawableRes icon: Int, value: String, label: String, tag: String, modifier: Modifier = Modifier, filled: Boolean = false, small: Boolean = false,
    lines: Int? = null,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    val back = if (filled) colors.primary else colors.surfaceContainer
    val ink = if (filled) colors.onPrimary else colors.onSurface
    Row(
        modifier.background(back, shape).border(1.dp, if (filled) colors.primary else colors.outlineVariant, shape)
            .padding(horizontal = 10.dp, vertical = 9.dp).semantics(mergeDescendants = true) {}.testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        KpiIcon(icon, filled)
        val large = MaterialTheme.typography.titleLarge
        val figures = if (small) large.copy(fontSize = SMALL, lineHeight = SMALL_LINE) else large
        val name = MaterialTheme.typography.bodySmall
        Box(contentAlignment = Alignment.CenterStart) {
            // With [lines], the tile is as high whatever the label says: the room of all of them is held, with the words in the middle of it.
            if (lines != null) {
                Column(Modifier.alpha(0f).clearAndSetSemantics {}) {
                    Text("", style = figures)
                    Text("", style = name, minLines = lines)
                }
            }
            Column {
                Text(kpiText(value), style = figures, color = ink)
                Text(
                    label, style = name, color = if (filled) colors.onPrimary else colors.onSurfaceVariant,
                    maxLines = lines ?: Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The [icon] of a number in its square of the theme's gold; on a [filled] tile, which is gold already, the square is a shade of it. */
@Composable
internal fun KpiIcon(@DrawableRes icon: Int, filled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val back = if (filled) colors.onPrimary.copy(alpha = SHADE) else colors.primary
    Box(Modifier.background(back, RoundedCornerShape(12.dp)).size(40.dp), Alignment.Center) { MsIcon(icon, 26.dp, colors.onPrimary) }
}

/** "2 h 05 min" with the figures as they are and the rest in the letters of the units. */
@Composable
internal fun kpiText(value: String): AnnotatedString {
    val unit = MaterialTheme.typography.labelLarge.run { SpanStyle(fontFamily = fontFamily, fontWeight = fontWeight, fontSize = fontSize) }
    return buildAnnotatedString {
        for (part in kpiParts(value)) if (part.first().isDigit()) append(part) else withStyle(unit) { append(part) }
    }
}

/** The [value] cut where figures begin and end; the separators inside a number, or an hour, stay in it. */
internal fun kpiParts(value: String): List<String> = PARTS.findAll(value).map { it.value }.toList()

private val PARTS = Regex("""\d(?:[\d.,:\u00A0\u202F']*\d)?|\D+""")
private const val SHADE = 0.13f

/** The figures of a tile that has little room: an hour with its seconds is whole in half a narrow row. */
private val SMALL = 18.sp
private val SMALL_LINE = 22.sp
