package com.reau.app.card.motion

/** What a file is by its first bytes, never by its name: it says which reader of [MotionReaders] takes it. */
enum class MotionKind {
    GIF,
    WEBP,

    /** A PNG that says it is animated, or one whose head does not say yet: its reader does. */
    PNG,

    /** A photo's format: no reader, it goes on as a photo. */
    STILL,

    /** A sequence of pictures in the boxes of a video (AVIF, HEIF): tried as a video, and a photo when that does not work. */
    SEQUENCE,

    /** A container of video REau knows by its bytes. */
    VIDEO,

    /** Anything else: the phone's extractor says whether it is a video. */
    UNKNOWN,
}

object MotionSniff {
    /** How many bytes from the start [kind] wants: enough for the colour profile a PNG may carry before it says whether it is animated (and two packets of a transport stream). */
    const val HEAD_BYTES = 4096

    private val SEQUENCE_BRANDS = setOf("avis", "msf1", "hevc", "hevx", "avcs")
    private val STILL_BRANDS = SEQUENCE_BRANDS + setOf("avif", "heic", "heix", "heim", "heis", "mif1", "miaf", "jxl ", "crx ")
    private const val TS_PACKET = 188
    private const val TS_SYNC = 0x47.toByte()

    // WebP says in its extended header whether it moves.
    private const val WEBP_FLAGS_AT = 20
    private const val WEBP_ANIMATION = 0x02

    /**
     * Whether what begins with [head] may be a moving picture: what the store asks before it gives a choice the larger limits and hands it to the reader. The formats that are only ever one
     * still picture, a WebP with no animation among them, go the photo's way, untouched.
     */
    fun mayMove(head: ByteArray): Boolean = when (kind(head)) {
        MotionKind.STILL -> false
        MotionKind.WEBP -> head.says(12, "VP8X") && head.size > WEBP_FLAGS_AT && head[WEBP_FLAGS_AT].toInt() and WEBP_ANIMATION != 0
        else -> head.size >= MIN_HEAD
    }

    /** Fewer bytes than this are no picture at all. */
    private const val MIN_HEAD = 4

    fun kind(head: ByteArray): MotionKind = when {
        head.says(0, "GIF87a") || head.says(0, "GIF89a") -> MotionKind.GIF
        head.says(0, "RIFF") && head.says(8, "WEBP") -> MotionKind.WEBP
        head.says(4, "ftyp") -> boxes(head)
        head.begins(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> pngKind(head)
        isStill(head) -> MotionKind.STILL
        isVideo(head) -> MotionKind.VIDEO
        else -> MotionKind.UNKNOWN
    }

    private fun boxes(head: ByteArray): MotionKind {
        val major = head.word(8)
        if (major !in STILL_BRANDS) return MotionKind.VIDEO
        val size = (0 until 4).fold(0) { value, i -> value shl 8 or (head[i].toInt() and 0xFF) }.coerceIn(0, head.size)
        val brands = listOf(major) + (16..size - 4 step 4).map { head.word(it) }
        return if (brands.any { it in SEQUENCE_BRANDS }) MotionKind.SEQUENCE else MotionKind.STILL
    }

    private fun isStill(head: ByteArray): Boolean =
        head.begins(0xFF, 0xD8, 0xFF) || head.begins(0x89, 0x50, 0x4E, 0x47) || head.says(0, "BM") ||
            head.begins(0x49, 0x49, 0x2A, 0x00) || head.begins(0x4D, 0x4D, 0x00, 0x2A) || head.begins(0x00, 0x00, 0x01, 0x00)

    private fun isVideo(head: ByteArray): Boolean = isStream(head) || isBoxless(head) ||
        head.begins(0x1A, 0x45, 0xDF, 0xA3) || // Matroska, WebM
        head.says(0, "FLV") || head.says(0, "OggS") || head.says(0, "RIFF") && head.says(8, "AVI ")

    /** MPEG program, elementary and transport streams. */
    private fun isStream(head: ByteArray): Boolean = head.begins(0x00, 0x00, 0x01, 0xBA) || head.begins(0x00, 0x00, 0x01, 0xB3) ||
        head.size > TS_PACKET * 2 && (0..2).all { head[it * TS_PACKET] == TS_SYNC }

    /** QuickTime without the "ftyp" box. */
    private fun isBoxless(head: ByteArray): Boolean = head.says(4, "moov") || head.says(4, "mdat") || head.says(4, "wide")

    private fun ByteArray.says(at: Int, text: String): Boolean = size >= at + text.length && text.indices.all { this[at + it] == text[it].code.toByte() }

    private fun ByteArray.begins(vararg bytes: Int): Boolean = size >= bytes.size && bytes.indices.all { this[it] == bytes[it].toByte() }

    private fun ByteArray.word(at: Int): String = if (size >= at + 4) String(this, at, 4, Charsets.ISO_8859_1) else ""
}

private const val PNG_SIGNATURE = 8L
private const val PNG_CHUNK_AROUND = 12L

/** An animation says so ("acTL") before its picture data; when the chunks before those run past the head, the reader looks. */
private fun pngKind(head: ByteArray): MotionKind {
    var at = PNG_SIGNATURE
    var said: MotionKind? = null
    while (said == null && at + 8 <= head.size) {
        said = when (head.fourcc(at.toInt() + 4)) {
            "acTL" -> MotionKind.PNG
            "IDAT", "IEND" -> MotionKind.STILL
            else -> null
        }
        at += PNG_CHUNK_AROUND + head.big(at.toInt(), 4)
    }
    return said ?: if (head.size < MotionSniff.HEAD_BYTES) MotionKind.STILL else MotionKind.PNG
}
