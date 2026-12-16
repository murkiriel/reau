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

    private fun share(out: File, diag: File, nowMs: Long, free: (File) -> Long = { Long.MAX_VALUE }) = share(out, diag, { nowMs }, free)

    private fun share(out: File, diag: File, clock: () -> Long, free: (File) -> Long = { Long.MAX_VALUE }) =
        DiagnosticsExport.export(listOf("" to diag), out, freeBytes = free, clock = clock)!!

    @Test
    fun `every export has a name of its own, and the earlier ones are kept for a while, the newest few`() {
        val (out, diag) = room()
        val day = DiagnosticsExport.KEEP_MS
        val t0 = 100 * day
        val first = share(out, diag, t0)
        val second = share(out, diag, t0 + 1_000L)
        val sameMoment = share(out, diag, t0 + 1_000L)
        org.junit.Assert.assertNotEquals(first.name, second.name)
        sameMoment.setLastModified(t0 + 1_001L) // the later of the two, to the file system's eyes: the one with "-2" is the newer
        org.junit.Assert.assertNotEquals("the same instant never overwrites", second.name, sameMoment.name)
        assertEquals("-2", sameMoment.name.removeSuffix(".zip").takeLast(2))
        assertEquals("the zip is dated by the same clock as its name", t0 + 1_000L, second.lastModified())
        assertEquals("the app handed the first link may still be reading it, and no .part is left", setOf(first.name, second.name, sameMoment.name), out.list()!!.toSet())

        val fourth = share(out, diag, t0 + 2_000L)
        assertEquals("the oldest of four goes", setOf(second.name, sameMoment.name, fourth.name), out.list()!!.toSet())
        val fifth = share(out, diag, t0 + 3_000L)
        assertEquals("then the older of the two of the same moment", setOf(sameMoment.name, fourth.name, fifth.name), out.list()!!.toSet())

        val later = share(out, diag, t0 + 3 * day)
        assertEquals("a day later only the new one is left", setOf(later.name), out.list()!!.toSet())
    }

    @Test
    fun `the zip that was shared a minute ago is still readable when the next one is shared, as an app that reads the link late would`() {
        val (out, diag) = room()
        val t0 = 100 * DiagnosticsExport.KEEP_MS
        val link = share(out, diag, t0).absoluteFile // what the FileProvider's content link stands for
        share(out, diag, t0 + 60_000L)
        DiagnosticsExport.forgetZips(out, t0 + 90_000L) // and a projection starting
        assertEquals("the first share is readable", true, link.exists() && link.length() > 0)
    }

    @Test
    fun `a share does not touch the half-written file of another share, and writes to a file of its own`() {
        val (out, diag) = room()
        val t0 = 100 * DiagnosticsExport.KEEP_MS
        val other = File(out, "diagnostics-logs.part").apply { writeText("another share is writing this"); setLastModified(t0) }
        val zip = share(out, diag, t0)
        assertEquals("another share is writing this", other.readText())
        assertEquals(setOf(other.name, zip.name), out.list()!!.toSet())
        assertEquals(listOf("ride-1.log"), names(zip).filter { it.endsWith(".log") })
    }

    private fun keptZips(out: File, count: Int, t0: Long) = (1..count).map { i ->
        File(out, "diagnostics-logs-2026010$i-000000-000.zip").apply { writeBytes(ByteArray(100)); setLastModified(t0 - (count - i + 1) * 1_000L) } // 1 is the oldest
    }

    private val margin = 16L * 1024 * 1024

    private fun room2(): Pair<File, File> = tmp.newFolder("shared2") to tmp.newFolder("diag2").apply { File(this, "ride-1.log").writeText("abcdef") }

    @Test
    fun `a short disk lets go of the kept zips from the oldest, reading the room after each, and stops when it fits`() {
        val (out, diag) = room()
        val t0 = 100 * DiagnosticsExport.KEEP_MS
        val (z1, z2, z3) = keptZips(out, 3, t0)
        val asked = mutableListOf<Int>()
        // every kept zip that is gone is 100 bytes of room; the six bytes of the log need 6 over the margin
        val zip = share(out, diag, t0) { dir ->
            val kept = dir.list()!!.count { it.endsWith(".zip") }
            asked += kept
            margin + 100L * (3 - kept)
        }
        assertEquals("the room asked before and after the oldest went, and no more", listOf(3, 2), asked)
        assertEquals(listOf(false, true, true), listOf(z1, z2, z3).map { it.exists() })
        assertEquals(setOf(z2.name, z3.name, zip.name), out.list()!!.toSet())
    }

    @Test
    fun `a short disk lets go of the plain zip before the numbered ones of the same moment, the numbers by their value`() {
        val (out, diag) = room()
        val t0 = 100 * DiagnosticsExport.KEEP_MS
        val stamp = "diagnostics-logs-20260101-000000-000"
        val (plain, two, ten) = listOf("$stamp.zip", "$stamp-2.zip", "$stamp-10.zip").map { File(out, it).apply { writeBytes(ByteArray(100)); setLastModified(t0 - 1_000L) } }
        share(out, diag, t0) { dir -> margin + 100L * (3 - dir.list()!!.count { it.endsWith(".zip") }) }
        assertEquals("the plain one is the oldest of the three", listOf(false, true, true), listOf(plain, two, ten).map { it.exists() })

        // and with the plain one gone, the "-2" goes before the "-10"
        val (out2, diag2) = room2()
        val two2 = File(out2, "$stamp-2.zip").apply { writeBytes(ByteArray(100)); setLastModified(t0 - 1_000L) }
        val ten2 = File(out2, "$stamp-10.zip").apply { writeBytes(ByteArray(100)); setLastModified(t0 - 1_000L) }
        share(out2, diag2, t0) { dir -> margin + 100L * (2 - dir.list()!!.count { it.endsWith(".zip") }) }
        assertEquals(listOf(false, true), listOf(two2, ten2).map { it.exists() })
    }

    @Test
    fun `a short disk lets go of a zip dated in the future before the valid ones`() {
        val (out, diag) = room()
        val t0 = 100 * DiagnosticsExport.KEEP_MS
        val (z1, z2, z3) = keptZips(out, 3, t0)
        z3.setLastModified(t0 + 3_600_000L) // a wrong clock: it would be the newest to a plain sort, and the last to go
        share(out, diag, t0) { dir -> margin + 100L * (3 - dir.list()!!.count { it.endsWith(".zip") }) }
        assertEquals(listOf(true, true, false), listOf(z1, z2, z3).map { it.exists() })
    }

    @Test
    fun `a short disk where not even all the kept zips would make room leaves them all and says so`() {
        val (out, diag) = room()
        val t0 = 100 * DiagnosticsExport.KEEP_MS
        val kept = keptZips(out, 3, t0)
        try {
            share(out, diag, t0) { 0L }
            org.junit.Assert.fail("expected NotEnoughSpace")
        } catch (e: DiagnosticsExport.NotEnoughSpace) {
            assertEquals("nothing deleted, and no .part", kept.map { it.name }.toSet(), out.list()!!.toSet())
        }
    }

    @Test
    fun `a short disk that gets worse while it lets go stops before the last kept zip, for it could not make room any more`() {
        val (out, diag) = room()
        val t0 = 100 * DiagnosticsExport.KEEP_MS
        val (z1, z2, z3) = keptZips(out, 3, t0)
        var asks = 0
        try {
            // the room is the margin at first (6 bytes short, 300 held make it), then something else takes 10 KB
            share(out, diag, t0) { if (asks++ == 0) margin else margin - 10_000L }
            org.junit.Assert.fail("expected NotEnoughSpace")
        } catch (e: DiagnosticsExport.NotEnoughSpace) {
            assertEquals("the first went, then the rest could not make it: stop", listOf(false, true, true), listOf(z1, z2, z3).map { it.exists() })
        }
    }

    @Test
    fun `a half-written file nobody writes to any more is deleted before the room is measured, so it cannot be what makes the room short`() {
        val (out, diag) = room()
        val t0 = 100 * DiagnosticsExport.KEEP_MS
        val orphan = File(out, "diagnostics-logs-orphan.part").apply { writeBytes(ByteArray(100)); setLastModified(t0 - DiagnosticsExport.PART_GRACE_MS) }
        val writing = File(out, "diagnostics-logs-writing.part").apply { writeBytes(ByteArray(100)); setLastModified(t0 - 1_000L) }
        val zip = share(out, diag, t0) { if (orphan.exists()) 0L else Long.MAX_VALUE }
        assertEquals(setOf(zip.name, writing.name), out.list()!!.toSet())
    }

    /** A share of the recordings that takes minutes, with another that starts and even ends in the meantime: the clock is read when each one publishes. */
    @Test
    fun `the half-written files are judged by the time of the publication, one that began meanwhile stays and one that went stale meanwhile goes`() {
        val (out, diag) = room()
        val t0 = 100 * DiagnosticsExport.KEEP_MS
        var now = t0
        lateinit var began: File
        lateinit var stale: File
        val zip = share(out, diag, { now }) { dir ->
            now = t0 + 5 * 60_000L // the long one is still being written
            began = File(dir, "diagnostics-logs-began.part").apply { writeText("half"); setLastModified(t0 + 4 * 60_000L) } // a minute ago, by the publication's clock
            stale = File(dir, "diagnostics-logs-stale.part").apply { writeText("half"); setLastModified(t0 - 9 * 60_000L) } // 9 min at the start, 14 at the publication
            Long.MAX_VALUE
        }
        assertEquals("named by the time it was published", t0 + 5 * 60_000L, zip.lastModified())
        assertEquals(true, began.exists())
        assertEquals("past its ten minutes by the clock of the publication, not of the start", false, stale.exists())
    }

    @Test
    fun `a long share does not take for a wrong clock the zip of one that ended meanwhile, which the messenger was already handed`() {
        val (out, diag) = room()
        val t0 = 100 * DiagnosticsExport.KEEP_MS
        var now = t0
        lateinit var shortOne: File
        val long = share(out, diag, { now }) { dir ->
            now = t0 + 5 * 60_000L
            shortOne = File(dir, "diagnostics-logs-short.zip").apply { writeBytes(ByteArray(10)); setLastModified(t0 + 3 * 60_000L) }
            Long.MAX_VALUE
        }
        assertEquals(true, shortOne.exists())
        assertEquals(true, long.exists())
    }

    @Test
    fun `nothing to export is null, not an empty zip, and leaves no part file`() {
        val out = tmp.newFolder("shared")
        val empty = tmp.newFolder("empty")
        assertEquals(null, DiagnosticsExport.export(listOf("" to empty), out, freeBytes = { Long.MAX_VALUE }))
        assertEquals(emptyList<String>(), out.list()!!.toList())
    }
}
