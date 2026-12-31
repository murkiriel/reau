package com.reau.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.reau.app.ui.components.KpiIcon
import com.reau.app.ui.components.SettingsGroup

/** A card that says why the page is as it is: its icon, a title and a sentence under it. */
@Composable
internal fun TripNotePanel(@DrawableRes icon: Int, @StringRes title: Int, @StringRes text: Int, tag: String) {
    SettingsGroup(null, null, listOf {
        Row(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) {}.testTag(tag), Arrangement.spacedBy(14.dp)) {
            KpiIcon(icon, filled = false)
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    })
}
