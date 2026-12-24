package com.reau.app.card

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * The small pictures of the gallery, with what the dash will get as far as it can be: the finished frame of a picture that is kept (framed as the rider framed it), else, for an example not
 * yet kept, the example itself. Decoded at a fraction of their size, off the main thread (a file is read).
 */
object WallpaperThumbnails {
    /** One side in four: 132×75 of the dash's 526×300, enough for a thumbnail and light to keep. */
    private const val SAMPLE = 4

    /** A stamp of what the thumbnail of [entry] is made from: it is the same while the picture is, so the screen does not decode it again. */
    fun stamp(gallery: WallpaperGallery, entry: String): String {
        val frame = gallery.store(entry).frameFile
        return "${frame.lastModified()}:${frame.length()}"
    }

    /** The thumbnail of [entry]; null when there is none to be had (a file that does not decode is a thumbnail that is not there). */
    fun load(context: Context, gallery: WallpaperGallery, entry: String): Bitmap? = runCatching {
        val options = BitmapFactory.Options().apply { inSampleSize = SAMPLE }
        val store = gallery.store(entry)
        val example = WallpaperExamples.ofEntry(entry)
        when {
            store.hasPicture() && store.rebuildFrame() -> BitmapFactory.decodeFile(store.frameFile.path, options)
            example != null -> context.resources.openRawResource(example.image).use { BitmapFactory.decodeStream(it, null, options) }
            else -> null
        }
    }.getOrNull()
}
