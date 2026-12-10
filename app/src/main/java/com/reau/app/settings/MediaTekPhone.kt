package com.reau.app.settings

import android.content.Context
import android.content.SharedPreferences
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import androidx.core.content.edit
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
    val current: Boolean by lazy { runCatching { ask() }.getOrNull() ?: false }

    /**
     * What the system says, to decide [current]: true when the processor's maker or any AVC encoder says MediaTek, false when something was there to say it was not, and null when nothing
     * was (no processor named, as before API 31 or with `unknown`, and an empty codec list with it): the answer is then false, as always, but it is not one to keep ([MediaTekVerdict.inPrefs]).
     */
    internal fun verdictOf(socManufacturer: String?, avcEncoders: Collection<String>): Boolean? = when {
        isMediaTek(socManufacturer, avcEncoders) -> true
        avcEncoders.isEmpty() && socManufacturer.orEmpty().trim().let { it.isEmpty() || it.equals("unknown", ignoreCase = true) } -> null
        else -> false
    }

    /** The two signs of the class's KDoc, asked of the system: the second one builds the codec list, which costs 70 ms in a debug build (profile of 10/12/2026). */
    internal fun ask(): Boolean? {
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER else null
        return if (socNamesMediaTek(soc)) true else verdictOf(soc, avcEncoders())
    }

    @Volatile private var kept: Boolean? = null

    /**
     * [current] for the app: the same answer, read from the preferences file of the verdict when it was asked on this build of the system (the settings' load asks it at every start of the
     * process, and the codec list cost 70 ms of the main thread's opening). Once per process.
     */
    fun currentKept(context: Context): Boolean = kept ?: synchronized(this) {
        val file = context.applicationContext.getSharedPreferences(MediaTekVerdict.FILE, Context.MODE_PRIVATE)
        kept ?: MediaTekVerdict.inPrefs(file, Build.FINGERPRINT.orEmpty(), ::ask).also { kept = it }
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

/**
 * The answer of [MediaTekPhone.ask] kept in a preferences file of its own, so the system's codec list (70 ms of the main thread in a debug build: profile of the cold start of 10/12/2026) is built once
 * per build of the system and not at every start of the process. Its own file because the settings' file being empty is how the migrations know a new install ([SettingsStore]).
 */
internal object MediaTekVerdict {
    const val FILE = "mediatek_phone"
    private const val KEY = "verdict"

    /** Bump it when [MediaTekPhone.ask] changes what it answers, so a verdict kept by an older build is not trusted. */
    private const val RULE = 1

    /** What the kept verdict is stored as: the rule, the system's build and the answer; read back only when the first two are the ones of now ([kept]). */
    fun line(fingerprint: String, verdict: Boolean): String = "$RULE|$fingerprint|$verdict"

    /** The verdict kept as [line] wrote it, or null when nothing is kept, it is of another system build (an update of Android may change the codec list) or it is not readable. */
    fun kept(stored: String?, fingerprint: String): Boolean? {
        val parts = stored?.split('|') ?: return null
        if (parts.size != 3 || parts[0] != RULE.toString() || parts[1] != fingerprint) return null
        return parts[2].toBooleanStrictOrNull()
    }

    /**
     * The answer of [ask] kept in [prefs] under the system's build ([fingerprint]): the first start after an install or an update of Android asks (and writes it), every other start reads it.
     * An answer that failed, or that is null (the system had nothing to say: [MediaTekPhone.verdictOf]), is false as in [MediaTekPhone.current], is not kept, and the next start asks again.
     */
    fun inPrefs(prefs: SharedPreferences, fingerprint: String, ask: () -> Boolean?): Boolean {
        kept(prefs.getString(KEY, null), fingerprint)?.let { return it }
        val answer = runCatching(ask).getOrNull()
        if (answer != null) prefs.edit { putString(KEY, line(fingerprint, answer)) }
        return answer ?: false
    }
}
