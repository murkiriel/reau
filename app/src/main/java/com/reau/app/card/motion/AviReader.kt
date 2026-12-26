package com.reau.app.card.motion

/** A chunk list's contents, from the four letters of its kind on. */
internal class AviSpan(val from: Long, val end: Long)

/** The video stream of an AVI: its number among the streams, and its header and format chunks. */
internal class AviStream(val number: Int, val strh: ByteArray, val strf: ByteArray) {
    private val prefix = "${'0' + number / 10}${'0' + number % 10}"

    /** Whether the four letters name a chunk of this stream's pictures: its number's two digits and "dc" or "db". */
    fun owns(name: String): Boolean = name.startsWith(prefix) && (name.endsWith("dc") || name.endsWith("db"))

    /** The codec its format (or else its header) names. */
    fun codec(): ContainerCodec {
        val said = strf.fourcc(16)
        return CODECS[said.uppercase()] ?: CODECS[strh.fourcc(4).uppercase()]
            ?: throw ContainerRefused("AVI codec " + said.filter { it in ' '..'~' }.ifEmpty { "0x${strf.little(16, 4).toString(16)}" })
    }

    private companion object {
        val CODECS = mapOf(
            "H264" to ContainerCodec.AVC, "X264" to ContainerCodec.AVC, "AVC1" to ContainerCodec.AVC, "DAVC" to ContainerCodec.AVC,
            "XVID" to ContainerCodec.MPEG4, "DIVX" to ContainerCodec.MPEG4, "DX50" to ContainerCodec.MPEG4, "FMP4" to ContainerCodec.MPEG4,
            "MP4V" to ContainerCodec.MPEG4, "MJPG" to ContainerCodec.MJPEG,
        )
    }
}

/** What the headers of an AVI say, and where its pictures and its old index are. */
internal class AviLayout(val video: AviStream, val usPerFrame: Long, val movies: List<AviSpan>, val index: AviSpan?, val riffs: Int)

/**
 * The lists of an AVI (RIFF): its first video stream, the "movi" lists (those of the further RIFFs of OpenDML, AVI 2.0, "AVIX", among them; its new indexes are not needed) and the old
 * index ("idx1"). Sound is passed over.
 */
internal class AviReader(private val file: ByteFile) {
    private var video: AviStream? = null
    private var streams = 0
    private var usPerFrame = 0L
    private val movies = mutableListOf<AviSpan>()
    private var index: AviSpan? = null
    private var budget = MAX_CHUNKS

    fun read(): ContainerVideo? {
        var at = 0L
        var riffs = 0
        while (riffs < MAX_RIFFS) {
            val end = riff(at, if (riffs == 0) "AVI " else "AVIX") ?: break
            walk(at + 12, end, 0)
            at = end + (end and 1)
            riffs++
        }
        val stream = video ?: return null
        return AviSamples(file, AviLayout(stream, usPerFrame, movies, index, riffs)).read()
    }

    /** Where the RIFF of this [form] that starts at [at] ends; null when there is none. */
    private fun riff(at: Long, form: String): Long? {
        val head = file.bytes(at, 12)?.takeIf { it.fourcc(0) == "RIFF" && it.fourcc(8) == form } ?: return null
        val size = head.little(4, 4)
        // A recording that was interrupted may leave no size: it goes to the end.
        return if (size == 0L) file.length else minOf(file.length, at + 8 + size)
    }

    private fun walk(from: Long, end: Long, depth: Int) {
        var at = from
        while (at + 8 <= end && budget-- > 0) {
            val head = file.bytes(at, 8) ?: return
            val name = head.fourcc(0)
            val size = head.little(4, 4)
            val body = at + 8
            val open = size == 0L && name == "LIST"
            val stop = if (open) end else minOf(end, body + size)
            when (name) {
                "LIST" -> list(body, stop, depth)
                "avih" -> usPerFrame = file.bytes(body, 4)?.little(0, 4) ?: 0L
                "idx1" -> index = AviSpan(body, stop)
            }
            // A list with no size holds all the rest.
            at = if (open) end else body + size + (size and 1)
        }
    }

    private fun list(body: Long, stop: Long, depth: Int) {
        when (file.bytes(body, 4)?.fourcc(0)) {
            "movi" -> movies += AviSpan(body, stop)
            "strl" -> stream(body + 4, stop)
            "hdrl" -> if (depth < 2) walk(body + 4, stop, depth + 1)
        }
    }

    private fun stream(from: Long, end: Long) {
        var at = from
        var strh: ByteArray? = null
        var strf: ByteArray? = null
        while (at + 8 <= end && budget-- > 0) {
            val head = file.bytes(at, 8) ?: break
            val size = head.little(4, 4)
            val body = if (size <= MAX_HEADER_BYTES) file.bytes(at + 8, size.toInt()) else null
            if (head.fourcc(0) == "strh") strh = body
            if (head.fourcc(0) == "strf") strf = body
            at += 8 + size + (size and 1)
        }
        val number = streams++
        val header = strh?.takeIf { it.size >= STRH_BYTES && it.fourcc(0) == "vids" }
        val format = strf?.takeIf { it.size >= STRF_BYTES }
        if (video == null && header != null && format != null) video = AviStream(number, header, format)
    }

    private companion object {
        const val MAX_RIFFS = 64
        const val MAX_CHUNKS = 4_000_000
        const val MAX_HEADER_BYTES = 64L * 1024
        const val STRH_BYTES = 28
        const val STRF_BYTES = 40
    }
}
