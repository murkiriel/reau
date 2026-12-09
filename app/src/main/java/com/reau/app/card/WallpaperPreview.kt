package com.reau.app.card

/**
 * What the settings' preview of the wallpaper is made of: the picture, nothing to show, or a picture that could not be made (a shortage of memory included). A preview that could not be made
 * is said as such ([Unavailable]); it never stays as the picture that was there before, which would pass for the new one.
 */
sealed interface WallpaperPreview<out T : Any> {
    class Ready<T : Any>(val picture: T) : WallpaperPreview<T>

    /** Nothing was to be drawn (no picture to look at): there is no preview, and nothing to explain. */
    data object Empty : WallpaperPreview<Nothing>

    /** The picture was there to be drawn and could not be: the rider is told, in words, that the preview is not shown. */
    data object Unavailable : WallpaperPreview<Nothing>

    companion object {
        /** The preview [make] gives; a failure of any kind, running out of memory included, is [Unavailable] ([failed] hears what it was, for the ride log). */
        @Suppress("TooGenericExceptionCaught") // whatever a decoder or the frame's reading throws is one outcome: the preview was not made
        fun <T : Any> of(failed: (Throwable) -> Unit = {}, make: () -> T?): WallpaperPreview<T> = try {
            make()?.let { Ready(it) } ?: Empty
        } catch (e: Exception) {
            failed(e)
            Unavailable
        } catch (e: OutOfMemoryError) {
            failed(e)
            Unavailable
        }
    }
}
