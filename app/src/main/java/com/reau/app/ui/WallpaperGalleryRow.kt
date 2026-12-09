package com.reau.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.card.SlideInterval
import com.reau.app.card.WallpaperChanges
import com.reau.app.card.WallpaperExamples
import com.reau.app.card.WallpaperGallery
import com.reau.app.card.WallpaperGalleryState
import com.reau.app.card.WallpaperThumbnails
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.Segment
import com.reau.app.ui.components.SegmentRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ThumbWidth = 128.dp
private val ThumbHeight = 73.dp

/** The gallery as it is now, read off the main thread each time something of the wallpaper changes ([WallpaperChanges]); null until the first reading. */
@Composable
internal fun rememberGalleryState(gallery: WallpaperGallery): State<WallpaperGalleryState?> {
    val version by WallpaperChanges.version.collectAsStateWithLifecycle()
    val state = remember { mutableStateOf<WallpaperGalleryState?>(null) }
    LaunchedEffect(version) { state.value = withContext(Dispatchers.IO) { gallery.state() } }
    return state
}

/**
 * The wallpaper's gallery: a row of small pictures, the rider's own first and the ten examples after them. Touching a picture looks at it (the preview and "Ajustar a imagem" are for it);
 * the circle in its corner marks it to be shown: one marked is the fixed wallpaper, two or more are the slides. The picture looked at has a frame, a marked one a filled circle.
 */
@Composable
internal fun WallpaperGalleryRow(state: WallpaperGalleryState, gallery: WallpaperGallery, onLook: (String) -> Unit, onMark: (String) -> Unit) {
    val entries = state.order(WallpaperExamples.entryIds)
    LazyRow(
        Modifier.testTag("wallpaper_gallery"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(entries, key = { it }) { entry ->
            val example = WallpaperExamples.ofEntry(entry)
            val title = example?.let { stringResource(it.title) }
                ?: stringResource(R.string.wallpaper_gallery_yours, state.users.size - state.users.indexOf(entry))
            GalleryThumb(entry, title, entry in state.marked, entry == state.focus, gallery, onLook) { onMark(entry) }
        }
    }
}

@Composable
private fun GalleryThumb(
    entry: String, title: String, marked: Boolean, looked: Boolean, gallery: WallpaperGallery, onLook: (String) -> Unit, onMark: () -> Unit,
) {
    val context = LocalContext.current
    val version by WallpaperChanges.version.collectAsStateWithLifecycle()
    var picture by remember(entry) { mutableStateOf<ImageBitmap?>(null) }
    var stamp by remember(entry) { mutableStateOf<String?>(null) }
    // Decoded off the main thread, and again only when what it is made from changed (the old picture stays while the new one is made).
    LaunchedEffect(entry, version) {
        val made = withContext(Dispatchers.IO) {
            val now = WallpaperThumbnails.stamp(gallery, entry)
            if (now == stamp && picture != null) null else now to WallpaperThumbnails.load(context, gallery, entry)
        }
        made?.let {
            stamp = it.first
            picture = it.second?.asImageBitmap()
        }
    }
    val state = stringResource(if (marked) R.string.wallpaper_gallery_marked else R.string.wallpaper_gallery_unmarked)
    val ring = MaterialTheme.colorScheme.primary
    Column(Modifier.width(ThumbWidth)) {
        Box(
            Modifier.size(ThumbWidth, ThumbHeight).clip(MaterialTheme.shapes.small).background(Color.Black)
                .border(if (looked) 2.dp else 1.dp, if (looked) ring else MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
                .clickable(role = Role.Button, onClick = { onLook(entry) })
                .semantics {
                    contentDescription = title
                    stateDescription = state
                }.testTag("wallpaper_thumb_$entry"),
        ) {
            picture?.let { Image(it, null, Modifier.size(ThumbWidth, ThumbHeight), contentScale = ContentScale.FillBounds) }
            // The mark has the whole of a 48 dp touch target, at the corner.
            Box(
                Modifier.align(Alignment.TopEnd).size(48.dp).clickable(role = Role.Checkbox, onClick = onMark)
                    .semantics { stateDescription = state }.testTag("wallpaper_mark_$entry"),
                contentAlignment = Alignment.Center,
            ) {
                MsIcon(
                    if (marked) R.drawable.ic_ms_check_circle else R.drawable.ic_ms_radio_button_unchecked, 24.dp, if (marked) ring else Color.White,
                    description = stringResource(R.string.wallpaper_gallery_mark, title),
                )
            }
        }
        Text(title, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** How long each of the slides stays, one of the four, shown only with two or more pictures marked. */
@Composable
internal fun SlideIntervalRow(chosen: SlideInterval, onChoose: (SlideInterval) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.wallpaper_interval_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.heightIn(min = 24.dp))
        SegmentRow {
            for (interval in SlideInterval.entries) {
                val label = when (interval) {
                    SlideInterval.TEN_SECONDS -> R.string.wallpaper_interval_10s
                    SlideInterval.THIRTY_SECONDS -> R.string.wallpaper_interval_30s
                    SlideInterval.ONE_MINUTE -> R.string.wallpaper_interval_1m
                    SlideInterval.FIVE_MINUTES -> R.string.wallpaper_interval_5m
                }
                Segment(stringResource(label), interval == chosen, "wallpaper_interval_${interval.seconds}", Modifier) { onChoose(interval) }
            }
        }
        Text(stringResource(R.string.wallpaper_interval_help), style = MaterialTheme.typography.bodySmall)
    }
}
