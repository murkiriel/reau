package com.reau.app.settings

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import com.reau.app.dash.video.VideoEncoder

/**
 * Whether the phone's processor is a MediaTek one, which decides the video encoder's default (the owner's decision of 03/12/2026: the software encoder of Android on MediaTek
 * phones, the phone's own on every other): on a MediaTek phone the dash's image froze with the phone's own encoder (`c2.mtk.avc.encoder`) and did not with the software one,
 * the processor and battery use being the same.
 *
 * Two ways to know, the first that answers wins ([isMediaTek], pure, so the JVM tests cover it):
 * 1. The system's own word, `Build.SOC_MANUFACTURER` (API 31 and later): `Mediatek`, `MediaTek` or `MTK`, whatever the case. When it names another maker (`QTI`, `Qualcomm`, `Samsung`...)
 *    the phone is not MediaTek, whatever the codecs are called.
 * 2. Where it says nothing (API 29 and 30, an empty value or `unknown`), the name of the AVC encoder the phone would pick by default (the first one of the system's list: what
 *    `MediaCodec.createEncoderByType` opens): `c2.mtk.` or `OMX.MTK.` at the start. That is also the very encoder the default is there to avoid.
 *
 * `Build.HARDWARE` and `Build.BOARD` (`mt6893`...) are not read: they are a naming habit of the maker of each phone, not a field of the system that says what the processor is, so they add a
 * false answer (a board that starts with `mt` and is not MediaTek) and no true one that the two ways above miss (a MediaTek phone with no `c2.mtk.`/`OMX.MTK.` AVC encoder is not the
 * case the default is for).
 */
object MediaTekPhone {
    private val SOC_NAMES = setOf("mediatek", "mtk")
    private val ENCODER_PREFIXES = listOf("c2.mtk.", "omx.mtk.")

    /**
     * Whether a phone is MediaTek by what it says: [socManufacturer] (`Build.SOC_MANUFACTURER`; null before API 31) and [defaultAvcEncoder], the name of the AVC encoder it
     * would open by default (null: none, or not asked). The cases are in the class's KDoc.
     */
    fun isMediaTek(socManufacturer: String?, defaultAvcEncoder: String?): Boolean {
        val soc = socManufacturer?.trim().orEmpty()
        if (socSaysSomething(soc)) return soc.lowercase() in SOC_NAMES
        val encoder = defaultAvcEncoder?.trim()?.lowercase().orEmpty()
        return ENCODER_PREFIXES.any { encoder.startsWith(it) }
    }

    /** Whether `Build.SOC_MANUFACTURER` names a maker: not null, not empty and not the system's `unknown`. */
    internal fun socSaysSomething(socManufacturer: String?): Boolean {
        val soc = socManufacturer?.trim().orEmpty()
        return soc.isNotEmpty() && !soc.equals("unknown", ignoreCase = true)
    }

    /** The encoder REau uses when the rider never chose one: Android's software encoder on a MediaTek phone, the phone's own on any other. */
    fun encoderDefault(mediaTek: Boolean): VideoEncoder = if (mediaTek) VideoEncoder.SOFTWARE else VideoEncoder.PHONE

    /** What the ride log says after the encoder that came from the default of a MediaTek phone, so a log never leaves the doubt of a choice. */
    const val DEFAULT_NOTE = "default: MediaTek"

    /**
     * The note of the line of the encoder in use ([com.reau.app.dash.video.EncoderReport.pickLine]) with, after it, the one that says the encoder asked was the default of a MediaTek phone
     * ([fromDefault]) and not the rider's choice: `software encoder asked: c2.android.avc.encoder first; default: MediaTek`, or only the second when there is no first (null when there is neither).
     */
    fun withDefaultNote(note: String?, fromDefault: Boolean): String? =
        listOfNotNull(note, DEFAULT_NOTE.takeIf { fromDefault }).joinToString("; ").ifEmpty { null }

    /** Asked once per process: the processor does not change, and the system's list is not read at every load of the settings. */
    val current: Boolean by lazy {
        runCatching {
            val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER else null
            isMediaTek(soc, if (socSaysSomething(soc)) null else defaultAvcEncoder())
        }.getOrDefault(false)
    }

    /** The name of the AVC encoder the system opens by default: the first of its list (the same order [MediaCodecList] gives `createEncoderByType`), without opening any. */
    private fun defaultAvcEncoder(): String? =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .firstOrNull { info: MediaCodecInfo -> info.isEncoder && info.supportedTypes.any { it.equals("video/avc", ignoreCase = true) } }
            ?.name
}
