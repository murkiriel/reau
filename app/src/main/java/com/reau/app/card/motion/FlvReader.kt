package com.reau.app.card.motion

/**
 * An FLV: its video tags, H.264 (the old form and the enhanced one's "avc1") and H.265 (the enhanced FLV's "hvc1"). The older codecs (Sorenson H.263, VP6, screen video) and the
 * enhanced form's others are refused. Sound and script tags are passed over.
 */
internal class FlvReader(private val file: ByteFile) {
    private val samples = SampleIndex()
    private var codec: ContainerCodec? = null
    private var record: NalUnits.Config? = null

    /** One video tag: what it is ([packet]), and where its data starts in the tag. */
    private class Tag(val codec: ContainerCodec, val packet: Int, val whole: Boolean, val data: Int, val shiftMs: Int)

    fun read(): ContainerVideo? {
        val header = file.bytes(0, HEADER_BYTES) ?: return null
        var at = header.big(5, 4).coerceAtLeast(HEADER_BYTES.toLong()) + PREVIOUS_SIZE
        while (!samples.full) {
            val next = next(at) ?: break
            at = next
        }
        return made()
    }

    /** Reads the tag at [at]; where the next one starts, or null when the file does not hold this one whole. */
    private fun next(at: Long): Long? {
        val head = file.bytes(at, TAG_HEAD) ?: return null
        val size = head.big(1, 3).toInt()
        val body = at + TAG_HEAD
        if (body + size > file.length) return null
        if (head[0].toInt() and TYPE_MASK == VIDEO) {
            // A protected (encrypted) tag has this bit: its bytes are no video.
            if (head[0].toInt() and FILTERED != 0) throw ContainerRefused("FLV with protected video")
            video(body, size, head.big(4, 3) or (head.big(7, 1) shl 24))
        }
        return body + size + PREVIOUS_SIZE
    }

    private fun video(body: Long, size: Int, timeMs: Long) {
        if (size < 1 || size > SampleIndex.MAX_SAMPLE_BYTES) return
        val head = file.bytes(body, minOf(size, VIDEO_HEAD)) ?: return
        val tag = tag(head)?.takeIf { size > it.data && (codec == null || it.codec == codec) } ?: return
        when (tag.packet) {
            SEQUENCE_START -> configure(tag.codec, body + tag.data, size - tag.data)
            FRAMES -> if (record != null) samples.add(body + tag.data, size - tag.data, (timeMs + tag.shiftMs) * 1000, tag.whole || samples.count == 0)
        }
    }

    /** The first configuration stands. */
    private fun configure(kind: ContainerCodec, at: Long, length: Int) {
        if (record != null || length > MAX_CONFIG_BYTES) return
        val bytes = file.bytes(at, length) ?: return
        record = if (kind == ContainerCodec.HEVC) NalUnits.hevcRecord(bytes) else NalUnits.avcRecord(bytes)
        codec = kind
    }

    /** The head of a video tag; null for one with no picture in it. */
    private fun tag(head: ByteArray): Tag? {
        val first = head[0].toInt() and 0xFF
        val frame = first shr 4 and 0x07
        return when {
            frame == INFO_FRAME || head.size < 5 -> null
            first and ENHANCED == 0 -> old(head, first and 0x0F, frame == KEY_FRAME)
            else -> enhanced(head, first and 0x0F, frame == KEY_FRAME)
        }
    }

    private fun old(head: ByteArray, id: Int, whole: Boolean): Tag {
        if (id != AVC) throw ContainerRefused("FLV codec " + (OLD_CODECS[id] ?: "$id"))
        return Tag(ContainerCodec.AVC, head[1].toInt(), whole, 5, shift(head, 2))
    }

    private fun enhanced(head: ByteArray, packet: Int, whole: Boolean): Tag? {
        if (packet == METADATA || packet == SEQUENCE_END) return null
        val kind = ENHANCED_CODECS[head.fourcc(1)] ?: throw ContainerRefused("enhanced FLV codec " + head.fourcc(1).filter { it in ' '..'~' })
        return when {
            packet == SEQUENCE_START -> Tag(kind, SEQUENCE_START, whole, 5, 0)
            packet == FRAMES_UNSHIFTED -> Tag(kind, FRAMES, whole, 5, 0)
            packet != FRAMES -> throw ContainerRefused("enhanced FLV packet $packet")
            head.size < 8 -> null
            else -> Tag(kind, FRAMES, whole, 8, shift(head, 5))
        }
    }

    /** The composition offset: how much later than it is decoded the picture is shown, a signed number of three bytes. */
    private fun shift(head: ByteArray, at: Int): Int = (head.big(at, 3).toInt() shl 8) shr 8

    private fun made(): ContainerVideo? {
        val kind = codec ?: return null
        val config = record ?: return null
        if (samples.count == 0) return null
        val first = (0 until samples.count).minOf(samples::timeUs)
        samples.rebase(first)
        val gap = MotionPace.usualUs((0 until minOf(samples.count, PACE_SAMPLES)).map(samples::timeUs)).takeIf { it > 0 } ?: DEFAULT_FRAME_US
        val sps = config.sps?.let { if (kind == ContainerCodec.HEVC) SequenceSets.hevcSize(it) else SequenceSets.avcSize(it) } ?: return null
        return ContainerVideo(kind, sps.width, sps.height, sps.shape, config.sets, config.lengthSize, samples, samples.lastUs + gap, false)
    }

    private companion object {
        const val HEADER_BYTES = 9
        const val PREVIOUS_SIZE = 4
        const val TAG_HEAD = 11
        const val VIDEO_HEAD = 8
        const val TYPE_MASK = 0x1F
        const val FILTERED = 0x20
        const val VIDEO = 9
        const val ENHANCED = 0x80
        const val AVC = 7
        const val KEY_FRAME = 1
        const val INFO_FRAME = 5
        const val SEQUENCE_START = 0
        const val FRAMES = 1
        const val SEQUENCE_END = 2
        const val FRAMES_UNSHIFTED = 3
        const val METADATA = 4
        const val MAX_CONFIG_BYTES = 256 * 1024
        const val PACE_SAMPLES = 90
        const val DEFAULT_FRAME_US = 40_000L
        val ENHANCED_CODECS = mapOf("avc1" to ContainerCodec.AVC, "hvc1" to ContainerCodec.HEVC)
        val OLD_CODECS = mapOf(2 to "Sorenson H.263", 3 to "screen video", 4 to "VP6", 5 to "VP6 with transparency", 6 to "screen video 2")
    }
}
