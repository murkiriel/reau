package com.reau.app.util

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

/**
 * If the rider wants, the debug recordings (`video/`, `sessions/`) go in the same zip, each in a folder of its name,
 * next to the logs.
 */
class DiagnosticsExportRecordingsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun names(zip: File) = ZipFile(zip).use { zf -> zf.entries().asSequence().map { it.name }.toList() }

    @Test
    fun `the logs at the top and each recording folder under its own name`() {
        val diag = tmp.newFolder("diag").apply { File(this, "ride-1.log").writeText("a"); File(this, "logcat-1.txt").writeText("b") }
        val video = tmp.newFolder("video").apply { File(this, "stream.h264").writeText("c") }
        val sessions = tmp.newFolder("sessions").apply { File(this, "s1.aap").writeText("d") }
        val dest = File(tmp.root, "out.zip")

        val count = DiagnosticsExport.zipDirs(listOf("" to diag, "video" to video, "sessions" to sessions), dest)

        assertEquals(4, count)
        assertEquals(listOf("logcat-1.txt", "ride-1.log", "video/stream.h264", "sessions/s1.aap"), names(dest))
    }

    @Test
    fun `a recording folder that does not exist is left out`() {
        val diag = tmp.newFolder("diag").apply { File(this, "ride-1.log").writeText("a") }
        val dest = File(tmp.root, "out.zip")
        assertEquals(1, DiagnosticsExport.zipDirs(listOf("" to diag, "video" to File(tmp.root, "none")), dest))
        assertEquals(listOf("ride-1.log"), names(dest))
    }

    /** Audit of 20/10/2026: up to 400 MB were put together without a look at the free space, always under one name. */
    private fun room(): Pair<File, File> = tmp.newFolder("shared") to tmp.newFolder("diag").apply { File(this, "ride-1.log").writeText("abcdef") }

    @Test
    fun `too little room throws before a byte is written, and the last zip stays`() {
        val (out, diag) = room()
        val old = File(out, "diagnostics-logs-20260101-000000-000.zip").apply { writeText("old") }
        try {
            DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { 1_000L })
            org.junit.Assert.fail("expected NotEnoughSpace")
        } catch (e: DiagnosticsExport.NotEnoughSpace) {
            assertEquals(1_000L, e.free)
        }
        assertEquals(listOf(old.name), out.list()!!.toList())
    }

    @Test
    fun `room enough, and the files plus a margin is what it asks for`() {
        val (out, diag) = room()
        var asked: File? = null
        val zip = DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { asked = it; 17L * 1024 * 1024 })
        org.junit.Assert.assertNotNull(zip)
        assertEquals(out, asked)
        assertEquals(listOf("ride-1.log"), names(zip!!))
        try {
            DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { 16L * 1024 * 1024 + 5 }) // 6 bytes of files
            org.junit.Assert.fail("expected NotEnoughSpace")
        } catch (e: DiagnosticsExport.NotEnoughSpace) {
            assertEquals(16L * 1024 * 1024 + 6, e.needed)
        }
    }

    @Test
    fun `every export has a name of its own, and the earlier ones are kept for a while, the newest few`() {
        val (out, diag) = room()
        val day = DiagnosticsExport.KEEP_MS
        val t0 = 100 * day
        val first = DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { Long.MAX_VALUE }, nowMs = t0)!!
        first.setLastModified(t0)
        val second = DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { Long.MAX_VALUE }, nowMs = t0 + 1_000L)!!
        second.setLastModified(t0 + 1_000L)
        val sameMoment = DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { Long.MAX_VALUE }, nowMs = t0 + 1_000L)!!
        sameMoment.setLastModified(t0 + 1_001L)
        org.junit.Assert.assertNotEquals(first.name, second.name)
        org.junit.Assert.assertNotEquals("the same instant never overwrites", second.name, sameMoment.name)
        assertEquals("the app handed the first link may still be reading it, and no .part is left", setOf(first.name, second.name, sameMoment.name), out.list()!!.toSet())

        val fourth = DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { Long.MAX_VALUE }, nowMs = t0 + 2_000L)!!
        fourth.setLastModified(t0 + 2_000L)
        assertEquals("the oldest of four goes", setOf(second.name, sameMoment.name, fourth.name), out.list()!!.toSet())

        val later = DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { Long.MAX_VALUE }, nowMs = t0 + 2 * day)!!
        assertEquals("a day later only the new one is left", setOf(later.name), out.list()!!.toSet())
    }

    @Test
    fun `the zip that was shared a minute ago is still readable when the next one is shared, as an app that reads the link late would`() {
        val (out, diag) = room()
        val t0 = 100 * DiagnosticsExport.KEEP_MS
        val without = DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { Long.MAX_VALUE }, nowMs = t0)!!
        without.setLastModified(t0)
        val link = without.absoluteFile // what the FileProvider's content link stands for
        DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { Long.MAX_VALUE }, nowMs = t0 + 60_000L)!!
        DiagnosticsExport.forgetZips(out, t0 + 90_000L) // and a projection starting
        assertEquals("the first share is readable", true, link.exists() && link.length() > 0)
    }

    @Test
    fun `a short disk lets go of the zips kept to write this one when that makes room, and otherwise leaves them`() {
        val (out, diag) = room()
        val margin = 16L * 1024 * 1024
        val kept = File(out, "diagnostics-logs-20260101-000000-000.zip").apply { writeBytes(ByteArray(100)) }
        // a disk that has room only once the kept zip is gone
        val zip = DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { if (kept.exists()) margin else Long.MAX_VALUE }, nowMs = kept.lastModified())
        org.junit.Assert.assertNotNull(zip)
        assertEquals(listOf(zip!!.name), out.list()!!.toList())

        try {
            DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { 0L }, nowMs = kept.lastModified())
            org.junit.Assert.fail("expected NotEnoughSpace")
        } catch (e: DiagnosticsExport.NotEnoughSpace) {
            assertEquals("not even all of it would do: the last good one stays, and no .part", listOf(zip.name), out.list()!!.toList())
        }
    }

    @Test
    fun `nothing to export is null, not an empty zip, and leaves no part file`() {
        val out = tmp.newFolder("shared")
        val empty = tmp.newFolder("empty")
        assertEquals(null, DiagnosticsExport.export(listOf("" to empty), out, freeBytes = { Long.MAX_VALUE }))
        assertEquals(emptyList<String>(), out.list()!!.toList())
    }
}
