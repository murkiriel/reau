package com.reau.app.settings

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import com.reau.app.dash.video.VideoEncoder

/**
 * Whether the phone's processor is a MediaTek one, which decides the video encoder's default (since 03/12/2026: the software encoder of Android on MediaTek phones, the phone's
 * own on every other): on a MediaTek phone the dash's image froze with the phone's own encoder (`c2.mtk.avc.encoder`) and did not with the software one, the processor and battery
 * use being the same.
 *
 * Two signs, and either one is enough ([isMediaTek], pure, so the JVM tests cover it):
 * 1. The system's own word, `Build.SOC_MANUFACTURER` (API 31 and later): it contains `mediatek` or starts with `mtk`, whatever the case (`Mediatek`, `MediaTek`, `MTK`).
 * 2. The name of any AVC encoder the phone lists (not only the first one: a MediaTek phone may list a vendor or Android's own encoder before it): it starts with `c2.mtk.` or
 *    `omx.mtk.`, whatever the case. A phone of another maker never lists a `c2.mtk.` encoder, so this sign adds no false answer, and it catches a MediaTek phone where the system
 *    says nothing (API 29 and 30, an empty value, `unknown`) or says something else.
 *
 * `Build.HARDWARE` and `Build.BOARD` (`mt6893`...) are not read: they are a naming habit of the maker of each phone, not a field of the system that says what the processor is, so they add a
 * false answer (a board that starts with `mt` and is not MediaTek) and no true one that the two signs above miss (a MediaTek phone with no `c2.mtk.`/`OMX.MTK.` AVC encoder is not the
 * case the default is for).
 */
object MediaTekPhone {
    private val ENCODER_PREFIXES = listOf("c2.mtk.", "omx.mtk.")

    /**
     * Whether a phone is MediaTek by what it says: [socManufacturer] (`Build.SOC_MANUFACTURER`; null before API 31) and [avcEncoders], the names of the AVC encoders it lists (empty:
     * none, or not asked). The cases are in the class's KDoc.
     */
    fun isMediaTek(socManufacturer: String?, avcEncoders: Collection<String>): Boolean = socNamesMediaTek(socManufacturer) || mediaTekEncoder(avcEncoders)

    /** Whether `Build.SOC_MANUFACTURER` names MediaTek: contains `mediatek` or starts with `mtk`, whatever the case. */
    internal fun socNamesMediaTek(socManufacturer: String?): Boolean {
        val soc = socManufacturer?.trim()?.lowercase().orEmpty()
        return "mediatek" in soc || soc.startsWith("mtk")
    }

    /** Whether any of [avcEncoders] is a MediaTek one: its name starts with `c2.mtk.` or `omx.mtk.`, whatever the case. */
    internal fun mediaTekEncoder(avcEncoders: Collection<String>): Boolean =
        avcEncoders.any { name -> name.trim().lowercase().let { lower -> ENCODER_PREFIXES.any { lower.startsWith(it) } } }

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
            socNamesMediaTek(soc) || mediaTekEncoder(avcEncoders())
        }.getOrDefault(false)
    }

    /** One codec of the system's list as [avcEncoderNames] reads it: its name, whether it encodes, and the types it supports. */
    internal class CodecEntry(val name: String, val isEncoder: Boolean, val types: List<String>)

    /** The names of every AVC encoder (it encodes and supports `video/avc`, whatever the case), in the list's order: all of them, not only the first. */
    internal fun avcEncoderNames(codecs: List<CodecEntry>): List<String> =
        codecs.filter { it.isEncoder && it.types.any { type -> type.equals("video/avc", ignoreCase = true) } }.map { it.name }

    /** The system's list ([MediaCodecList.REGULAR_CODECS]), read without opening any codec. */
    private fun avcEncoders(): List<String> =
        avcEncoderNames(
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.map { info: MediaCodecInfo ->
                CodecEntry(info.name, info.isEncoder, info.supportedTypes.toList())
            },
        )
}
