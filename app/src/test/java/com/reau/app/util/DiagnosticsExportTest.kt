package com.reau.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class DiagnosticsExportTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `zips every file directly in the source dir`() {
        val src = tmp.newFolder("diag")
        File(src, "ride-1.log").writeText("hello")
        File(src, "ride-2.log").writeText("world")
        val dest = File(tmp.root, "out.zip")

        val count = DiagnosticsExport.zipDir(src, dest)

        assertEquals(2, count)
        ZipFile(dest).use { zf ->
            val names = zf.entries().asSequence().map { it.name }.toSet()
            assertEquals(setOf("ride-1.log", "ride-2.log"), names)
        }
    }

    @Test
    fun `an empty source dir produces a zip with zero entries, not a crash`() {
        val src = tmp.newFolder("empty-diag")
        val dest = File(tmp.root, "out2.zip")

        val count = DiagnosticsExport.zipDir(src, dest)

        assertEquals(0, count)
        ZipFile(dest).use { zf -> assertTrue(zf.entries().asSequence().toList().isEmpty()) }
    }

    @Test
    fun `subdirectories inside the source dir are skipped, not walked`() {
        val src = tmp.newFolder("diag-with-subdir")
        File(src, "ride-1.log").writeText("hello")
        File(src, "nested").mkdirs()
        val dest = File(tmp.root, "out3.zip")

        val count = DiagnosticsExport.zipDir(src, dest)

        assertEquals(1, count)
    }

    private val day = DiagnosticsExport.KEEP_MS

    private fun zip(dir: File, name: String, ageMs: Long, now: Long, bytes: Int = 4): File =
        File(dir, "diagnostics-logs-$name.zip").apply { java.io.RandomAccessFile(this, "rw").use { it.setLength(bytes.toLong()) }; setLastModified(now - ageMs) }

    @Test
    fun `a zip shared a moment ago is still there when a projection starts, and a half-written one nobody writes to any more is not`() {
        val dir = tmp.newFolder("shared")
        val now = 10 * day
        val fresh = zip(dir, "a", 5 * 60_000L, now)
        val stale = File(dir, "diagnostics-logs-stale.part").apply { writeText("half"); setLastModified(now - DiagnosticsExport.PART_GRACE_MS) }
        val writing = File(dir, "diagnostics-logs-writing.part").apply { writeText("half"); setLastModified(now - DiagnosticsExport.PART_GRACE_MS + 1) }
        File(dir, "something-else.txt").writeText("not ours to touch")

        assertEquals("only the stale .part", 1, DiagnosticsExport.forgetZips(dir, now))

        assertTrue("the zip the messenger may still be reading", fresh.exists())
        assertFalse(stale.exists())
        assertTrue("a share still writing its .part is not stopped by a projection starting", writing.exists())
        assertEquals(listOf(fresh.name, writing.name, "something-else.txt"), dir.list()!!.sorted())
        assertEquals("no folder, nothing to forget", 0, DiagnosticsExport.forgetZips(File(tmp.root, "absent"), now))
    }

    @Test
    fun `the zips older than the keeping time are forgotten, to the minute`() {
        val dir = tmp.newFolder("shared")
        val now = 10 * day
        val justInside = zip(dir, "inside", day - 1, now)
        val justOutside = zip(dir, "outside", day, now)
        val old = zip(dir, "old", 3 * day, now)

        assertEquals(2, DiagnosticsExport.forgetZips(dir, now))

        assertTrue(justInside.exists())
        assertFalse(justOutside.exists())
        assertFalse(old.exists())
    }

    @Test
    fun `only the newest few are kept, the newest first`() {
        val dir = tmp.newFolder("shared")
        val now = 10 * day
        val zips = (1..5).map { zip(dir, "z$it", it * 60_000L, now) } // z1 is the newest
        assertEquals(2, DiagnosticsExport.forgetZips(dir, now))
        assertEquals(listOf(true, true, true, false, false), zips.map { it.exists() })
    }

    @Test
    fun `the older zips go when together with the newest they weigh too much, but the newest stays however big`() {
        val dir = tmp.newFolder("shared")
        val now = 10 * day
        val big = DiagnosticsExport.KEEP_BYTES.toInt() / 2 + 1
        val newest = zip(dir, "n", 1_000L, now, big)
        val second = zip(dir, "s", 2_000L, now, big)
        val small = zip(dir, "t", 3_000L, now, 3)

        assertEquals(1, DiagnosticsExport.forgetZips(dir, now))

        assertTrue(newest.exists())
        assertFalse("too much with the newest", second.exists())
        assertTrue("a small one still fits", small.exists())
    }

    @Test
    fun `a newest zip over the whole allowance still stays`() {
        val dir = tmp.newFolder("shared")
        val now = 10 * day
        val huge = zip(dir, "h", 1_000L, now, DiagnosticsExport.KEEP_BYTES.toInt() + 1)
        val small = zip(dir, "s", 2_000L, now, 3)
        assertEquals(1, DiagnosticsExport.forgetZips(dir, now))
        assertTrue(huge.exists())
        assertFalse(small.exists())
    }

    @Test
    fun `the zip just written is kept and counted first even when its time is odd`() {
        val dir = tmp.newFolder("shared")
        val now = 10 * day
        val written = zip(dir, "w", 5 * day, now) // a clock that went back: it is old by the clock, new by the share
        val o1 = zip(dir, "o1", 1_000L, now)
        val o2 = zip(dir, "o2", 2_000L, now)
        val o3 = zip(dir, "o3", 3_000L, now)
        val o4 = zip(dir, "o4", 2 * day, now)
        assertEquals(2, DiagnosticsExport.forgetZips(dir, now, newest = written))
        assertEquals(listOf(true, true, true, false, false), listOf(written, o1, o2, o3, o4).map { it.exists() })
    }

    @Test
    fun `zips dated in the future do not push the real newest out, but a few seconds ahead is only a clock's skew`() {
        val dir = tmp.newFolder("shared")
        val now = 10 * day
        val real = zip(dir, "real", 60_000L, now)
        val future = (1..3).map { zip(dir, "future$it", -(60L * 60_000 + it), now) } // an hour ahead: a clock that was set forward and corrected
        val skew = zip(dir, "skew", -(DiagnosticsExport.CLOCK_SKEW_MS - 1), now)
        val over = zip(dir, "over", -(DiagnosticsExport.CLOCK_SKEW_MS + 1), now)

        assertEquals(4, DiagnosticsExport.forgetZips(dir, now))

        assertTrue("the real newest stays", real.exists())
        assertTrue("a little ahead is not from a wrong clock", skew.exists())
        assertFalse("a little too far ahead", over.exists())
        assertEquals(listOf(false, false, false), future.map { it.exists() })
    }

    @Test
    fun `a half-written file dated in the future is left alone, it may be a share writing now`() {
        val dir = tmp.newFolder("shared")
        val now = 10 * day
        val part = File(dir, "diagnostics-logs-x.part").apply { writeText("half"); setLastModified(now + 2 * day) }
        assertEquals(0, DiagnosticsExport.forgetZips(dir, now))
        assertTrue(part.exists())
    }

    @Test
    fun `of two zips of the same moment the one with the higher number is the newer, even past nine`() {
        val dir = tmp.newFolder("shared")
        val now = 10 * day
        val stamp = "diagnostics-logs-20260101-000000-000"
        val names = listOf("$stamp.zip", "$stamp-2.zip", "$stamp-3.zip", "$stamp-10.zip")
        val zips = names.map { File(dir, it).apply { writeText("z"); setLastModified(now - 1_000L) } }
        assertEquals(1, DiagnosticsExport.forgetZips(dir, now))
        assertEquals(listOf(false, true, true, true), zips.map { it.exists() })
    }

    @Test
    fun `the policy is a day, three zips and half a gigabyte`() {
        assertEquals(24L * 60 * 60 * 1000, DiagnosticsExport.KEEP_MS)
        assertEquals(3, DiagnosticsExport.KEEP_COUNT)
        assertEquals(512L * 1024 * 1024, DiagnosticsExport.KEEP_BYTES)
    }

    @Test
    fun `a projection starting forgets with the default policy, not everything`() {
        val src = File("src/main/java/com/reau/app/service/ProjectionService.kt").readText()
        assertTrue(src.contains("DiagnosticsExport.forgetZips(java.io.File(cacheDir, DiagnosticsExport.SHARED_DIR))"))
    }
}
