package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.reau.app.ui.theme.REauSpace

/** One choice of a [GoldSelector]; [said] is what a screen reader hears for it, when the [label] would not do. */
internal class GoldOption(
    val label: String, val chosen: Boolean, val tag: String, val enabled: Boolean = true, val said: String? = null, val onClick: () -> Unit,
)

/** Choices side by side in one box, the chosen one filled with Ouro; [fill], they share the whole width. */
@Composable
internal fun GoldSelector(options: List<GoldOption>, modifier: Modifier = Modifier, fill: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Row(modifier.height(IntrinsicSize.Min).clip(shape).background(colors.surfaceContainer).border(1.dp, colors.outlineVariant, shape).selectableGroup()) {
        for (option in options) {
            val wide = if (fill) Modifier.weight(1f) else Modifier.widthIn(min = 56.dp)
            val said = option.said?.let { words -> Modifier.semantics { contentDescription = words } } ?: Modifier
            Box(
                wide.fillMaxHeight().heightIn(min = REauSpace.touch).alpha(if (option.enabled) 1f else 0.5f)
                    .background(if (option.chosen) colors.primary else Color.Transparent)
                    .selectable(selected = option.chosen, enabled = option.enabled, role = Role.RadioButton, onClick = option.onClick)
                    .padding(horizontal = 6.dp, vertical = 6.dp).then(said).testTag(option.tag),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    option.label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
                    color = if (option.chosen) colors.onPrimary else colors.onSurface,
                )
            }
        }
    }
}
