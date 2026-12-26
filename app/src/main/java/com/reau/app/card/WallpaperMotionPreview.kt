package com.reau.app.card

import android.graphics.Bitmap
import android.os.SystemClock
import com.reau.app.card.motion.MotionPack
import com.reau.app.data.RideDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

/** The movement in the wallpaper screen's preview: the picture the preview shows ([CardPainter.preview]), round and round, when it moves. */
object WallpaperMotionPreview {
    /** The store of the picture the preview shows: the one looked at, else the first of the marked ones when the rider's own is what the dash gets; null for a built-in picture. */
    fun storeOf(gallery: WallpaperGallery, image: String?): WallpaperStore? {
        val state = gallery.state()
        state.focus?.let(gallery::store)?.takeIf { it.hasPicture() }?.let { return it }
        val store = state.playlist(WallpaperExamples.entryIds).firstOrNull()?.let(gallery::store)
        return store?.takeIf { CardChoice.tries(image, it.hasPicture()).firstNotNullOfOrNull { entry -> entry.kind } == CardKind.OWN }
    }

    /** Gives [show] each picture of the movement until the coroutine is cancelled; returns at once for a still picture. Off the main thread: it reads files, and may draw the pictures again. */
    @Suppress("TooGenericExceptionCaught") // whatever a file or a decoder throws leaves the still preview
    suspend fun play(gallery: WallpaperGallery, image: String?, show: (Bitmap) -> Unit) {
        try {
            val store = storeOf(gallery, image)?.takeIf { it.hasMotion() } ?: return
            val context = currentCoroutineContext()
            val file = store.rebuildMotion { !context.isActive } ?: return
            MotionPack.Reader(file).use { reader ->
                // A new bitmap for each picture: the one on the screen is never drawn into.
                MotionPlayback<Bitmap>({ true }, { jpeg, _ -> WallpaperImaging.decodeMotionPicture(jpeg, null) }, show, SystemClock::elapsedRealtime).play(reader)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RideDiagnostics.log("wallpaper", "the preview's movement failed (${e.javaClass.simpleName})")
        } catch (e: OutOfMemoryError) {
            RideDiagnostics.log("wallpaper", "the preview's movement failed (${e.javaClass.simpleName})")
        }
    }
}
