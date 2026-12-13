package com.reau.app.service

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import com.reau.app.video.PodDecoderLimits

/**
 * What the phone's H.264 decoder can do, for the Tripper Pod's choice of the picture's size ([com.reau.app.video.PodVideoPlan.chooseSize]): whether one of its decoders, a hardware one if there is any, sustains
 * 1080p at 30 frames a second (the frame size in either position, and the rate). A reading that fails is "could not be read": the size then stays at 720. Nothing here decides anything.
 */
internal object PodDecoderProbe {
    private const val AVC = "video/avc"
    private const val RATE = 30.0

    @Suppress("TooGenericExceptionCaught") // the codec list may refuse to answer on some phones: the answer is then "could not be read"
    fun read(): PodDecoderLimits = try {
        PodDecoderLimits(sustains(decoders()))
    } catch (ignored: Exception) {
        PodDecoderLimits.UNKNOWN
    }

    private fun decoders(): List<MediaCodecInfo> =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder && AVC in it.supportedTypes }

    /** Whether the best decoder (the hardware ones first) takes a 1080p picture at 30 frames a second, upright or on its side. */
    private fun sustains(decoders: List<MediaCodecInfo>): Boolean? {
        val best = decoders.sortedByDescending { it.isHardwareAccelerated }.firstOrNull() ?: return null
        val video = best.getCapabilitiesForType(AVC).videoCapabilities ?: return null
        return video.areSizeAndRateSupported(1080, 1920, RATE) || video.areSizeAndRateSupported(1920, 1080, RATE)
    }
}
