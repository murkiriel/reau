package com.reau.app.ui.season

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

internal fun Random.between(from: Float, to: Float): Float = from + nextFloat() * (to - from)

/** The top of the name's letters: [y] for each quarter of a unit from [X0] on, or [NONE] where there is no letter. */
class NameTops(private val y: FloatArray) {
    val size: Int get() = y.size
    fun at(index: Int): Float = if (index in y.indices) y[index] else NONE
    fun indexOf(x: Float): Int = ((x - X0) * STEPS).roundToInt()
    fun xOf(index: Int): Float = X0 + index / STEPS

    companion object {
        const val X0 = 130f
        const val STEPS = 4f
        const val NONE = -1f
    }
}

/** Snow that falls over the bar and gathers on the letters and on the bar's line. Positions in the units of [SeasonStage]. */
class SeasonSnow(private val stage: SeasonStage, private val tops: NameTops, private val random: Random, count: Int = 24) {
    class Flake(var x: Float, var y: Float, val r: Float, val speed: Float, val phase: Float, val sway: Float)

    val flakes = Array(count) { flake(anywhere = true) }

    /** How high the snow is on each step of the letters, and on each unit of the line. */
    val onName = FloatArray(tops.size)
    val onLine = FloatArray(stage.width.toInt() + 1)

    private fun flake(anywhere: Boolean) = Flake(
        random.between(stage.left, stage.right), if (anywhere) random.between(-5f, stage.bottom) else random.between(-9f, -2f),
        random.between(0.45f, 1.25f), random.between(5f, 11f), random.between(0f, 2f * PI.toFloat()), random.between(0.6f, 1.4f),
    )

    fun step(dt: Float, t: Float) {
        for (i in flakes.indices) {
            val f = flakes[i]
            f.y += f.speed * dt
            f.x += sin(t * f.sway + f.phase) * 3.4f * dt + 1.4f * dt
            if (landsOnName(f) || landsOnLine(f)) flakes[i] = flake(anywhere = false)
        }
    }

    /** Only the larger flakes stay on the letters: the small ones pass in front. */
    private fun landsOnName(f: Flake): Boolean {
        val i = tops.indexOf(f.x)
        val top = tops.at(i)
        val staysThere = top != NameTops.NONE && f.r > 0.6f
        if (!staysThere || f.y <= top - onName[i] || f.y >= top + 2f) return false
        for (j in i - 9..i + 9) {
            if (tops.at(j) == NameTops.NONE || abs(tops.at(j) - top) >= 1.6f) continue
            onName[j] = minOf(MAX_ON_NAME, onName[j] + f.r * 0.26f * (1f - abs(j - i) / 10f))
        }
        return true
    }

    private fun landsOnLine(f: Flake): Boolean {
        val i = (f.x - stage.left).roundToInt()
        if (f.y <= stage.bottom - onLine[i.coerceIn(onLine.indices)]) return false
        for (j in maxOf(0, i - 6)..minOf(onLine.lastIndex, i + 6)) {
            onLine[j] = minOf(MAX_ON_LINE, onLine[j] + f.r * 0.2f * (1f - abs(j - i) / 7f))
        }
        return true
    }

    companion object {
        const val MAX_ON_NAME = 1.9f
        const val MAX_ON_LINE = 3.2f
    }
}
