package com.reau.app.card.motion

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/** REau's reading of AVI and FLV: files made with ffmpeg (two seconds, twenty pictures, 128x96), and AVI files written by hand for what ffmpeg does not make. */
class ContainerVideoTest {
    @get:Rule val folder = TemporaryFolder()

    private fun file(bytes: ByteArray): File = folder.newFile().apply { writeBytes(bytes) }

    private fun bytes(name: String): ByteArray = checkNotNull(javaClass.getResourceAsStream("/motion/$name")) { name }.use { it.readBytes() }

    private fun read(name: String): ContainerVideo = checkNotNull(ContainerVideo.read(file(bytes(name)))) { name }

    private fun ContainerVideo.times() = (0 until samples.count).map { samples.timeUs(it) / 1000 }

    private fun ContainerVideo.whole() = (0 until samples.count).filter(samples::sync)

    private fun payload(video: ContainerVideo, name: String, i: Int): ByteArray = ByteFile(file(bytes(name))).use { checkNotNull(video.payload(it, i)) }

    private fun ByteArray.nalTypes(): List<Int> {
        val out = mutableListOf<Int>()
        var at = NalUnits.afterStartCode(this, 0)
        while (at >= 0) {
            out += this[at].toInt() and 0x1F
            at = NalUnits.afterStartCode(this, at)
        }
        return out
    }

    @Test
    fun `an avi with h264 gives its samples, the whole ones and its configuration`() {
        val video = read("h264.avi")
        assertEquals(ContainerCodec.AVC, video.codec)
        assertEquals(listOf(128, 96, 20), listOf(video.width, video.height, video.samples.count))
        assertEquals(2_000_000L, video.durationUs)
        assertEquals(List(20) { it * 100L }, video.times())
        assertEquals(listOf(0, 5, 10, 15), video.whole())
        assertTrue("no time of showing of its own", video.timesByOrder)
        assertEquals(listOf(listOf(7), listOf(8)), video.config.map { it.nalTypes() })
        assertTrue(5 in payload(video, "h264.avi", 0).nalTypes())
    }

    @Test
    fun `an avi with no index is walked, and gives the same`() {
        val whole = bytes("h264.avi")
        val cutAt = String(whole, Charsets.ISO_8859_1).lastIndexOf("idx1")
        val indexed = read("h264.avi")
        val walked = checkNotNull(ContainerVideo.read(file(whole.copyOf(cutAt))))
        assertEquals(indexed.times(), walked.times())
        assertEquals(indexed.whole(), walked.whole())
        assertEquals((0 until 20).map { indexed.samples.offset(it) }, (0 until 20).map { walked.samples.offset(it) })
    }

    @Test
    fun `an avi cut in the middle gives the whole samples before the cut`() {
        val whole = bytes("h264.avi")
        val full = read("h264.avi")
        val at = full.samples.offset(12).toInt() + 1
        val video = checkNotNull(ContainerVideo.read(file(whole.copyOf(at))))
        assertEquals(12, video.samples.count)
        val flv = read("h264.flv")
        // Its tag stops one byte short: the head of the tag is whole, its picture is not.
        val short = flv.samples.offset(12).toInt() + flv.samples.size(12) - 1
        assertEquals(12, ContainerVideo.read(file(bytes("h264.flv").copyOf(short)))?.samples?.count)
    }

    @Test
    fun `xvid's b pictures are left out, packed or not, and the others keep their times`() {
        val video = read("xvid.avi")
        assertEquals(ContainerCodec.MPEG4, video.codec)
        assertEquals(2_000_000L, video.durationUs)
        // I, then a P picture every three: two B pictures between them, one packed with the P before.
        assertEquals(listOf(0L, 300, 600, 900, 1_000, 1_300, 1_600, 1_700), video.times().take(8))
        for (i in 0 until video.samples.count) {
            val sample = payload(video, "xvid.avi", i)
            val codes = (0..sample.size - 4).count { sample[it].toInt() == 0 && sample[it + 1].toInt() == 0 && sample[it + 2].toInt() == 1 && sample[it + 3] == 0xB6.toByte() }
            assertEquals("sample $i has one picture", 1, codes)
            assertTrue("and it is no B picture", Mpeg4Bits.pictureType(sample) != Mpeg4Bits.BIDIRECTIONAL)
        }
        assertTrue("the configuration has the layer header", video.config.single().size > 8)
    }

    @Test
    fun `an mpeg4 avi says the shape of its pixels`() {
        assertEquals(16 to 11, read("sar.avi").shape)
    }

    @Test
    fun `motion jpeg gives a picture a sample, and they come with their huffman tables or get them`() {
        val video = read("mjpeg.avi")
        assertEquals(ContainerCodec.MJPEG, video.codec)
        assertEquals(List(20) { it }, video.whole())
        val jpeg = payload(video, "mjpeg.avi", 0)
        assertEquals(0xD8, jpeg[1].toInt() and 0xFF)
        // The same picture with its tables taken out: put back, it is the size it was with them or with the standard ones.
        val bare = withoutTables(jpeg)
        assertTrue(bare.size < jpeg.size)
        val completed = JpegTables.completed(bare)
        assertEquals(bare.size + 420, completed.size)
        assertArrayEquals("tables already there are left", completed, JpegTables.completed(completed))
        for (end in 0..40) JpegTables.completed(bare.copyOf(end))
    }

    private fun withoutTables(jpeg: ByteArray): ByteArray {
        val out = ByteArrayOutputStream().apply { write(jpeg, 0, 2) }
        var at = 2
        while (jpeg[at + 1].toInt() and 0xFF != 0xDA) {
            val n = 2 + jpeg.big(at + 2, 2).toInt()
            if (jpeg[at + 1].toInt() and 0xFF != 0xC4) out.write(jpeg, at, n)
            at += n
        }
        out.write(jpeg, at, jpeg.size - at)
        return out.toByteArray()
    }

    @Test
    fun `a codec that is not read is refused by its name`() {
        assertEquals("AVI codec MP43", assertThrows(ContainerRefused::class.java) { read("div3.avi") }.what)
        assertEquals("FLV codec Sorenson H.263", assertThrows(ContainerRefused::class.java) { read("sorenson.flv") }.what)
    }

    @Test
    fun `an flv with h264 gives annex b samples with their times of showing`() {
        val video = read("h264.flv")
        assertEquals(ContainerCodec.AVC, video.codec)
        assertEquals(listOf(128, 96, 20), listOf(video.width, video.height, video.samples.count))
        assertEquals(List(20) { it * 100L }, video.times().sorted())
        assertEquals("B pictures are shown before the one decoded ahead of them", listOf(0L, 300, 100, 200), video.times().take(4))
        assertEquals(2_000_000L, video.durationUs)
        assertEquals(listOf(0, 5, 10, 15), video.whole())
        assertEquals(listOf(listOf(7), listOf(8)), video.config.map { it.nalTypes() })
        assertTrue(5 in payload(video, "h264.flv", 0).nalTypes())
    }

    @Test
    fun `an enhanced flv with h265`() {
        val video = read("h265.flv")
        assertEquals(ContainerCodec.HEVC, video.codec)
        assertEquals(listOf(128, 96, 20), listOf(video.width, video.height, video.samples.count))
        assertEquals(List(20) { it * 100L }, video.times().sorted())
        val types = video.config.single().let { set ->
            generateSequence(NalUnits.afterStartCode(set, 0).takeIf { it >= 0 }) { at -> NalUnits.afterStartCode(set, at).takeIf { it >= 0 } }
                .map { set[it].toInt() shr 1 and 0x3F }.toList()
        }
        assertTrue("$types", types.containsAll(listOf(32, 33, 34)))
    }

    @Test
    fun `the sizes of the sequence sets are cropped, with the pixels' shape`() {
        val avc = read("crop.flv")
        assertEquals(listOf(130, 98), listOf(avc.width, avc.height))
        assertEquals(4 to 3, avc.shape)
        val hevc = read("crop265.flv")
        assertEquals(listOf(130, 98), listOf(hevc.width, hevc.height))
    }

    @Test
    fun `a file cut anywhere or damaged never breaks the reading`() {
        for (name in listOf("h264.avi", "xvid.avi", "h264.flv", "h265.flv", "mjpeg.avi")) {
            val whole = bytes(name)
            val step = if (whole.size > 8_000) 7 else 1
            val target = folder.newFile()
            fun attempt(data: ByteArray) {
                target.writeBytes(data)
                try {
                    ContainerVideo.read(target)?.let { video -> ByteFile(target).use { f -> for (i in 0 until video.samples.count) video.payload(f, i) } }
                } catch (_: ContainerRefused) {
                    // a damaged codec name
                }
            }
            for (end in 0..whole.size step step) attempt(whole.copyOf(end))
            for (i in whole.indices step step) {
                attempt(whole.copyOf().also { it[i] = 0xFF.toByte() })
                attempt(whole.copyOf().also { it[i] = 0 })
                attempt(whole.copyOf().also { for (j in i until minOf(i + 4, it.size)) it[j] = 0x7F })
            }
        }
    }

    // --- AVI files written by hand ---

    private fun le(n: Long) = ByteArray(4) { (n shr 8 * it).toByte() }

    private fun chunk(name: String, body: ByteArray, size: Long = body.size.toLong()) =
        name.toByteArray() + le(size) + body + ByteArray(body.size % 2)

    private fun list(kind: String, vararg inside: ByteArray, name: String = "LIST") = chunk(name, inside.fold(kind.toByteArray()) { a, b -> a + b })

    private fun headers(compression: String = "MJPG", rate: Long = 10): ByteArray {
        val strh = ByteArray(56).also {
            "vidsMJPG".toByteArray().copyInto(it)
            le(1).copyInto(it, 20)
            le(rate).copyInto(it, 24)
        }
        val strf = ByteArray(40).also {
            le(40).copyInto(it)
            le(32).copyInto(it, 4)
            le(-24L).copyInto(it, 8)
            compression.toByteArray().copyInto(it, 16)
        }
        val sound = list("strl", chunk("strh", "auds".toByteArray() + ByteArray(52)), chunk("strf", ByteArray(18)))
        return list("hdrl", chunk("avih", ByteArray(56)), sound, list("strl", chunk("strh", strh), chunk("strf", strf)))
    }

    /** A sample of [n] bytes, each of them [value], in the video stream (the second one). */
    private fun picture(value: Int, n: Int = 5) = chunk("01dc", ByteArray(n) { value.toByte() })

    private fun firsts(video: ContainerVideo, source: File) = ByteFile(source).use { f -> (0 until video.samples.count).map { video.payload(f, it)!![0].toInt() } }

    @Test
    fun `the further riffs of opendml are read, and the groups inside them, with no sound`() {
        val movie = list("movi", picture(1), chunk("00wb", ByteArray(3)), list("rec ", picture(2), chunk("01dc", ByteArray(0))))
        // An index that covers the first RIFF alone is not the file's.
        val index = chunk("idx1", "01dc".toByteArray() + le(0x10) + le(4) + le(5))
        val source = file(list("AVI ", headers(), movie, index, name = "RIFF") + list("AVIX", list("movi", picture(3), picture(4)), name = "RIFF"))
        val video = checkNotNull(ContainerVideo.read(source))
        assertEquals(listOf(1, 2, 3, 4), firsts(video, source))
        assertEquals("the empty chunk keeps its time", listOf(0L, 100, 300, 400), video.times())
        assertEquals(listOf(32, 24, 500_000), listOf(video.width, video.height, video.durationUs.toInt()))
    }

    @Test
    fun `an index of places from the file's start is followed too`() {
        val movie = list("movi", picture(1), picture(2))
        val start = list("AVI ", headers(), movie, name = "RIFF").size - movie.size + 12
        fun entry(at: Int) = "01dc".toByteArray() + le(0x10) + le(at.toLong()) + le(5)
        for (base in listOf(start, 4)) {
            val source = file(list("AVI ", headers(), movie, chunk("idx1", entry(base) + entry(base + 14)), name = "RIFF"))
            assertEquals("from $base", listOf(1, 2), firsts(checkNotNull(ContainerVideo.read(source)), source))
        }
        // One that leads nowhere is left, and the data is walked.
        val source = file(list("AVI ", headers(), movie, chunk("idx1", entry(9_999)), name = "RIFF"))
        assertEquals(listOf(1, 2), firsts(checkNotNull(ContainerVideo.read(source)), source))
    }

    @Test
    fun `an interrupted recording with no sizes is read to its end`() {
        val movie = "LIST".toByteArray() + le(0) + "movi".toByteArray() + picture(1) + picture(2)
        val source = file("RIFF".toByteArray() + le(0) + "AVI ".toByteArray() + headers() + movie)
        assertEquals(listOf(1, 2), firsts(checkNotNull(ContainerVideo.read(source)), source))
    }

    @Test
    fun `a size past the file or past any picture ends the reading there`() {
        fun count(vararg pictures: ByteArray) = ContainerVideo.read(file(list("AVI ", headers(), list("movi", *pictures), name = "RIFF")))?.samples?.count
        assertEquals(1, count(picture(1), chunk("01dc", ByteArray(8), 0xFFFFFFFFL), picture(3)))
        assertEquals(1, count(picture(1), chunk("01dc", ByteArray(8), SampleIndex.MAX_SAMPLE_BYTES + 1), picture(3)))
        assertNull(count())
        assertNull("sound alone", ContainerVideo.read(file(list("AVI ", list("hdrl"), list("movi", picture(1)), name = "RIFF"))))
    }

    @Test
    fun `an avi says its pace, and a mad one is bounded`() {
        fun duration(rate: Long) = checkNotNull(ContainerVideo.read(file(list("AVI ", headers(rate = rate), list("movi", picture(1), picture(2)), name = "RIFF")))).durationUs
        assertEquals(200_000L, duration(10))
        assertEquals("no rate: forty milliseconds", 80_000L, duration(0))
        assertEquals("never under one millisecond", 2_000L, duration(1_000_000_000))
    }

    @Test
    fun `other files are not containers of REau's`() {
        assertNull(ContainerVideo.read(file("GIF89a......".toByteArray())))
        assertNull(ContainerVideo.read(file(ByteArray(3))))
        assertNotNull(read("h264.avi"))
    }

    @Test
    fun `the samples by time`() {
        val index = read("h264.flv").samples
        assertEquals(0, index.wholeBefore(400_000))
        assertEquals(5, index.wholeBefore(500_000))
        assertEquals(-1, index.wholeBefore(-1))
        assertEquals(100_000L, index.timeUs(index.shownAt(199_999)))
        assertEquals(1_900_000L, index.lastUs)
    }

    @Test
    fun `lengths shorter than a start code, and one past the sample`() {
        val sample = byteArrayOf(0, 2, 9, 8, 0, 1, 7, 0, 99, 1)
        assertArrayEquals(byteArrayOf(0, 0, 0, 1, 9, 8, 0, 0, 0, 1, 7), NalUnits.annexB(sample, 2))
    }
}
