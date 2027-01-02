package com.reau.app.ui

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The beat of the donation heart (the owner's, 16/12/2026): a soft double beat, 1.00 → 1.10 → 1.00 → 1.06 → 1.00 in 0.6 s, then 2 s of rest, in a loop; only the heart of the main bar, in the
 * layer; and it beats even where Android's "remove animations" is on (the owner: "o coração é pequeno então não vai ter problema").
 */
class HeartPulseTest {
    private val src = File("src").takeIf { it.isDirectory } ?: File("app/src")
    private fun code(name: String) = File(src, "main/java/com/reau/app/ui/$name").readText()
        .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("""(?m)^\s*//.*$"""), "")

    @Test
    fun `the double beat has the owner's keys and stays between 1 and 1,10`() {
        assertEquals(600L, HeartPulse.BEAT_MS)
        assertEquals(2000L, HeartPulse.PAUSE_MS)
        assertEquals(1.00f, HeartPulse.scaleAt(0), 0f)
        assertEquals(1.10f, HeartPulse.scaleAt(150), 0.0001f)
        assertEquals(1.00f, HeartPulse.scaleAt(300), 0.0001f)
        assertEquals(1.06f, HeartPulse.scaleAt(420), 0.0001f)
        assertEquals(1.00f, HeartPulse.scaleAt(600), 0f)
        assertEquals("outside the beat the heart is still", 1f, HeartPulse.scaleAt(5000), 0f)
        assertEquals(1f, HeartPulse.scaleAt(-5), 0f)
        for (ms in 0L..600L) assertTrue("$ms: ${HeartPulse.scaleAt(ms)}", HeartPulse.scaleAt(ms) in 1f..1.1001f)
        assertTrue("rising to the first top", (1L..150L).all { HeartPulse.scaleAt(it) >= HeartPulse.scaleAt(it - 1) })
        assertTrue("falling to the dip", (151L..300L).all { HeartPulse.scaleAt(it) <= HeartPulse.scaleAt(it - 1) })
        assertTrue("the second top is softer than the first", HeartPulse.scaleAt(420) < HeartPulse.scaleAt(150))
    }

    private class Run(val scales: List<Float>, val pauses: List<Long>, val frames: Int)

    /** Two cycles of the loop with frames of 16 ms and a pause that only records, inside a coroutine whose [MotionDurationScale] is [scale]. */
    private fun runTwoCycles(scale: Float): Run {
        val scales = ArrayList<Float>()
        val pauses = ArrayList<Long>()
        var now = 1000L
        var frames = 0
        val context = object : MotionDurationScale {
            override val scaleFactor: Float = scale
        }
        runBlocking {
            withContext(context) {
                try {
                    HeartPulse.run(
                        { scales += it },
                        { frames++; now += 16L; now },
                        { pauses += it; if (pauses.size == 2) throw CancellationException("two cycles are enough") },
                    )
                } catch (_: CancellationException) {
                    // the end of the test's two cycles
                }
            }
        }
        return Run(scales, pauses, frames)
    }

    @Test
    fun `the loop beats twice, rests two seconds, and goes again`() {
        val run = runTwoCycles(1f)
        assertEquals(listOf(HeartPulse.PAUSE_MS, HeartPulse.PAUSE_MS), run.pauses)
        assertEquals("the heart is back at 1 before each rest", 1f, run.scales.last(), 0f)
        assertEquals(1.10f, run.scales.max(), 0.01f)
        assertTrue("30 a second: ${run.scales.size}", run.scales.size in 2 * 18..2 * 20)
        val tops = run.scales.indices.filter { i -> i > 0 && i < run.scales.size - 1 && run.scales[i] > run.scales[i - 1] && run.scales[i] >= run.scales[i + 1] && run.scales[i] > 1.02f }
        assertEquals("two tops in each of the two cycles: $tops", 4, tops.size)
        assertTrue("it asks for frames while it beats: ${run.frames}", run.frames > 2 * (HeartPulse.BEAT_MS / 16) - 4)
    }

    @Test
    fun `the heart beats the same with the system's animation scale at zero (remove animations)`() {
        val normal = runTwoCycles(1f)
        val off = runTwoCycles(0f)
        assertEquals(normal.scales, off.scales)
        assertEquals(normal.pauses, off.pauses)
        assertTrue("it really beats", off.scales.max() > 1.09f)
    }

    @Test
    fun `the frames are asked as an infinite animation, so that a test rule can cancel the beat, and as a plain frame without one`() {
        val clock = object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = onFrame(7_000_000L)
        }
        assertEquals(7L, runBlocking(clock) { nextFrameMs() })
        var asked = 0
        val policy = object : InfiniteAnimationPolicy {
            override suspend fun <R> onInfiniteOperation(block: suspend () -> R): R {
                asked++
                throw CancellationException("a test rule cancels the infinite animations")
            }
        }
        var cancelled = false
        try {
            runBlocking(clock + policy) { nextFrameMs() }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertEquals(1, asked)
        assertTrue("the policy's cancellation reaches the beat", cancelled)
    }

    @Test
    fun `the beat is drawn in the layer, follows no system scale, and only the bar's heart has it`() {
        val sheet = code("DonateSheet.kt")
        val pulse = code("HeartPulse.kt")
        assertTrue(sheet.contains("Modifier.size(24.dp).graphicsLayer { scaleX = beat(); scaleY = beat() }"))
        assertTrue("the scale is read in the layer, as a function, so nothing recomposes", sheet.contains("fun rememberHeartScale(beating: Boolean): () -> Float") && sheet.contains("return remember { { scale.floatValue } }"))
        assertTrue(sheet.contains("HeartPulse.run({ scale.floatValue = it }, ::nextFrameMs, { delay(it) })"))
        assertTrue(pulse.contains("coroutineContext[InfiniteAnimationPolicy]?.onInfiniteOperation(frame) ?: frame()"))
        for (name in listOf("DonateSheet.kt", "HeartPulse.kt")) {
            val text = code(name)
            for (word in listOf("rememberAnimationsOn", "areAnimatorsEnabled", "rememberInfiniteTransition", "animateFloat", "Animatable", "ANIMATOR_DURATION_SCALE", "MotionDurationScale", "animateAsState")) {
                assertFalse("$name uses $word, which follows or can follow the system's animation scale", text.contains(word))
            }
        }
        val title = sheet.substring(sheet.indexOf("private fun Title()"), sheet.indexOf("private fun WayRow("))
        assertFalse("the sheet's title heart does not beat", title.contains("graphicsLayer") || title.contains("beat"))
        assertEquals("one beat only", 1, Regex("\\.graphicsLayer \\{").findAll(sheet).count())
        val bar = code("MainScreen.kt")
        assertTrue(bar.contains("startAction = { DonateAction(beating = !extras.screenCovered, PodLook.podSide(p, state.podInUse)) }"))
    }
}
