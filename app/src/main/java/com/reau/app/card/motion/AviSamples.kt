package com.reau.app.card.motion

/**
 * The samples of an AVI's video, from the old index when the file is one RIFF and has one that leads to them, otherwise by walking the "movi" lists; and what a decoder is told of
 * them.
 */
internal class AviSamples(private val file: ByteFile, private val layout: AviLayout) {
    /** A chunk of the video stream; a size of 0 is a picture left out, which keeps its time. */
    private class Chunk(val offset: Long, val size: Int, val key: Boolean)

    private val stream = layout.video
    private var budget = MAX_CHUNKS

    fun read(): ContainerVideo? {
        val kind = stream.codec()
        val chunks = (if (layout.riffs == 1) indexed() else null) ?: scanned(kind)
        return made(kind, chunks)
    }

    /** The chunks by the old index; null when there is none that leads to them. */
    private fun indexed(): List<Chunk>? {
        val span = layout.index ?: return null
        val movie = layout.movies.singleOrNull() ?: return null
        val entries = ((span.end - span.from) / INDEX_ENTRY).coerceAtMost(MAX_CHUNKS.toLong())
        val ofPictures = (0 until entries).asSequence()
            .map { file.bytes(span.from + it * INDEX_ENTRY, INDEX_ENTRY) }
            .takeWhile { it != null }.filterNotNull()
            .filter { stream.owns(it.fourcc(0)) }
        // Its places count from the "movi" letters, or from the file's start in some: what is at the first one says which.
        val base = ofPictures.firstOrNull()?.let { first ->
            listOf(movie.from, 0L).firstOrNull { file.bytes(it + first.little(8, 4), 4)?.fourcc(0) == first.fourcc(0) }
        }
        val out = if (base == null) emptyList() else {
            ofPictures.map { chunk(base + it.little(8, 4) + 8, it.little(12, 4), it.little(4, 4) and KEY_FLAG != 0L) }
                .takeWhile { it != null }.filterNotNull().take(SampleIndex.MOST).toList()
        }
        // An index that marks no whole picture says nothing: the data does.
        return out.takeIf { chunks -> chunks.any { it.key } }
    }

    /** The chunk of [size] bytes at [offset]; null when the file does not hold it whole, or the size is that of no picture. */
    private fun chunk(offset: Long, size: Long, key: Boolean): Chunk? =
        if (size > SampleIndex.MAX_SAMPLE_BYTES || offset + size > file.length) null else Chunk(offset, size.toInt(), key)

    /** The chunks by walking the "movi" lists, their groups ("rec ") included; which are whole pictures is read in them. */
    private fun scanned(kind: ContainerCodec): List<Chunk> {
        val out = mutableListOf<Chunk>()
        var whole = true
        for (movie in layout.movies) if (whole) whole = scan(movie, kind, out)
        return out
    }

    /** One "movi" list into [out]; false when a picture does not fit: the reading ends there. */
    private fun scan(movie: AviSpan, kind: ContainerCodec, out: MutableList<Chunk>): Boolean {
        var at = movie.from + 4
        var fits = true
        while (fits && at + 8 <= movie.end && budget-- > 0) {
            val head = file.bytes(at, 8) ?: break
            val size = head.little(4, 4)
            val group = head.fourcc(0) == "LIST"
            if (!group && stream.owns(head.fourcc(0))) fits = take(chunk(at + 8, size, false), kind, out)
            // A group's chunks follow its own head.
            at += if (group) 12 else 8 + size + (size and 1)
        }
        return fits
    }

    /** [found] into [out], with whether it is a whole picture; false when there is none. */
    private fun take(found: Chunk?, kind: ContainerCodec, out: MutableList<Chunk>): Boolean {
        if (found == null || out.size >= SampleIndex.MOST) return false
        out += Chunk(found.offset, found.size, whole(kind, found.offset, found.size))
        return true
    }

    /** Whether the sample at [offset] needs no other picture, by its first bytes. */
    private fun whole(kind: ContainerCodec, offset: Long, size: Int): Boolean {
        if (kind == ContainerCodec.MJPEG) return true
        val head = file.bytes(offset, minOf(size, PROBE_BYTES)) ?: return false
        return if (kind == ContainerCodec.MPEG4) Mpeg4Bits.pictureType(head) == Mpeg4Bits.INTRA else NalUnits.wholeAvc(head)
    }

    private fun made(kind: ContainerCodec, chunks: List<Chunk>): ContainerVideo? {
        val scale = stream.strh.little(20, 4)
        val rate = stream.strh.little(24, 4)
        val said = if (scale > 0 && rate > 0) scale * 1e6 / rate else if (layout.usPerFrame > 0) layout.usPerFrame.toDouble() else DEFAULT_FRAME_US
        val frameUs = said.coerceIn(MIN_FRAME_US, MAX_FRAME_US)
        val samples = SampleIndex()
        if (kind == ContainerCodec.MPEG4) {
            mpeg4(chunks, frameUs, samples)
        } else {
            chunks.forEachIndexed { slot, c -> if (c.size > 0) samples.add(c.offset, c.size, (slot * frameUs).toLong(), c.key || samples.count == 0) }
        }
        if (samples.count == 0) return null
        val durationUs = maxOf((chunks.size * frameUs).toLong(), samples.lastUs + frameUs.toLong())
        // BITMAPINFOHEADER: a negative height is only the order of the rows.
        val width = kotlin.math.abs(stream.strf.little(4, 4).toInt())
        val height = kotlin.math.abs(stream.strf.little(8, 4).toInt())
        val extra = stream.strf.copyOfRange(STRF_BYTES, stream.strf.size)
        return when (kind) {
            ContainerCodec.AVC -> avc(extra, width, height, samples, durationUs)
            ContainerCodec.MPEG4 -> {
                val first = file.bytes(samples.offset(0), minOf(samples.size(0), PROBE_BYTES))
                val config = if (Mpeg4Bits.startsWithCode(extra)) extra else first?.let(Mpeg4Bits::headers) ?: ByteArray(0)
                val shape = Mpeg4Bits.shape(config) ?: (1 to 1)
                ContainerVideo(kind, width, height, shape, listOfNotNull(config.takeIf { it.isNotEmpty() }), 0, samples, durationUs, false)
            }
            else -> ContainerVideo(kind, width, height, 1 to 1, emptyList(), 0, samples, durationUs, false)
        }
    }

    /**
     * MPEG-4 part 2 keeps its B pictures out: no other picture is made from them, the phones' software decoder takes none, and the pack has twelve pictures a second at most. What is
     * kept is shown at its place among the chunks, later by the B pictures (or the "not coded" chunks that stand for the packed ones) after it, which are shown before it. An empty
     * chunk is a picture dropped, which keeps its time; in a file with B pictures it is only the encoder's delay, and takes none.
     */
    private fun mpeg4(chunks: List<Chunk>, frameUs: Double, samples: SampleIndex) {
        val types = chunks.map { c ->
            if (c.size <= NOT_CODED_BYTES) null else file.bytes(c.offset, minOf(c.size, PROBE_BYTES))?.let(Mpeg4Bits::pictureType)
        }
        val hasB = types.any { it == Mpeg4Bits.BIDIRECTIONAL }
        var place = 0
        chunks.forEachIndexed { i, c ->
            if (c.size == 0 && hasB) return@forEachIndexed
            val left = c.size <= NOT_CODED_BYTES || types[i] == Mpeg4Bits.BIDIRECTIONAL
            if (!left) {
                samples.add(c.offset, c.size, (place * frameUs).toLong(), c.key || samples.count == 0)
            } else if (hasB && samples.count > 0) {
                samples.delay(samples.count - 1, frameUs.toLong())
            }
            place++
        }
    }

    /** H.264 as AVI carries it: in Annex B, or (some "avc1") with a configuration record and lengths. */
    private fun avc(extra: ByteArray, width: Int, height: Int, samples: SampleIndex, durationUs: Long): ContainerVideo {
        val record = if (extra.size > 6 && extra[0].toInt() == 1) NalUnits.avcRecord(extra) else null
        val config = record?.sets ?: NalUnits.avcSets(extra).ifEmpty {
            NalUnits.avcSets(file.bytes(samples.offset(0), minOf(samples.size(0), PROBE_BYTES)) ?: ByteArray(0))
        }
        val sps = config.firstOrNull()?.let { runCatching { SequenceSets.avcSize(it) }.getOrNull() }
        return ContainerVideo(
            ContainerCodec.AVC, sps?.width ?: width, sps?.height ?: height, sps?.shape ?: (1 to 1), config, record?.lengthSize ?: 0, samples, durationUs, true,
        )
    }

    private companion object {
        const val MAX_CHUNKS = 4_000_000
        const val STRF_BYTES = 40
        const val INDEX_ENTRY = 16
        const val KEY_FLAG = 0x10L
        const val PROBE_BYTES = 4096

        /** A "not coded" picture of MPEG-4, which packed files put where the second one of a pair was: a start code and a byte or three. */
        const val NOT_CODED_BYTES = 8
        const val DEFAULT_FRAME_US = 40_000.0
        const val MIN_FRAME_US = 1_000.0
        const val MAX_FRAME_US = 10_000_000.0
    }
}
