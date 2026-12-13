package com.reau.app.service

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import com.reau.app.video.PodDecoderLimits

/**
 * What the phone's H.264 decoder can do, for the Tripper Pod's choice of the picture's size ([com.reau.app.video.PodVideoPlan.chooseSize]): whether the best of its decoders sustains 1080p at 30 frames a second
 * (the frame size in either position, and the rate). The best is a hardware one; when it is a software one (a phone with no hardware H.264 decoder, which the claim of 1080p of its software one does not make
 * safe to rely on) or the reading fails, the answer is "could not be read" and the size stays at 720. Nothing here decides anything.
 */
internal object PodDecoderProbe {
    private const val AVC = "video/avc"
    private const val RATE = 30.0

    @Suppress("TooGenericExceptionCaught") // the codec list may refuse to answer on some phones: the answer is then "could not be read"
    fun read(): PodDecoderLimits = try {
        val best = decoders().sortedByDescending { it.isHardwareAccelerated }.firstOrNull()
        PodDecoderLimits.of(best?.isHardwareAccelerated) { best?.let(::takes1080p30) == true }
    } catch (ignored: Exception) {
        PodDecoderLimits.UNKNOWN
    }

    private fun decoders(): List<MediaCodecInfo> =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder && AVC in it.supportedTypes }

    /** Whether [decoder] takes a 1080p picture at 30 frames a second, upright or on its side. */
    private fun takes1080p30(decoder: MediaCodecInfo): Boolean {
        val video = decoder.getCapabilitiesForType(AVC).videoCapabilities ?: return false
        return video.areSizeAndRateSupported(1080, 1920, RATE) || video.areSizeAndRateSupported(1920, 1080, RATE)
    }
}
