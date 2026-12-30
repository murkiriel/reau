package com.reau.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The look's shader is short on purpose: compiled inside the full filters' one, a Moto G Play took up to 19 s on the first look after an install, with nothing going to the dash (bench of
 * 30/12/2026). The pixels of the two are compared on a phone (`LookShaderTest`); here, what keeps them equal and what keeps it short.
 */
class LookShaderSourceTest {
    private val box = CompositorGl.BOX_FRAGMENT_SOURCE
    private val full = CompositorGl.FILTER_FRAGMENT_SOURCE

    private fun lines(source: String) = source.lines().map { it.substringBefore("//").trim() }.filter { it.isNotEmpty() }

    @Test
    fun `every line of the short shader is one of the full filters' own`() {
        val own = lines(box).filterNot { it in lines(full) }
        assertEquals(emptyList<String>(), own)
    }

    @Test
    fun `it takes the sixteen taps of the average, at the same precision`() {
        assertTrue("precision highp float;" in box)
        assertTrue("sum += texture2D(sTexture, uv + (vec2(float(i), float(j)) * 0.25 - 0.375) * uDestStep);" in box)
        assertTrue("return sum / 16.0;" in box)
        assertEquals(1, Regex("texture2D\\(").findAll(box).count())
    }

    @Test
    fun `no other filter is compiled with it`() {
        listOf("uKernel", "uSharpen", "catmullRom", "pick(").forEach { assertFalse(it, it in box) }
    }

    @Test
    fun `the average alone takes the short shader`() {
        assertTrue(ReductionFilter(ReductionFilter.Kernel.BOX).isAverage)
        assertFalse(ReductionFilter(ReductionFilter.Kernel.BOX, 0.5f).isAverage)
        assertFalse(ReductionFilter(ReductionFilter.Kernel.SOFT).isAverage)
        assertFalse(ReductionFilter.CURRENT.isAverage)
    }

    @Test
    fun `the compositor and the high resolution draw the average with it`() {
        val gl = File("src/main/java/com/reau/app/video/CompositorGl.kt").readText()
        val scaled = File("src/main/java/com/reau/app/video/ScaledPicture.kt").readText()
        assertTrue("variant.isAverage -> boxProgram()" in gl)
        assertTrue("buildProgram(VERTEX_SOURCE, boxSource)" in gl)
        assertTrue("ScaledPicture(::buildProgram, boxSource)" in gl)
        assertTrue("LOOK_FILTER = ReductionFilter(ReductionFilter.Kernel.BOX)" in gl)
        assertTrue("shrink(drawProgram(used), " in scaled)
        assertTrue("build(VERTEX, boxSource)" in scaled)
        assertTrue("shrink(copyProgramFor(filter), " in scaled)
        assertTrue("build(VERTEX, copyOf(boxSource))" in scaled)
    }
}
