package com.reau.app.dash

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.Description
import org.junit.runners.model.Statement

/** Two builds on one machine do not share the phone's two ports: a test that opens them waits for its turn. */
class PhonePortsRuleTest {
    private fun channel() = RandomAccessFile(File(System.getProperty("java.io.tmpdir"), "reau-fake-dash.lock"), "rw").channel

    @Test
    fun `the lock of the ports is held while a test with the rule runs, and let go after it`() {
        var ran = false
        val test = object : Statement() {
            override fun evaluate() {
                ran = true
                channel().use { assertThrows(OverlappingFileLockException::class.java) { it.tryLock() } }
            }
        }
        PhonePortsRule().apply(test, Description.EMPTY).evaluate()
        assertTrue(ran)
        // Null when another build has it now, which is as good: this process let go of it.
        channel().use { it.tryLock()?.release() }
    }

    @Test
    fun `every test that makes a socket of the dash has the rule`() {
        // Refused before a port is bound: it opens none.
        val none = setOf("DashSocketRefusedTest.kt", "PhonePortsRuleTest.kt")
        val without = File("src/test/java").walk().filter { it.extension == "kt" && it.name !in none }
            .filter { file -> file.readText().let { Regex("""\bDashSocket\(""").containsMatchIn(it) && "PhonePortsRule()" !in it } }
        assertEquals(emptyList<String>(), without.map { it.name }.toList())
    }
}
