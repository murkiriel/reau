package com.reau.app.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The failures of the start and of the release say where they were thrown ([com.reau.app.util.FailureText]), not only the class (02/12/2026): the sides
 * that could not be built, a step of the service's or the sides' release, a port of the machine that failed. Read from the source, as the other
 * "...IsWired" tests do.
 */
class FailureTextIsWiredTest {
    private val main = File("src/main/java/com/reau/app/service")
    private fun source(name: String) = File(main, name).readText()

    @Test
    fun `the sides that could not be built are logged with the message and the frames`() {
        val service = source("ProjectionService.kt")
        assertTrue("projection: the sides could not be built: \${com.reau.app.util.FailureText.of(e)}" in service)
        assertFalse("the class alone is not enough", "the sides could not be built: \${e.javaClass.simpleName}" in service)
    }

    @Test
    fun `a step of the release that failed is logged with its frames, in the service and in the sides`() {
        assertTrue("in onDestroy, \$name failed: \${com.reau.app.util.FailureText.of(e)}" in source("ProjectionService.kt"))
        assertTrue("release: \$name failed: \${com.reau.app.util.FailureText.of(e)}" in source("LiveSides.kt"))
    }

    @Test
    fun `a port of the machine that fails is logged with its frames, and a failed prepare too`() {
        val controller = source("ProjectionController.kt")
        assertTrue("\$what failed: \${com.reau.app.util.FailureText.of(e)}" in controller)
        assertTrue("preparing failed: \${com.reau.app.util.FailureText.of(e)}" in controller)
        assertEquals("the rider's text of a refused start is unchanged", 1, Regex("\"\\$\\{e\\.javaClass\\.simpleName}: \\$\\{e\\.message}\"").findAll(controller).count())
    }

    @Test
    fun `what a refusal says reaches the screen as it is and the log without anything personal`() {
        val service = source("ProjectionService.kt")
        // Projection.problem is read on the screen and is not logged anywhere (the state is published, not written); the lines that tell the same failure clean it.
        assertTrue("foreground start refused for types \$types — \${com.reau.app.util.FailureText.clean(why)}" in service)
        assertTrue("publish { current.value = Projection(problem = why) }" in service)
        assertTrue("releasing in onDestroy failed: \${com.reau.app.util.FailureText.of(e)}" in service)
        assertTrue("releasing the sides failed: \${com.reau.app.util.FailureText.of(it)}" in service)
    }
}
