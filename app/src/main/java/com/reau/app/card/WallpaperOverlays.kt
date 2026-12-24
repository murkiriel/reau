package com.reau.app.card

/**
 * What is drawn over the picture in the wallpaper mode: nothing but the low battery's pill. The picture the rider chose is the whole of the dash, so the info ring, the volume card,
 * the call card and the joystick's legend are not drawn there, whatever their switches say (the maneuver ring is the dash's own and is never sent: [com.reau.app.dash.DashSession.wallpaperMode]).
 * The title and the joystick's behaviour are not touched: only what sits on the picture.
 */
object WallpaperOverlays {
    /** [shown], the card of the switch's own overlay, as the compositor is to draw it: none in the wallpaper mode ([wallpaper]), as it is anywhere else. */
    fun <T : Any> drawn(wallpaper: Boolean, shown: T?): T? = if (wallpaper) null else shown

    /** Whether the info ring is drawn: [wanted] by the switch, and not in the wallpaper mode. */
    fun infoRing(wallpaper: Boolean, wanted: Boolean): Boolean = wanted && !wallpaper
}
