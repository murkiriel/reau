package com.reau.app.ui.season

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** The sparks of the two bursts that become the year: they fly out, gather into the digits, shine, and at the end fall. */
class SeasonYear(private val dots: List<Dot>) {
    /** One spark: where it bursts ([x], [y]), how far it is thrown ([outX], [outY]) and its place in the digit ([toX], [toY]). */
    @Suppress("LongParameterList") // plain numbers, set once
    class Dot(
        val x: Float, val y: Float, val outX: Float, val outY: Float, val toX: Float, val toY: Float,
        val left: Boolean, val phase: Float, val wait: Float, val vx: Float, val vy: Float,
    )

    class Place(val x: Float, val y: Float, val alpha: Float, val shine: Float)

    /** Where [dot] is [t] seconds after the bursts; null once it has fallen. */
    fun place(dot: Dot, t: Float): Place? {
        val shine = sin(t * 5f + dot.phase)
        if (t < GATHER_S) return gathering(dot, t / GATHER_S, shine)
        val falling = maxOf(0f, t - FALL_S - dot.wait)
        val alpha = (1f - falling * 0.9f).coerceIn(0f, 1f)
        val y = dot.toY + dot.vy * falling + 22f * falling * falling
        return if (alpha > 0f) Place(dot.toX + dot.vx * falling, y, alpha * (0.78f + 0.22f * shine), shine) else null
    }

    private fun gathering(dot: Dot, share: Float, shine: Float): Place {
        val e = ease(share)
        val out = (1f - (1f - (share * 1.7f).coerceIn(0f, 1f)).pow(3)) * (1f - e)
        val x = dot.x + (dot.outX - dot.x) * out + (dot.toX - dot.x) * e
        val y = dot.y + (dot.outY - dot.y) * out + (dot.toY - dot.y) * e
        return Place(x, y, 0.78f + 0.22f * shine, shine)
    }

    fun all(): List<Dot> = dots

    companion object {
        const val GATHER_S = 1.1f
        const val FALL_S = 5.4f

        private fun ease(x: Float): Float = if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f

        /** [left] and [right]: the points of each half, from its own middle and from the name's baseline ([SeasonGlyphs.points]). */
        fun of(stage: SeasonStage, left: List<Pair<Float, Float>>, right: List<Pair<Float, Float>>, random: Random): SeasonYear {
            fun half(points: List<Pair<Float, Float>>, middle: Float, isLeft: Boolean) = points.map { (px, py) ->
                val angle = random.between(0f, 2f * PI.toFloat())
                val far = random.between(4f, 26f)
                Dot(
                    middle, BURST_Y, middle + cos(angle) * far, BURST_Y + sin(angle) * far, middle + px * stage.digitScale,
                    SeasonStage.BASE - 1f + py * stage.digitScale, isLeft, random.between(0f, 2f * PI.toFloat()), random.between(0f, 0.9f),
                    random.between(-5f, 5f), random.between(-6f, 2f),
                )
            }
            return SeasonYear(half(left, stage.digitsLeft, true) + half(right, stage.digitsRight, false))
        }

        const val BURST_Y = 24f
    }
}
