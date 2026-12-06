package com.reau.app.dash.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The `encoder keys:` line of a debug build (diagnosis only, 02/12/2026): which of the codec's vendor parameters bear on rate and quality, how many it has in all, and whether it
 * takes `qp-bounds` and `intra-refresh`. The filter, the text of the line, the cases where something is missing, and that the encoder asks for it and only with the reports on.
 */
class EncoderKeysLineTest {
    private val sample = listOf(
        "vendor.mtk.ext.venc.i.frame.control.size.max", "vendor.qti-ext-enc-initial-qp.qp-i", "vendor.rtc-ext-enc-caps-temporal-layering.max-layers", "vendor.mtk.ext.venc.GOP-size",
        "vendor.mtk.ext.venc.rate-control.mode", "vendor.qti-ext-enc-input-trigger.timestamp", "vendor.mtk.ext.venc.Intra.refresh", "vendor.mtk.ext.venc.iFrameInterval",
        "vendor.qti-ext-enc-low-latency.enable", "vendor.mtk.ext.venc.BITRATE-mode", "vendor.rc.mode",
    )

    @Test
    fun `the filter keeps the names with qp, i frame, intra, bitrate, rc, rate-control, gop or frame control, whatever the case, and keeps their order`() {
        assertEquals(
            listOf(
                "vendor.mtk.ext.venc.i.frame.control.size.max", "vendor.qti-ext-enc-initial-qp.qp-i", "vendor.mtk.ext.venc.GOP-size",
                "vendor.mtk.ext.venc.rate-control.mode", "vendor.mtk.ext.venc.Intra.refresh", "vendor.mtk.ext.venc.iFrameInterval", "vendor.mtk.ext.venc.BITRATE-mode", "vendor.rc.mode",
            ),
            EncoderKeys.relevantVendorKeys(sample),
        )
    }

    @Test
    fun `each of the words alone keeps a name and a name with none of them is left out`() {
        val words = listOf("qp", "i.frame", "iframe", "intra", "bitrate", "rc.", ".rc", "rate-control", "gop", "frame.control")
        assertEquals(words, EncoderKeys.VENDOR_WORDS)
        for (word in words) assertTrue(word, EncoderKeys.relevantVendorKeys(listOf("vendor.x.${word.uppercase()}.y")).isNotEmpty())
        assertTrue(EncoderKeys.relevantVendorKeys(listOf("vendor.qti-ext-enc-low-latency.enable", "vendor.x.timestamp")).isEmpty())
        assertTrue(EncoderKeys.relevantVendorKeys(emptyList()).isEmpty())
    }

    @Test
    fun `the rc word is not found inside other words, source and force are left out, rc as a part of the name is kept`() {
        assertTrue(EncoderKeys.relevantVendorKeys(listOf("vendor.x.source.mode", "vendor.x.force-key", "vendor.x.resource", "vendor.source")).isEmpty())
        assertTrue("rc. is a segment, not the end of src.", EncoderKeys.relevantVendorKeys(listOf("vendor.x.src.mode", "vendor.src.mode", "src.mode", "vendor.x.RSRC.mode")).isEmpty())
        assertEquals(listOf("rc.mode", "vendor.x.RC.mode"), EncoderKeys.relevantVendorKeys(listOf("rc.mode", "vendor.x.RC.mode", "vendor.x.src.mode")))
        assertEquals(listOf("vendor.rc.mode", "vendor.x.rc"), EncoderKeys.relevantVendorKeys(listOf("vendor.rc.mode", "vendor.x.rc", "vendor.x.source")))
    }

    @Test
    fun `the line gives the codec, how many keys match of how many, the keys and the two features`() {
        val line = EncoderKeys.keysLine("c2.mtk.avc.encoder", 33, sample, "qp-bounds" to true, "intra-refresh" to false)
        assertEquals(
            "encoder keys: c2.mtk.avc.encoder: vendor parameters: 8 of 11 match [" + EncoderKeys.relevantVendorKeys(sample).joinToString(", ") + "]; qp-bounds=yes, intra-refresh=no",
            line,
        )
    }

    @Test
    fun `a codec with no vendor parameters or none that matter says zero of the total`() {
        assertEquals(
            "encoder keys: c2.android.avc.encoder: vendor parameters: 0 of 0 match []; qp-bounds=no, intra-refresh=no",
            EncoderKeys.keysLine("c2.android.avc.encoder", 34, emptyList(), "qp-bounds" to false, "intra-refresh" to false),
        )
        assertTrue(EncoderKeys.keysLine("c2.x", 34, listOf("vendor.a", "vendor.b", "vendor.c"), "qp-bounds" to false).contains("0 of 3 match []"))
    }

    @Test
    fun `below API 31 the line says the vendor parameters are not available and still gives the features`() {
        val line = EncoderKeys.keysLine("OMX.qcom.video.encoder.avc", 30, null, "qp-bounds" to false, "intra-refresh" to true)
        assertEquals("encoder keys: OMX.qcom.video.encoder.avc: vendor parameters: not available below API 31; qp-bounds=no, intra-refresh=yes", line)
        assertEquals("API 29 as well", line, EncoderKeys.keysLine("OMX.qcom.video.encoder.avc", 29, sample, "qp-bounds" to false, "intra-refresh" to true))
    }

    @Test
    fun `API 31 is the first with the vendor parameters and API 30 the last without`() {
        assertTrue(EncoderKeys.keysLine("c2.x", 31, sample, "qp-bounds" to true).contains("vendor parameters: 8 of 11 match"))
        assertTrue(EncoderKeys.keysLine("c2.x", 30, sample, "qp-bounds" to true).contains("not available below API 31"))
    }

    @Test
    fun `a codec that cannot say its vendor parameters or a feature says so and the line goes on`() {
        val line = EncoderKeys.keysLine("c2.mtk.avc.encoder", 33, null, "qp-bounds" to null, "intra-refresh" to true)
        assertEquals("encoder keys: c2.mtk.avc.encoder: vendor parameters: could not be read; qp-bounds=unknown, intra-refresh=yes", line)
    }

    @Test
    fun `the line is told only in a debug build with the reports on`() {
        assertTrue(EncoderKeys.wanted(reportCodecs = true, debugBuild = true))
        assertFalse(EncoderKeys.wanted(reportCodecs = false, debugBuild = true))
        assertFalse(EncoderKeys.wanted(reportCodecs = true, debugBuild = false))
        assertFalse(EncoderKeys.wanted(reportCodecs = false, debugBuild = false))
    }

    @Test
    fun `the encoder asks for the line once, when the codec starts, with its own switch of the reports, and nowhere else`() {
        val main = File("src/main/java/com/reau/app/dash/video")
        val encoder = File(main, "DashEncoder.kt").readText()
        assertEquals(1, Regex("EncoderKeys\\.report\\(").findAll(encoder).count())
        val start = encoder.substringAfter("private fun startCodec(").substringBefore("/** Whether the encoder [name] offers")
        assertTrue(start, start.contains("EncoderKeys.report(c, reportCodecs = reportCodecs)"))
        assertTrue("a call, not a comment", start.lines().single { "EncoderKeys.report(" in it }.trim().startsWith("EncoderKeys.report("))
        assertTrue("after the codec starts", start.indexOf("c.start()") in 0 until start.indexOf("EncoderKeys.report("))
        assertTrue("after the output is being drained, not before", start.indexOf(".also { it.start() }") in 0 until start.indexOf("EncoderKeys.report("))
        val report = File(main, "EncoderKeys.kt").readText().substringAfter("fun report(").substringBefore("/** Whether the `encoder keys:` line")
        assertTrue(report, report.contains("if (!wanted(reportCodecs, debugBuild)) return"))
        assertTrue(report.contains("debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG"))
    }
}
