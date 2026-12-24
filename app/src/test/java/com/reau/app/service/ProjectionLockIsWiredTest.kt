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
        assertTrue(refusal, "ProjectionLock.shared" in refusal && "lock.acquire(lockOwner)" in refusal)
        val held = refusal.between("ProjectionLock.Outcome.OTHER_HOLDS ->", "ProjectionLock.Outcome.UNAVAILABLE ->")
        assertTrue("the rider reads why: $held", "getString(R.string.problem_other_version)" in held)
        val acquired = refusal.between("ProjectionLock.Outcome.ACQUIRED ->", "ProjectionLock.Outcome.KEPT ->")
        assertTrue("the start goes on, with a line in the log that the lock was taken: $acquired", acquired.trim().removeSuffix("}").trim().endsWith("null") && "log(ProjectionLock.TAKEN_LINE)" in acquired)
        val kept = refusal.between("ProjectionLock.Outcome.KEPT ->", "ProjectionLock.Outcome.OTHER_HOLDS ->")
        assertTrue("the start goes on, with the line that the lock was kept: $kept", kept.trim().removeSuffix("}").trim().endsWith("null") && "log(ProjectionLock.KEPT_LINE)" in kept)
        assertTrue("what the line says is the answer of the acquire itself, never a state read after it or a look before it: $refusal", "holds()" !in refusal && "keptByLastAcquire" !in refusal)
        val unavailable = refusal.substringAfter("ProjectionLock.Outcome.UNAVAILABLE ->")
        assertTrue("a lock that cannot be opened does not stop the rider: $unavailable", "problem_other_version" !in unavailable && "going on without it" in unavailable)
    }

    @Test
    fun `the lock goes only when the service is destroyed, after the sides, and not when the projection is released`() {
        val release = service.between("override fun release() {", "override fun startAndroidAuto()")
        assertTrue("the sides are still holding the dash's Wi-Fi and the ports at the release: the lock stays until the destroy: $release", "ProjectionLock" !in release)
        val all = service.between("private fun releaseAll(", "private fun noteTapDuringStop")
        assertTrue(all, "\"projection-lock\" to { releaseProjectionLock() }" in all)
        val sides = all.indexOf("\"sides\" to {")
        val locks = all.indexOf("\"projection-lock\" to")
        assertTrue("the sides are let go first: $all", sides in 0 until locks)
        assertEquals("one step in the list", 1, Regex("\"projection-lock\" to").findAll(all).count())
        assertEquals("the service takes it in one place", 1, Regex("ProjectionLock\\.shared\\.acquire\\(|lock\\.acquire\\(").findAll(service).count())
        assertTrue("with its own token", "lock.acquire(lockOwner)" in service && "private val lockOwner = Any()" in service)
        // Whatever ends the release half-way (an Error, no thread for it) lets the lock go as well, always as the owner and always through the one function that writes the line.
        assertEquals("the one place that releases it, as the owner", 1, Regex("ProjectionLock\\.shared\\.release\\(lockOwner\\)").findAll(service).count())
        assertEquals("no release without the token", 1, Regex("ProjectionLock\\.shared\\.release\\(").findAll(service).count())
        val helper = service.between("private fun releaseProjectionLock() {", "\n    }")
        assertTrue("the line only when this call let it go: $helper", "if (ProjectionLock.shared.release(lockOwner)) log(ProjectionLock.RELEASED_LINE)" in helper)
        assertEquals("the step and the two ways the release can fail", 3, Regex("releaseProjectionLock\\(\\)").findAll(service).count() - 1)
        val failing = service.between("val failed = { e: Throwable ->", "BackgroundRelease.run(")
        assertTrue(failing, "releaseProjectionLock()" in failing)
        val noThread = service.between("}.onFailure {\n            ReleaseGate.shared.end(this)", "log(")
        assertTrue(noThread, "releaseProjectionLock()" in noThread)
    }

    @Test
    fun `the refusal has its text in the four languages`() {
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$dir/strings_extra.xml").readText()
            assertTrue(dir, Regex("""<string name="problem_other_version">[^<]{10,}</string>""").containsMatchIn(xml))
        }
    }
}
