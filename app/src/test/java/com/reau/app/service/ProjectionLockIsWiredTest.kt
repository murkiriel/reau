package com.reau.app.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The projection takes the one-projection lock ([ProjectionLock]) before it touches the dash or Android Auto, refuses to start with a text for the rider when the other REau app holds it,
 * and lets it go however the projection ends. The service needs Android, so the places are read from the source, as the other "...IsWired" tests do; what the lock does is
 * [ProjectionLockTest]'s.
 */
class ProjectionLockIsWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private fun code(text: String): String =
        text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("(?m)(^|\\s)//.*$"), "")

    private val service = code(File(main, "service/ProjectionService.kt").readText())

    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", contains(start))
        val rest = substringAfter(start)
        assertTrue("the end anchor is gone after '$start': $end", rest.contains(end))
        return rest.substringBefore(end)
    }

    @Test
    fun `the lock is taken in the preparation, before the sides are looked at, and a lock held by the other app refuses the start with its text`() {
        val prepare = service.between("override fun prepare(): String? {", "override fun release() {")
        val refused = prepare.indexOf("refusal()?.let { return it }")
        assertTrue(prepare, refused >= 0)
        assertTrue("before the earlier runs' reports and the locks", refused < prepare.indexOf("worker.execute { housekeeping() }"))
        val first = service.between("private fun refusal(): String? =", "sidesFailure != null ->")
        assertTrue("the other app is asked before the sides are looked at: $first", first.trim() == "otherVersionRefusal() ?: when {")
        val refusal = service.between("private fun otherVersionRefusal(): String? {", "private fun refusal(): String? =")
        assertTrue(refusal, "ProjectionLock.shared" in refusal && "lock.acquire()" in refusal)
        val held = refusal.between("ProjectionLock.Outcome.OTHER_HOLDS ->", "ProjectionLock.Outcome.UNAVAILABLE ->")
        assertTrue("the rider reads why: $held", "getString(R.string.problem_other_version)" in held)
        val acquired = refusal.between("ProjectionLock.Outcome.ACQUIRED ->", "ProjectionLock.Outcome.OTHER_HOLDS ->")
        assertTrue("the start goes on: $acquired", acquired.trim() == "null")
        val unavailable = refusal.substringAfter("ProjectionLock.Outcome.UNAVAILABLE ->")
        assertTrue("a lock that cannot be opened does not stop the rider: $unavailable", "problem_other_version" !in unavailable && "going on without it" in unavailable)
    }

    @Test
    fun `the lock goes when the projection is released and when the service is destroyed`() {
        val release = service.between("override fun release() {", "override fun startAndroidAuto()")
        assertTrue(release, "ProjectionLock.shared.release()" in release)
        val all = service.between("private fun releaseAll(", "private fun noteTapDuringStop")
        assertTrue(all, "\"projection-lock\" to { ProjectionLock.shared.release() }" in all)
        assertEquals("the service takes it in one place and lets it go in two", 1, Regex("ProjectionLock\\.shared\\.acquire\\(|lock\\.acquire\\(").findAll(service).count())
        assertEquals(2, Regex("ProjectionLock\\.shared\\.release\\(\\)").findAll(service).count())
    }

    @Test
    fun `the refusal has its text in the four languages`() {
        for (dir in listOf("values", "values-pt", "values-es", "values-hi")) {
            val xml = File("src/main/res/$dir/strings_extra.xml").readText()
            assertTrue(dir, Regex("""<string name="problem_other_version">[^<]{10,}</string>""").containsMatchIn(xml))
        }
    }
}
