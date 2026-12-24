package com.reau.app.dash.video

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import com.reau.app.data.RideDiagnostics

/**
 * The `encoder keys:` line of the ride log (a debug build's diagnosis; see [report]), apart from [EncoderReport]'s lines of the codec's choice and format: the codec's vendor
 * parameters that bear on rate and quality, and its support of two features. Nothing here is on the frame path, nothing changes how the encoder is built, and none of it throws.
 */
internal object EncoderKeys {
    /**
     * The `encoder keys:` line, told once when the codec opens and only in a debug build with [DashEncoder.reportCodecs] on ([wanted]): the vendor parameters the codec accepts
     * ([MediaCodec.getSupportedVendorParameters], API 31+) that bear on rate and quality ([relevantVendorKeys]), and whether it takes the `qp-bounds` and `intra-refresh`
     * features. Diagnosis only: nothing here changes the video, and whatever fails or is missing is said in the line and the codec goes on.
     */
    fun report(c: MediaCodec, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG, reportCodecs: Boolean = true) {
        if (!wanted(reportCodecs, debugBuild)) return
        runCatching {
            val all = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { c.supportedVendorParameters }.getOrNull() else null
            val caps = runCatching { c.codecInfo.getCapabilitiesForType(MIME) }.getOrNull()
            RideDiagnostics.log(
                "stream",
                keysLine(
                    c.name, Build.VERSION.SDK_INT, all,
                    FEATURE_QP_BOUNDS to caps?.let { featureOf(it, FEATURE_QP_BOUNDS) },
                    FEATURE_INTRA_REFRESH to caps?.let { featureOf(it, FEATURE_INTRA_REFRESH) },
                ),
            )
        }
    }

    /**
     * What the codec in [c] accepts of the two features the contained transitions use ([TransitionPolicy]), read in every build and once per codec that opens: its answers to `qp-bounds`
     * (only from API 31, where the quantiser keys exist) and `intra-refresh`. Anything the codec cannot say counts as no. Never throws.
     */
    fun accepts(c: MediaCodec): CodecAccepts = runCatching {
        val caps = c.codecInfo.getCapabilitiesForType(MIME)
        acceptsFrom(Build.VERSION.SDK_INT, featureOf(caps, FEATURE_QP_BOUNDS), featureOf(caps, FEATURE_INTRA_REFRESH))
    }.getOrDefault(CodecAccepts.NONE)

    /**
     * The codec's own default for the floor under the I-frame's quantiser, if its default format says one (`video-qp-i-min`), for the floor to go back to when a window ends; null when it says
     * nothing (then [TransitionPolicy.QP_I_MIN_RELAXED]) or cannot be read. Never throws.
     */
    fun defaultQpIMin(c: MediaCodec): Int? = runCatching {
        val format = c.codecInfo.getCapabilitiesForType(MIME).defaultFormat
        if (format.containsKey(TransitionPolicy.KEY_QP_I_MIN)) format.getInteger(TransitionPolicy.KEY_QP_I_MIN) else null
    }.getOrNull()

    /** The integer the running codec says it holds for [key] in its input format, or in its output format; null when it echoes none, there is no codec, or it cannot be read. Never throws. */
    fun echoedInt(c: MediaCodec?, key: String): Int? = c?.let { codec ->
        listOf({ codec.inputFormat }, { codec.outputFormat }).firstNotNullOfOrNull { read ->
            runCatching { read().takeIf { it.containsKey(key) }?.getInteger(key) }.getOrNull()
        }
    }

    /** The answers as [accepts] reads them: `qp-bounds` counts only from API 31 ([sdkInt]); an answer that is null (the codec could not say) is a no. */
    fun acceptsFrom(sdkInt: Int, qpBounds: Boolean?, intraRefresh: Boolean?): CodecAccepts =
        CodecAccepts(intraRefresh = intraRefresh == true, qpBounds = sdkInt >= Build.VERSION_CODES.S && qpBounds == true)

    /** Whether the `encoder keys:` line is told: a debug build, with the codec reports on. */
    fun wanted(reportCodecs: Boolean, debugBuild: Boolean): Boolean = reportCodecs && debugBuild

    /**
     * The vendor parameters of [all] that matter to the rate and the quality: a name with one of [VENDOR_WORDS] in it, whatever the case, in the codec's order. The word `rc.` counts
     * only as a segment of the name (at its start or after a `.`), so `vendor.x.src.mode` is not taken for rate control.
     */
    fun relevantVendorKeys(all: List<String>): List<String> =
        all.filter { name -> VENDOR_WORDS.any { name.contains(it, ignoreCase = true) && startsSegment(name, it) } }

    /** Whether [word] stands where a segment of [name] begins; only `rc.` is held to that, the other words are found anywhere. */
    private fun startsSegment(name: String, word: String): Boolean =
        word != RC_SEGMENT || name.startsWith(RC_SEGMENT, ignoreCase = true) || name.contains(".$RC_SEGMENT", ignoreCase = true)

    private const val RC_SEGMENT = "rc."

    /**
     * The text of [report]: `encoder keys: c2.mtk.avc.encoder: vendor parameters: 3 of 41 match [a, b, c]; qp-bounds=yes, intra-refresh=no`. [all] is what the codec lists (null: the
     * codec could not say, or [sdkInt] is under 31, which the line tells apart); each of [features] is a name and its answer (null: it could not be read, `unknown`).
     */
    fun keysLine(name: String, sdkInt: Int, all: List<String>?, vararg features: Pair<String, Boolean?>): String {
        val vendor = when {
            sdkInt < Build.VERSION_CODES.S -> "vendor parameters: not available below API 31"
            all == null -> "vendor parameters: could not be read"
            else -> relevantVendorKeys(all).let { "vendor parameters: ${it.size} of ${all.size} match ${it.joinToString(", ", "[", "]")}" }
        }
        val asked = features.joinToString(", ") { (feature, answer) -> "$feature=${answer?.let { if (it) "yes" else "no" } ?: "unknown"}" }
        return "encoder keys: $name: $vendor; $asked"
    }

    /** What the codec says of [feature] (null when it cannot say, as for a name its Android does not know). */
    private fun featureOf(caps: android.media.MediaCodecInfo.CodecCapabilities, feature: String): Boolean? =
        runCatching { caps.isFeatureSupported(feature) }.getOrNull()

    private const val FEATURE_QP_BOUNDS = "qp-bounds"
    private const val FEATURE_INTRA_REFRESH = "intra-refresh"

    /** The words that make a vendor parameter worth telling (rate control, I-frame size and quality, the group of pictures), whatever the case. */
    internal val VENDOR_WORDS = listOf("qp", "i.frame", "iframe", "intra", "bitrate", "rc.", ".rc", "rate-control", "gop", "frame.control")
    private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
}
