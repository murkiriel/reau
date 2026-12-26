package com.reau.app.ui

import com.reau.app.R
import com.reau.app.card.WallpaperKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The words of the wallpaper's screens follow what the picture is. */
class WallpaperWordsTest {
    private fun words(kind: WallpaperKind) = listOf(
        WallpaperWords.title(kind), WallpaperWords.remove(kind), WallpaperWords.adjust(kind), WallpaperWords.yours(kind), WallpaperWords.badge(kind),
    )

    @Test
    fun `an image, a video and a GIF each have their own words`() {
        assertEquals(
            listOf(R.string.card_title, R.string.action_wallpaper_remove, R.string.action_wallpaper_adjust, R.string.wallpaper_gallery_yours, null),
            words(WallpaperKind.IMAGE),
        )
        assertEquals(
            listOf(
                R.string.card_title_video, R.string.action_wallpaper_remove_video, R.string.action_wallpaper_adjust_video,
                R.string.wallpaper_gallery_your_video, R.string.wallpaper_badge_video,
            ),
            words(WallpaperKind.VIDEO),
        )
        assertEquals(
            listOf(
                R.string.card_title_gif, R.string.action_wallpaper_remove_gif, R.string.action_wallpaper_adjust_gif,
                R.string.wallpaper_gallery_your_gif, R.string.wallpaper_badge_gif,
            ),
            words(WallpaperKind.GIF),
        )
        assertNull(WallpaperWords.badge(WallpaperKind.IMAGE))
        assertEquals(R.string.wallpaper_cut_title_gif, WallpaperWords.cutTitle(WallpaperKind.GIF))
        assertEquals(R.string.wallpaper_cut_title, WallpaperWords.cutTitle(WallpaperKind.VIDEO))
    }
}
