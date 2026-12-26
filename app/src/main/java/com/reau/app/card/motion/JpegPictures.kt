package com.reau.app.card.motion

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** A Motion JPEG video: each sample is a photo of its own, opened by the phone, and only the ones that fall on an instant of the pack are. */
internal class JpegPictures(private val source: File, private val video: ContainerVideo, private val placer: MotionPlacer) {
    private val index = video.samples

    /** The size of the pictures: the first one's, kept for all. */
    private var sizes: MotionGeometry.Sizes? = null

    /** The last picture asked for did not open: what comes after the last that did is missing. */
    private var lost = false

    /** The excerpt into the pack of [run]; null when fewer than two pictures came. */
    fun read(run: MotionRun): MotionInfo? = ByteFile(source).use { file ->
        run.sink(MotionPace.frameMs(MotionPace.usualUs((0 until minOf(index.count, PACE_SAMPLES)).map(index::timeUs))), video.durationUs).use { sink ->
            feed(file, sink, run)
            val kept = sizes
            if (kept == null || !sink.keep()) {
                null
            } else {
                val left = run.startUs > 0 || video.durationUs > run.startUs + run.lengthUs
                val shorter = run.fellShort(lost, video.durationUs, sink.count, sink.frameMs)
                MotionInfo(video.codec.mime, kept.shownW, kept.shownH, sink.width, sink.height, sink.count, left, "mjpeg", shorter)
            }
        }
    }

    /** The samples from the one on the screen at the excerpt's start, while there is room. */
    private fun feed(file: ByteFile, sink: MotionSink, run: MotionRun) {
        var i = index.shownAt(run.startUs)
        while (i < index.count && !sink.full) {
            run.watch.check()
            val endUs = (if (i + 1 < index.count) index.timeUs(i + 1) else video.durationUs) - run.startUs
            // A damaged picture is left out: the next one fills its instants.
            if (sink.wants(endUs) && !sink.skips(endUs)) {
                val made = picture(file, i, run.maxSide)
                lost = made == null
                if (made != null) sink.until(endUs) { placer.picture(made) }
            }
            run.watch.at(sink.percent)
            i++
        }
    }

    /** Sample [i] as a bitmap, its longest side [maxSide] at most; null when it does not open. */
    fun picture(file: ByteFile, i: Int, maxSide: Int): Bitmap? = video.payload(file, i)?.let { opened(JpegTables.completed(it), maxSide) }

    private fun opened(jpeg: ByteArray, maxSide: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        // Each one is measured (it also refuses more pixels than any photo has): a later picture may claim a size the first did not.
        val own = MotionGeometry.sizes(options.outWidth, options.outHeight)
        val fitted = sizes ?: own.also { sizes = it }
        val kept = MotionGeometry.sizes(fitted.shownW, fitted.shownH, maxSide = maxSide)
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / (options.inSampleSize * 2) >= maxOf(kept.keptW, kept.keptH)) options.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)?.let { VideoPeek.exact(it, kept.keptW, kept.keptH) }
    }

    private companion object {
        const val PACE_SAMPLES = 90
    }
}
