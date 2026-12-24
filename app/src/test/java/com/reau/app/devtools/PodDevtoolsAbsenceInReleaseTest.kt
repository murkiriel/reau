package com.reau.app.devtools

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Pod's arrow test and the Pod's simulated failures (13/12/2026) never exist in a release: the stubs answer none and can arm nothing, and the main source only reads and ends them. */
class PodDevtoolsAbsenceInReleaseTest {
    private val root = File("src")
    private fun mainSources(): List<File> = File(root, "main").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    private fun code(path: String) = File(root, path).readLines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("/*") || it.trimStart().startsWith("//") }.joinToString("\n")

    @Test
    fun `the release PodArrowTrial can only answer none and end nothing`() {
        val stub = code("release/java/com/reau/app/devtools/PodArrowTrial.kt")
        assertTrue(stub, "fun guidance(): NavGuidance? = null" in stub)
        assertTrue(stub, "fun stop() = Unit" in stub)
        assertFalse(stub, "next" in stub || "previous" in stub || "StateFlow" in stub || "var " in stub || "val " in stub || "RideDiagnostics" in stub)
        assertEquals(2, Regex("""\bfun\b""").findAll(stub).count())
    }

    @Test
    fun `the release PodFaultInjection is never armed, answers none, and has no case`() {
        val stub = code("release/java/com/reau/app/devtools/PodFaultInjection.kt")
        assertTrue(stub, "fun take(): ProjectionEvent.PodChanged? = null" in stub)
        assertTrue(stub, "fun reset() = Unit" in stub)
        assertFalse(stub, "fun arm" in stub || "enum" in stub || "var " in stub || "Queue" in stub || "RideDiagnostics" in stub)
        assertEquals(2, Regex("""\bfun\b""").findAll(stub).count())
        // The time the sides keep a simulated case is the same constant in the two builds.
        assertEquals(
            Regex("""const val HOLD_MS = (\S+)""").find(code("debug/java/com/reau/app/devtools/PodFaultInjection.kt"))!!.groupValues[1],
            Regex("""const val HOLD_MS = (\S+)""").find(stub)!!.groupValues[1],
        )
    }

    @Test
    fun `the main source reads the Pod's guidance, takes the simulated case, resets and ends them, and arms nothing`() {
        val arrow = mainSources().flatMap { f -> Regex("""PodArrowTrial(?:\.|::)(\w+)""").findAll(f.readText()).map { it.groupValues[1] to f.name }.toList() }
        assertEquals(arrow.toString(), listOf("guidance" to "PodDrive.kt", "stop" to "PodSides.kt"), arrow.sortedBy { it.second })
        val fault = mainSources().flatMap { f -> Regex("""PodFaultInjection\.(\w+)""").findAll(f.readText()).map { it.groupValues[1] to f.name }.toList() }.toSet()
        assertEquals(fault.toString(), setOf("HOLD_MS" to "PodSides.kt", "reset" to "PodSides.kt", "take" to "PodSides.kt"), fault)
    }

    @Test
    fun `nothing of the Pod's tests, their screen, texts or log is in the main source`() {
        for (f in mainSources()) {
            val body = f.readText()
            assertFalse("${f.name} has the Pod's test tags", "debug_pod_" in body || "debug_fire_pod" in body || "debug_fault_pod" in body)
            assertFalse("${f.name} steps the Pod's arrow test", Regex("""PodArrowTrial\.(next|previous)""").containsMatchIn(body))
            assertFalse("${f.name} arms a Pod fault", "PodFaultInjection.arm" in body || "PodFaultInjection.Case" in body)
        }
        assertTrue(File(root, "debug/java/com/reau/app/devtools/DebugTriggers.kt").readText().contains("debug_pod_arrow_next"))
        assertFalse(File(root, "release/java/com/reau/app/devtools/DebugTriggers.kt").readText().contains("debug_pod"))
    }
}
