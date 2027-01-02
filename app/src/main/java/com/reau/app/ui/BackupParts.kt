package com.reau.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.backup.BackupCounts
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.hairline
import com.reau.app.ui.theme.REauSpace

/** The three numbers side by side, or one under the other when a word of them would be cut. [counts] null, while they are being counted, holds their room. */
@Composable
internal fun BackupNumbers(counts: BackupCounts?) {
    val language = displayLocale().language
    val all = listOf(R.plurals.backup_trips to counts?.trips, R.plurals.backup_bikes to counts?.bikes, R.plurals.backup_photos to counts?.pictures)
        .map { (name, number) -> (number ?: 0).let { it to pluralStringResource(name, formOf(it, language), it) } }
    val (large, small) = MaterialTheme.typography.headlineSmall to MaterialTheme.typography.bodySmall
    val shown = Modifier.fillMaxWidth().then(if (counts == null) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier).testTag("backup_numbers")
    BoxWithConstraints(shown) {
        val words = all.flatMap { (number, said) -> listOf("$number" to large, labelOf(number, said) to small) }
        if (wordsFit(words, maxWidth / all.size - 8.dp)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                all.forEachIndexed { at, (number, said) ->
                    if (at > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(hairline(0.3f)))
                    Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = said }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$number", style = large)
                        Text(labelOf(number, said), style = small, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                for ((number, said) in all) {
                    Row(
                        Modifier.clearAndSetSemantics { contentDescription = said }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                    ) {
                        Text("$number", style = large)
                        Text(labelOf(number, said), style = small, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** The number whose form the words of [number] take. Android has 0 as one in Portuguese ("0 foto"), where it is said as many; French says it as one, and Hindi may. */
internal fun formOf(number: Int, language: String): Int = if (number == 0 && language == "pt") 2 else number

/** What [said] ("48 trajetos") is without its number. */
internal fun labelOf(number: Int, said: String): String = said.replace("$number", "").trim()

/** One of the two large buttons: its icon, what it does and [sub], where to. */
internal class BackupTile(@param:DrawableRes val icon: Int, val title: String, val sub: String, val tag: String, val gold: Boolean, val onClick: () -> Unit)

/** The two side by side and equally high, or one under the other when a word of them would be cut. */
@Composable
internal fun BackupTiles(tiles: List<BackupTile>, enabled: Boolean) {
    val (title, sub) = MaterialTheme.typography.titleMedium to MaterialTheme.typography.bodySmall
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val words = tiles.flatMap { listOf(it.title to title, it.sub to sub) }
        if (wordsFit(words, (maxWidth - 12.dp) / tiles.size - 16.dp)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
                for (tile in tiles) Tile(tile, enabled, Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) { for (tile in tiles) Tile(tile, enabled, Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
private fun Tile(tile: BackupTile, enabled: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    val ground = if (tile.gold) Modifier.background(colors.primary) else Modifier.background(colors.surfaceContainer).border(1.dp, hairline(0.3f), shape)
    val ink = if (tile.gold) colors.onPrimary else colors.onSurface
    Column(
        modifier.alpha(if (enabled) 1f else DIMMED).clip(shape).then(ground).clickable(enabled = enabled, role = Role.Button, onClick = tile.onClick)
            .heightIn(min = REauSpace.touch).padding(horizontal = 8.dp, vertical = 16.dp).testTag(tile.tag),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        MsIcon(tile.icon, 34.dp, ink, Modifier.padding(bottom = 6.dp))
        Text(tile.title, style = MaterialTheme.typography.titleMedium, color = ink, textAlign = TextAlign.Center)
        Text(tile.sub, style = MaterialTheme.typography.bodySmall, color = if (tile.gold) ink else colors.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** What is to be known, beside a line of gold. */
@Composable
internal fun BackupNote(text: String, tag: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).semantics(mergeDescendants = true) {}.testTag(tag), Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        Text(text, Modifier.weight(1f).padding(vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun backupTiles(onSave: () -> Unit, onBring: () -> Unit): List<BackupTile> = listOf(
    BackupTile(R.drawable.ic_ms_upload, stringResource(R.string.backup_save), stringResource(R.string.backup_save_sub), "backup_save", true, onSave),
    BackupTile(R.drawable.ic_ms_download, stringResource(R.string.backup_bring), stringResource(R.string.backup_bring_sub), "backup_bring", false, onBring),
)

/** Whether the widest word of each text is no wider than [room], in the size that the phone's letters have now. */
@Composable
private fun wordsFit(texts: List<Pair<String, TextStyle>>, room: Dp): Boolean {
    val measurer = rememberTextMeasurer()
    val most = with(LocalDensity.current) { room.roundToPx() }
    return remember(texts, most, measurer) {
        texts.all { (text, style) -> text.split(' ').all { measurer.measure(it, style, softWrap = false).size.width <= most } }
    }
}

private const val DIMMED = 0.45f

/** How far it has gone: by the trips, or with nothing to count by. */
@Composable
internal fun BackupProgress(ui: BackupUi) {
    val gone = backupProgress(ui)
    if (gone == null) {
        if (ui.prepares) Text(stringResource(R.string.headline_preparing), Modifier.testTag("backup_preparing"), style = MaterialTheme.typography.bodyMedium)
        CalmBar(Modifier.fillMaxWidth().testTag("backup_bar"))
    } else {
        val (done, of) = gone
        Text(stringResource(R.string.backup_progress, done, of), Modifier.testTag("backup_progress"), style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator({ done.toFloat() / of }, Modifier.fillMaxWidth().testTag("backup_bar"))
    }
}

/** A line of the page with nothing around it. */
@Composable
internal fun BackupSaid(text: String, tag: String) =
    Text(text, Modifier.fillMaxWidth().testTag(tag), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
