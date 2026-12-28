package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.data.LogFiles
import com.reau.app.ui.components.hairline
import com.reau.app.ui.theme.LocalREauStatus
import com.reau.app.ui.theme.REauMono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The part of a log around one of its lines ([spot]), as [LogViewerScreen] shows the end of one: read once, off the main thread, and drawn as a lazy list. It opens with that line in sight, framed, some of what
 * came before it above.
 */
@Composable
internal fun LogAround(spot: LogFiles.Spot) {
    val read by produceState<Result<LogPart>?>(null, spot) {
        value = withContext(Dispatchers.IO) { runCatching { LogPart(LogFiles.around(spot, PART_BYTES)) } }
    }
    val part = read?.getOrNull()
    val list = rememberLazyListState()
    val above = with(LocalDensity.current) { ABOVE.roundToPx() }
    LaunchedEffect(part) { if (part != null) list.scrollToItem(part.line, -above) }
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    Column(Modifier.fillMaxSize().navigationBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(spot.file.name, style = REauMono, color = colors.onSurfaceVariant)
        if (read?.isFailure == true) Text(stringResource(R.string.log_viewer_unreadable), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        if (part == null) return@Column
        Text(stringResource(R.string.log_viewer_part_note), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        val framed = Modifier.border(1.dp, LocalREauStatus.current.info, shape).padding(6.dp).semantics { selected = true }.testTag("log_line")
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(shape).background(colors.surfaceContainerLowest).border(1.dp, hairline(0.14f), shape)
                .horizontalScroll(rememberScrollState()),
        ) {
            LazyColumn(state = list, contentPadding = PaddingValues(12.dp), modifier = Modifier.testTag("log_text")) {
                itemsIndexed(part.items, key = { index, _ -> index }) { index, block ->
                    Text(block, if (index == part.line) framed else Modifier, softWrap = false, color = colors.onSurface, style = REauMono)
                }
            }
        }
    }
}

/** Some of a log as the items of a lazy list ([LogLines]); the line it was opened at is the item [line], by itself. */
internal class LogPart(around: LogFiles.Around) {
    private val before = LogLines.items(around.before)
    val line = before.size
    val items: List<String> = before + around.line + LogLines.items(around.after)
}

/** As much as the end of a file has. */
private const val PART_BYTES = 256 * 1024

/** What is left above the line, for what led to it. */
private val ABOVE = 160.dp
