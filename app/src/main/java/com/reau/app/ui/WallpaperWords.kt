package com.reau.app.ui

import androidx.annotation.StringRes
import com.reau.app.R
import com.reau.app.card.WallpaperKind

/** The words the wallpaper's screens use for a picture, by what it is ([WallpaperKind]). */
object WallpaperWords {
    @StringRes
    fun title(kind: WallpaperKind): Int = pick(kind, R.string.card_title, R.string.card_title_video, R.string.card_title_gif)

    @StringRes
    fun remove(kind: WallpaperKind): Int =
        pick(kind, R.string.action_wallpaper_remove, R.string.action_wallpaper_remove_video, R.string.action_wallpaper_remove_gif)

    @StringRes
    fun adjust(kind: WallpaperKind): Int =
        pick(kind, R.string.action_wallpaper_adjust, R.string.action_wallpaper_adjust_video, R.string.action_wallpaper_adjust_gif)

    /** The name of one of the rider's own, with its number. */
    @StringRes
    fun yours(kind: WallpaperKind): Int =
        pick(kind, R.string.wallpaper_gallery_yours, R.string.wallpaper_gallery_your_video, R.string.wallpaper_gallery_your_gif)

    /** The seal on a miniature that moves; null for a still picture. */
    @StringRes
    fun badge(kind: WallpaperKind): Int? = when (kind) {
        WallpaperKind.IMAGE -> null
        WallpaperKind.VIDEO -> R.string.wallpaper_badge_video
        WallpaperKind.GIF -> R.string.wallpaper_badge_gif
    }

    /** The cut's screen, which only takes what moves. */
    @StringRes
    fun cutTitle(kind: WallpaperKind): Int = if (kind == WallpaperKind.GIF) R.string.wallpaper_cut_title_gif else R.string.wallpaper_cut_title

    private fun pick(kind: WallpaperKind, image: Int, video: Int, gif: Int): Int = when (kind) {
        WallpaperKind.IMAGE -> image
        WallpaperKind.VIDEO -> video
        WallpaperKind.GIF -> gif
    }
}
