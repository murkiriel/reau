package com.reau.app.dash.video

import java.util.Locale
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The regulation with the ceiling of the P frames at 16 kB (26/12/2026) does not hold the picture at a low bitrate. An hour of a stream is run through the app's own [KeyframeCap], with one keyframe a
 * second, at 4 and at 6 fps, every frame's size drawn from a distribution and scaled by the factor the codec was last asked with, as the encoder answers. The distribution is the one measured at
 * 4 fps and 512 kbps (P frames: median 9.9 kB, p90 15.3, p95 17.1, p99 23.7; keyframes: median 15 kB); at 6 fps the same bitrate is shared by more P frames, each 4/6 the size. Every table is printed.
 */
class BigFramesRegulationTest {
    private val pFrames = listOf(0.0 to 500, 0.1 to 2_128, 0.25 to 4_640, 0.5 to 9_856, 0.75 to 12_672, 0.9 to 15_280, 0.95 to 17_120, 0.99 to 23_680, 0.999 to 37_232, 1.0 to 50_000)
    private val keyframes = listOf(0.0 to 700, 0.1 to 7_856, 0.25 to 14_448, 0.5 to 15_072, 0.75 to 15_632, 0.9 to 16_144, 0.95 to 16_992, 0.99 to 22_800, 1.0 to 50_000)

    private fun List<Pair<Double, Int>>.draw(r: Random): Double {
        val u = r.nextDouble()
        val (a, b) = zipWithNext().first { u <= it.second.first }
        return a.second + (b.second - a.second) * (u - a.first) / (b.first - a.first)
    }

    private class Result(val mean: Double, val min: Double, val under90: Double, val under70: Double, val perMinute: Double, val cap: KeyframeCap)

    /** [keyScale] shrinks the keyframes (a calmer road than the measured one); [pScale] is the P frames' share of the bitrate at [fps]. */
    private fun run(fps: Int, ceiling: Int, pScale: Double, keyScale: Double): Result {
        val cap = KeyframeCap()
        cap.startRamp()
        val random = Random(1L)
        var changes = 0
        val factors = ArrayList<Double>(SECONDS * fps)
        repeat(SECONDS) {
            for (i in 0 until fps) {
                factors += cap.factor
                val key = i == 0
                val size = (if (key) keyframes.draw(random) * keyScale else pFrames.draw(random) * pScale) * cap.factor
                val change = if (key) cap.onKeyframe(size.toInt()) else cap.onOversizeFrame(size.toInt(), ceiling)
                if (change != null) changes++
            }
        }
        val after = factors.drop(OPENING_SECONDS * fps)
        return Result(after.average(), after.min(), after.count { it < 0.9 } * 100.0 / after.size, after.count { it < 0.7 } * 100.0 / after.size, changes * 60.0 / SECONDS, cap)
    }

    private val cases = listOf(Triple(4, 1.0, 1.0), Triple(4, 1.0, 0.7), Triple(6, 4.0 / 6, 1.0), Triple(6, 4.0 / 6, 0.7))

    @Test
    fun `an hour with the ceiling at 16 kB keeps the mean factor close to the one at 30 kB, over the floor, and the bitrate comes all the way back`() {
        for ((fps, pScale, keyScale) in cases) {
            val old = run(fps, OLD_CEILING, pScale, keyScale)
            val now = run(fps, BigFrames.CEILING_BYTES, pScale, keyScale)
            for ((name, r) in listOf("30 kB" to old, "16 kB" to now)) {
                println(
                    String.format(
                        Locale.US, "fps=%d keys=x%.1f ceiling %s: mean %.3f, min %.2f, under 0.9 %.1f %%, under 0.7 %.1f %%, %.1f asks a minute",
                        fps, keyScale, name, r.mean, r.min, r.under90, r.under70, r.perMinute,
                    ),
                )
            }
            assertTrue("$fps fps: never under the floor", now.min >= KeyframeCap.FLOOR)
            assertTrue("$fps fps: mean ${now.mean} against ${old.mean}", now.mean > old.mean - MEAN_MARGIN)
            assertTrue("$fps fps: mean ${now.mean}", now.mean >= MEAN_FLOOR)
            assertTrue("$fps fps: ${now.under70} % under 0.7", now.under70 < UNDER_70_MOST)
            // Calm frames after it: the full bitrate is back in 15 s at the most, whatever the factor was left at.
            var seconds = 0
            while (now.cap.factor < 1.0 && seconds < CALM_SECONDS_MOST) {
                now.cap.onKeyframe(CALM_KEYFRAME)
                seconds++
            }
            assertEquals("$fps fps: not stuck", 1.0, now.cap.factor, 0.0)
        }
    }

    @Test
    fun `a single big P frame is given back by the next keyframes`() {
        val cap = KeyframeCap()
        cap.onOversizeFrame(23_680, BigFrames.CEILING_BYTES)
        assertTrue(cap.factor < 0.7)
        repeat(2) { cap.onKeyframe(10_000) }
        assertEquals("two keyframes, 2 s", 1.0, cap.factor, 0.0)
    }

    private companion object {
        const val SECONDS = 3_600
        const val OPENING_SECONDS = 5
        const val OLD_CEILING = 30_000
        const val MEAN_MARGIN = 0.06
        const val MEAN_FLOOR = 0.75
        const val UNDER_70_MOST = 20.0
        const val CALM_KEYFRAME = 5_000
        const val CALM_SECONDS_MOST = 15
    }
}
