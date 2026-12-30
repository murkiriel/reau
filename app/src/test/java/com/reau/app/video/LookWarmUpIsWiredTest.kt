package com.reau.app.video

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The compositor and the compile apart need OpenGL to run, so the lines that wire them are read from the source, as [CodecDiagnosticsAreWiredTest] does. */
class LookWarmUpIsWiredTest {
    private fun source(name: String) = File("src/main/java/com/reau/app/video/$name").readText()

    private val compositor = source("DashCompositor.kt")
    private val warmUp = source("LookWarmUp.kt")

    @Test
    fun `no look is taken, and none counted as taken, while the shader compiles apart`() {
        val look = compositor.substringAfter("private fun takeLook() {").substringBefore("gl.look()")
        assertTrue(look.contains("!lookWarmUp.ready()) return"))
        assertTrue(look.indexOf("lookWarmUp.ready()") < look.indexOf("lastLookAtMs = now"))
    }

    @Test
    fun `the compositor starts the compile once its own programs are built`() {
        val start = compositor.substringAfter("fun start(sourceW: Int").substringBefore("fun awaitNewPicture")
        assertTrue(start.contains("gl.prepareOverlay()"))
        assertTrue(start.indexOf("gl.prepareOverlay()") < start.indexOf("lookWarmUp.begin(log)"))
        assertTrue(compositor.contains("private val lookWarmUp = LookWarmUp.shared"))
    }

    @Test
    fun `the compile is a look's own code on a context that is always let go`() {
        val compile = warmUp.substringAfter("private fun compileLookShader() {")
        assertTrue(compile.contains("val gl = CompositorGl()"))
        assertTrue(compile.contains("gl.look()"))
        val after = compile.substringAfter("finally {")
        assertTrue(after.contains("gl.release()"))
        assertTrue(after.contains("EGL14.eglReleaseThread()"))
    }
}
