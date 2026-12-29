package com.reau.app.trips

import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Process
import android.os.SystemClock
import android.view.Surface
import java.io.File

/**
 * An H.264 encoder of the phone that writes an MP4 with no sound, of pictures drawn on its surface by [draw]. It asks for no priority over anything: the projection's encoder is one of real time, and this one is not. The
 * file says when each frame is by its number, so that it lasts the same however fast the phone made it, and nothing of when or where the trip was.
 *
 * Only proved on a phone: the tests on the computer have no encoder.
 */
internal class TripEncoder private constructor(private val pick: TripPick, private val draw: (Canvas, Int) -> Unit) : TripCamera {
    override val wide: Int get() = pick.size.upright

    override fun open(file: File): TripTake {
        val codec = MediaCodec.createByCodecName(pick.name)
        var surface: Surface? = null
        return runCatching {
            codec.configure(format(pick), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val input = codec.createInputSurface().also { surface = it }
            codec.start()
            val muxer = writing { MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4) }
            // A picture that lies in the file, its top to the left: a player turns it a quarter the way of the clock.
            muxer.setOrientationHint(pick.size.hint)
            Take(codec, input, muxer)
        }.onFailure {
            codec.release()
            surface?.release()
        }.getOrThrow()
    }

    private inner class Take(private val codec: MediaCodec, private val surface: Surface, private val muxer: MediaMuxer) : TripTake {
        private val info = MediaCodec.BufferInfo()
        private var track = -1
        private var posted = 0
        private var written = 0
        private var ended = false
        private val backlog = TripBacklog({ posted - written }, { drain(WAIT_US) })

        override fun shoot(frame: Int, wanted: () -> Unit) {
            backlog.catchUp(wanted)
            val canvas = surface.lockHardwareCanvas()
            try {
                stand(canvas)
                draw(canvas, frame)
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
            posted++
            // With the encoder behind, it is waited for a little, so that pictures do not pile up.
            drain(if (posted - written > BEHIND) WAIT_US else 0)
        }

        /** Has [draw] paint the standing picture of [WIDE] by [HIGH], whatever the size and the side of what the encoder takes. */
        private fun stand(canvas: Canvas) {
            val stand = pick.size.stand(WIDE)
            canvas.translate(stand.across, stand.down)
            canvas.rotate(stand.turn)
            canvas.scale(stand.scale, stand.scale)
        }

        override fun finish() {
            // A picture drawn by the hardware may still be on its way to the encoder, and one that comes after the end is lost: the ones drawn are waited for first.
            val settled = SystemClock.elapsedRealtime() + SETTLE_MS
            while (written < posted && SystemClock.elapsedRealtime() < settled) drain(WAIT_US)
            codec.signalEndOfInputStream()
            val until = SystemClock.elapsedRealtime() + END_MS
            while (!ended) {
                drain(WAIT_US)
                check(ended || SystemClock.elapsedRealtime() < until)
            }
            check(written > 0)
            writing { muxer.stop() }
        }

        /** Writes what the encoder has ready, waiting up to [waitUs] for the first. */
        private fun drain(waitUs: Long) {
            var wait = waitUs
            while (!ended) {
                val out = codec.dequeueOutputBuffer(info, wait)
                wait = 0
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                }
                if (out == MediaCodec.INFO_TRY_AGAIN_LATER) return
                if (out >= 0) write(out)
            }
        }

        private fun write(out: Int) {
            val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
            if (info.size > 0 && !config) {
                info.presentationTimeUs = written * US_PER_S / TripReel.FPS
                val picture = checkNotNull(codec.getOutputBuffer(out))
                // With no track the encoder never said what it writes: its own failure, not the file's.
                check(track >= 0)
                writing { muxer.writeSampleData(track, picture, info) }
                written++
            }
            ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            codec.releaseOutputBuffer(out, false)
        }

        override fun close() {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            surface.release()
            runCatching { muxer.release() }
        }
    }

    companion object {
        const val WIDE = 720
        const val HIGH = 1_280
        const val FULL_WIDE = 1_080
        private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val KEY_INTERVAL_S = 1
        private const val US_PER_S = 1_000_000L
        private const val WAIT_US = 20_000L
        private const val END_MS = 15_000L
        private const val SETTLE_MS = 1_000L
        private const val BEHIND = 4

        /** Android's `KEY_PRIORITY` for what may wait. */
        private const val NOT_REAL_TIME = 1

        private fun format(pick: TripPick) = MediaFormat.createVideoFormat(MIME, pick.size.wide, pick.size.high).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, pick.bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, TripReel.FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, KEY_INTERVAL_S)
            setInteger(MediaFormat.KEY_PRIORITY, NOT_REAL_TIME)
        }

        /** What [block] does to the file: what fails there would fail in any size, by any encoder ([TripFileFailed]). */
        private fun <T> writing(block: () -> T): T = runCatching(block).getOrElse { throw TripFileFailed(it) }

        /** Has the thread that calls it give way to what matters now; gives what puts it back. */
        fun behind(): () -> Unit {
            val tid = Process.myTid()
            val was = Process.getThreadPriority(tid)
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            return { Process.setThreadPriority(tid, was) }
        }

        /**
         * The phone's encoders, each with the sizes that it takes, in the order that they are to be tried ([tripPicks], with Full HD first when [fullHd]); [only] leaves sizes out, for the test on a phone. [draw]
         * paints a standing picture [WIDE] by [HIGH], scaled to each size.
         */
        fun cameras(draw: (Canvas, Int) -> Unit, fullHd: Boolean = false, only: (TripSize) -> Boolean = { true }): List<TripCamera> = runCatching {
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }.mapNotNull(::codecOf)
            tripPicks(codecs, fullHd).filter { only(it.size) }.map { TripEncoder(it, draw) }
        }.getOrDefault(emptyList())

        /** Null when [info] is no H.264 encoder, or says nothing of its pictures. */
        private fun codecOf(info: MediaCodecInfo): TripCodec? {
            val mime = info.supportedTypes.firstOrNull { it.equals(MIME, ignoreCase = true) } ?: return null
            val video = runCatching { info.getCapabilitiesForType(mime).videoCapabilities }.getOrNull() ?: return null
            val rates = video.bitrateRange
            return TripCodec(info.name, info.isHardwareAccelerated && !info.isSoftwareOnly, video::isSizeSupported, rates.lower..rates.upper)
        }
    }
}
