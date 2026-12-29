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
internal class TripEncoder private constructor(private val name: String, override val hardware: Boolean, private val draw: (Canvas, Int) -> Unit) : TripCamera {
    override fun open(file: File): TripTake {
        val codec = MediaCodec.createByCodecName(name)
        var surface: Surface? = null
        return runCatching {
            codec.configure(format(), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val input = codec.createInputSurface().also { surface = it }
            codec.start()
            Take(codec, input, MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4))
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

        override fun shoot(frame: Int) {
            val canvas = surface.lockHardwareCanvas()
            try {
                draw(canvas, frame)
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
            posted++
            // With the encoder behind, it is waited for a little, so that pictures do not pile up.
            drain(if (posted - written > BEHIND) WAIT_US else 0)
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
            muxer.stop()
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
                muxer.writeSampleData(track, checkNotNull(codec.getOutputBuffer(out)), info)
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
        private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val BITRATE = 4_000_000
        private const val KEY_INTERVAL_S = 1
        private const val US_PER_S = 1_000_000L
        private const val WAIT_US = 20_000L
        private const val END_MS = 15_000L
        private const val SETTLE_MS = 1_000L
        private const val BEHIND = 4

        /** Android's `KEY_PRIORITY` for what may wait. */
        private const val NOT_REAL_TIME = 1

        private fun format() = MediaFormat.createVideoFormat(MIME, WIDE, HIGH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, TripReel.FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, KEY_INTERVAL_S)
            setInteger(MediaFormat.KEY_PRIORITY, NOT_REAL_TIME)
        }

        /** Has the thread that calls it give way to what matters now; gives what puts it back. */
        fun behind(): () -> Unit {
            val tid = Process.myTid()
            val was = Process.getThreadPriority(tid)
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            return { Process.setThreadPriority(tid, was) }
        }

        /** The phone's encoders that take a picture of this size standing, the hardware ones first. */
        fun cameras(draw: (Canvas, Int) -> Unit): List<TripCamera> = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(MIME, ignoreCase = true) } &&
                    info.getCapabilitiesForType(MIME).videoCapabilities?.isSizeSupported(WIDE, HIGH) == true
            }.map { TripEncoder(it.name, it.isHardwareAccelerated && !it.isSoftwareOnly, draw) }.sortedByDescending { it.hardware }
        }.getOrDefault(emptyList())
    }
}
