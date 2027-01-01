package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.bikes.BikeShown
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.theme.REauSpace

/**
 * The motorcycle that the app is about, over "Dados da moto": its name in large letters, the pencil of its nickname and, with two or more, the button to change to another, which is of their list when this is the only
 * one and there are trips of one deleted ([alone]). With one alone, [add] has the button that adds
 * another, where it can be; without the switch, with one alone, [toList] has the button to their list, where the first of the other panel is connected. [note] is a short line under it: why the panel's mode stayed as it was.
 */
@Composable
internal fun BikeCard(
    bike: BikeShown, several: Boolean, note: String?, onRename: () -> Unit, onChange: () -> Unit, add: BikeAdd? = null, alone: Boolean = false,
    toList: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val title = bikeTitle(bike)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.primary).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 16.dp)
                .testTag("moto_card"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(top = 8.dp).semantics(mergeDescendants = true) { heading() }) {
                    Text(title, Modifier.testTag("moto_name"), style = MaterialTheme.typography.headlineSmall, color = colors.onPrimary)
                    Text(bikeSub(bike), style = MaterialTheme.typography.bodyMedium, color = colors.onPrimary)
                }
                IconButton(onRename, Modifier.size(48.dp).testTag("moto_rename")) {
                    MsIcon(R.drawable.ic_ms_edit, 24.dp, colors.onPrimary, description = stringResource(R.string.moto_rename, title))
                }
            }
            if (several) {
                CardButton(stringResource(if (alone) R.string.moto_list else R.string.moto_change), "moto_change", onChange)
            } else if (toList) {
                CardButton(stringResource(R.string.moto_list), "moto_change", onChange)
            } else if (add?.enabled == true) {
                CardButton(stringResource(if (add.going) R.string.moto_add_stop else R.string.moto_add), "moto_card_add", add.onClick)
            }
        }
        if (note != null) {
            Text(note, Modifier.padding(horizontal = 4.dp).testTag("moto_note"), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun CardButton(label: String, tag: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick, Modifier.fillMaxWidth().padding(end = 8.dp).heightIn(min = REauSpace.touch).testTag(tag),
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(containerColor = colors.onPrimary, contentColor = colors.primary),
    ) { Text(label) }
}
