package com.reau.app.ui

import androidx.annotation.StringRes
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.card.SlideInterval
import com.reau.app.card.WallpaperChanges
import com.reau.app.card.WallpaperExamples
import com.reau.app.card.WallpaperGallery
import com.reau.app.card.WallpaperGalleryState
import com.reau.app.card.WallpaperKind
import com.reau.app.card.WallpaperThumbnails
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.Segment
import com.reau.app.ui.components.SegmentRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ThumbWidth = 128.dp
private val ThumbHeight = 73.dp
private val MarkedSize = 28.dp
private val CheckSize = 22.dp
private val UnmarkedSize = 26.dp
private val RingWidth = 2.dp
private const val SCRIM_ALPHA = 0.5f
private const val BADGE_ALPHA = 0.75f

/** The smallest a moving picture's badge gets: what the theme's 12 sp measure with the phone's font as it comes, whatever the rider's font size. */
private val BADGE_SMALLEST = 12.dp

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
 * the circle in its corner marks it to be shown: one marked is the fixed wallpaper, two or more are the slides. The picture looked at has a white frame; a marked one has a seal, a full disc in
 * the primary colour with a check on it (with two or more marked, the number of its place in the slides instead of the check), and one not marked has a dark translucent disc with a white ring,
 * which reads on any picture, light or dark (09/12/2026: the thin check and ring drawn straight on the picture could not be told apart).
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
            val exampleTitle = example?.let { stringResource(it.title) }
            val slide = state.slideNumberOf(entry, WallpaperExamples.entryIds)
            val names = ThumbName(exampleTitle, if (example == null) state.numberOf(entry) else 0)
            GalleryThumb(entry, names, entry in state.marked, slide, entry == state.focus, gallery, onLook) { onMark(entry) }
        }
    }
}

/** How a miniature is named: an example by its own [example] title, one of the rider's by what it is and its [number]. */
private class ThumbName(val example: String?, val number: Int)

@Composable
private fun GalleryThumb(
    entry: String, names: ThumbName, marked: Boolean, slide: Int?, looked: Boolean, gallery: WallpaperGallery, onLook: (String) -> Unit, onMark: () -> Unit,
) {
    val context = LocalContext.current
    val version by WallpaperChanges.version.collectAsStateWithLifecycle()
    var picture by remember(entry) { mutableStateOf<ImageBitmap?>(null) }
    var stamp by remember(entry) { mutableStateOf<String?>(null) }
    var kind by remember(entry) { mutableStateOf(WallpaperKind.IMAGE) }
    // Decoded off the main thread, and again only when what it is made from changed (the old picture stays while the new one is made).
    LaunchedEffect(entry, version) {
        kind = withContext(Dispatchers.IO) { gallery.store(entry).kind() }
        val made = withContext(Dispatchers.IO) {
            val now = WallpaperThumbnails.stamp(gallery, entry)
            if (now == stamp && picture != null) null else now to WallpaperThumbnails.load(context, gallery, entry)
        }
        made?.let {
            stamp = it.first
            picture = it.second?.asImageBitmap()
        }
    }
    val title = names.example ?: stringResource(WallpaperWords.yours(kind), names.number)
    val state = when {
        slide != null -> stringResource(R.string.wallpaper_gallery_slide, slide)
        marked -> stringResource(R.string.wallpaper_gallery_marked)
        else -> stringResource(R.string.wallpaper_gallery_unmarked)
    }
    val markName = stringResource(R.string.wallpaper_gallery_mark, title)
    Column(Modifier.width(ThumbWidth)) {
        Box(
            Modifier.size(ThumbWidth, ThumbHeight).clip(MaterialTheme.shapes.small).background(Color.Black)
                .border(
                    if (looked) 2.dp else 1.dp,
                    if (looked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                    MaterialTheme.shapes.small,
                )
                .clickable(role = Role.Button, onClick = { onLook(entry) })
                .semantics {
                    contentDescription = title
                    stateDescription = state
                }.testTag("wallpaper_thumb_$entry"),
        ) {
            picture?.let { Image(it, null, Modifier.size(ThumbWidth, ThumbHeight), contentScale = ContentScale.FillBounds) }
            WallpaperWords.badge(kind)?.let { MovingBadge(it, Modifier.align(Alignment.BottomStart)) }
            // The mark has the whole of a 48 dp touch target, at the corner.
            Box(
                Modifier.align(Alignment.TopEnd).size(48.dp).clickable(role = Role.Checkbox, onClick = onMark)
                    // The name is the target's own (09/12/2026): the seal's number had none, and the rider's screen reader would not say which picture it was.
                    .semantics {
                        contentDescription = markName
                        stateDescription = state
                    }.testTag("wallpaper_mark_$entry"),
                contentAlignment = Alignment.Center,
            ) {
                GallerySeal(marked, slide)
            }
        }
        Text(title, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelSmall, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The small "video" or "GIF" on a moving picture: white on a dark patch, which reads over any picture. A screen reader hears it in the picture's own name. */
@Composable
private fun MovingBadge(@StringRes label: Int, modifier: Modifier) {
    val style = MaterialTheme.typography.labelSmall
    val smallest = with(LocalDensity.current) { badgeSmallest(style.fontSize) }
    Text(
        stringResource(label),
        modifier.padding(4.dp).clip(MaterialTheme.shapes.extraSmall).background(Color.Black.copy(alpha = BADGE_ALPHA))
            .padding(horizontal = 4.dp).clearAndSetSemantics {}.testTag("wallpaper_video_badge"),
        color = Color.White, style = style,
        // One line: at a big system font the word shrinks to the miniature's width ("animaç/ão"), and is cut with "…" if even that does not hold it.
        maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(minFontSize = smallest, maxFontSize = style.fontSize),
    )
}

/** [BADGE_SMALLEST] in the rider's own font scale, never over [drawn], the size the badge has when there is room. */
internal fun Density.badgeSmallest(drawn: TextUnit): TextUnit = BADGE_SMALLEST.toSp().let { if (it.value < drawn.value) it else drawn }

/**
 * The seal of the mark: marked, a full disc in the primary colour with a bold check, or [slide] (its place among two or more slides) in bold when it has one; not marked, a dark translucent disc
 * with a white ring. Both read over any picture; the name and the state are the touch target's, not the seal's.
 */
@Composable
private fun GallerySeal(marked: Boolean, slide: Int?) {
    if (marked) {
        Box(
            Modifier.size(MarkedSize).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                .border(1.dp, Color.Black.copy(alpha = SCRIM_ALPHA), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (slide != null) {
                Text(
                    slide.toString(), Modifier.clearAndSetSemantics {}, color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Black),
                )
            } else {
                MsIcon(R.drawable.ic_ms_check, CheckSize, MaterialTheme.colorScheme.onPrimary)
            }
        }
    } else {
        Box(
            Modifier.size(UnmarkedSize).clip(CircleShape).background(Color.Black.copy(alpha = SCRIM_ALPHA)).border(RingWidth, Color.White, CircleShape),
        )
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
