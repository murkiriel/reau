package com.reau.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.hairline
import com.reau.app.ui.theme.REauSpace

/** Asked before the place of now takes the place of the point that is kept: what goes, when there is a point, and what comes. Cancelar, or a tap outside, changes nothing. */
@Composable
internal fun ParkedAskDialog(card: ParkedCard, numbers: TripNumbers, today: Long, onCancel: () -> Unit, onUpdate: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    val old = card.point?.let {
        listOfNotNull(tripDayAndHour(it.atMs, it.offsetMin, today), card.meters?.let { meters -> TripParkedLook.distance(numbers, meters) }).joinToString(" · ")
    }
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.countsAsTouch().border(1.dp, hairline(0.22f), shape).testTag("parked_ask"),
        title = { Text(stringResource(R.string.parked_ask), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).border(1.dp, hairline(0.22f), MaterialTheme.shapes.medium)) {
                if (old != null) {
                    ParkedLine(R.drawable.ic_ms_delete, stringResource(R.string.parked_ask_old), old, false, "parked_ask_old")
                    HorizontalDivider(Modifier.padding(horizontal = 10.dp), color = hairline(0.22f))
                }
                val new = stringResource(R.string.parked_ask_new)
                ParkedLine(R.drawable.ic_ms_two_wheeler, new, stringResource(R.string.parked_ask_here), true, "parked_ask_new")
            }
        },
        confirmButton = {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onCancel, Modifier.weight(1f).heightIn(min = REauSpace.touch).testTag("parked_ask_cancel"), shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, colors.secondary), colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onSurface),
                ) { Text(stringResource(R.string.action_cancel), textAlign = TextAlign.Center) }
                Button(onUpdate, Modifier.weight(1f).heightIn(min = REauSpace.touch).testTag("parked_ask_confirm"), shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.parked_ask_do), textAlign = TextAlign.Center)
                }
            }
        },
        containerColor = colors.surfaceContainer,
        shape = shape,
    )
}

/** One of the two lines of the question: its icon, filled in Ouro for what comes ([filled]), and what it is about over what it is. */
@Composable
private fun ParkedLine(@DrawableRes icon: Int, label: String, what: String, filled: Boolean, tag: String) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(10.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val box = if (filled) Modifier.background(colors.primary, shape) else Modifier.background(Color.Transparent, shape).border(1.dp, hairline(0.22f), shape)
        Box(Modifier.size(30.dp).then(box), Alignment.Center) { MsIcon(icon, 18.dp, if (filled) colors.onPrimary else colors.onSurfaceVariant) }
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(what, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
        }
    }
}
