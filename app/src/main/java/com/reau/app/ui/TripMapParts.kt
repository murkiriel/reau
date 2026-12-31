package com.reau.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.reau.app.R

/** A small framed note on the drawing. */
@Composable
internal fun MapChip(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically, content,
    )
}

/** Under the path, so that nothing covers it: what is at the left of it, when there is something, and where the north is, turned by [turn] degrees as the drawing is. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MapFoot(turn: Float, left: (@Composable () -> Unit)?) {
    FlowRow(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), Arrangement.SpaceBetween, Arrangement.spacedBy(6.dp)) {
        if (left != null) left() else Spacer(Modifier)
        val north = stringResource(R.string.trip_north)
        val style = MaterialTheme.typography.bodySmall
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        MapChip(Modifier.clearAndSetSemantics { contentDescription = north }) {
            Text("↑", Modifier.rotate(turn), style = style, color = color)
            Text(north, style = style, color = color)
        }
    }
}
