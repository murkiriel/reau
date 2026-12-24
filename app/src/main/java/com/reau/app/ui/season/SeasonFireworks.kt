package com.reau.app.ui.season

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Rockets, their bursts and the light of each one. Positions in the units of [SeasonStage]; nothing is drawn here. */
class SeasonFireworks(private val bottom: Float, private val random: Random) {
    enum class Kind { PEONY, RING, CRACKLE, WILLOW }

    /** A line of the last places of something that flies, the oldest first. */
    class Trail(private val most: Int) {
        val x = FloatArray(most)
        val y = FloatArray(most)
        var size = 0
            private set

        fun add(px: Float, py: Float) {
            if (size == most) {
                x.copyInto(x, 0, 1, most)
                y.copyInto(y, 0, 1, most)
                size--
            }
            x[size] = px
            y[size] = py
            size++
        }
    }

    @Suppress("LongParameterList") // plain numbers
    class Rocket(val x: Float, var y: Float, val top: Float, val color: Color, val size: Float, val kind: Kind, var speed: Float) {
        val trail = Trail(12)
    }

    /** How a spark flies: its [life] in seconds, the length of its [trail], its weight and how the air holds it. */
    class Flight(val life: Float, val trail: Int = 12, val weight: Float = 13f, val drag: Float = 2.1f, val width: Float = 1.15f)

    @Suppress("LongParameterList") // plain numbers
    class Spark(var x: Float, var y: Float, var vx: Float, var vy: Float, val color: Color, val flight: Flight, val kind: Kind?) {
        var age = 0f
        val trail = Trail(flight.trail)
    }

    class Light(val x: Float, val y: Float, val color: Color, val radius: Float) {
        var age = 0f

        /** From 1 at the burst to 0 at the end of [LIGHT_S]. */
        val strength: Float get() = (1f - age / LIGHT_S).coerceIn(0f, 1f).let { it * it }
    }

    val rockets = ArrayList<Rocket>()
    val sparks = ArrayList<Spark>()
    val lights = ArrayList<Light>()

    fun launch(x: Float, top: Float, color: Color, size: Float, kind: Kind) {
        rockets += Rocket(x, bottom, top, color, size, kind, random.between(46f, 60f))
    }

    fun step(dt: Float) {
        for (r in rockets) {
            r.trail.add(r.x, r.y)
            r.y -= r.speed * dt
            r.speed *= 1f - 0.5f * dt
            if (r.y <= r.top) burst(r)
        }
        rockets.removeAll { it.y <= it.top }
        val born = ArrayList<Spark>()
        for (s in sparks) {
            fly(s, dt)
            if (s.kind == Kind.CRACKLE && s.age >= s.flight.life) repeat(4) { born += crackle(s) }
        }
        sparks.removeAll { it.age >= it.flight.life }
        sparks += born
        for (l in lights) l.age += dt
        lights.removeAll { it.age >= LIGHT_S }
    }

    private fun fly(s: Spark, dt: Float) {
        s.age += dt
        s.trail.add(s.x, s.y)
        val hold = exp(-s.flight.drag * dt)
        s.vx *= hold
        s.vy = s.vy * hold + s.flight.weight * dt
        s.x += s.vx * dt
        s.y += s.vy * dt
    }

    private fun crackle(from: Spark): Spark {
        val angle = random.between(0f, TURN)
        val speed = random.between(8f, 20f)
        val color = if (random.nextBoolean()) SeasonInk.white else SeasonInk.gold
        return Spark(from.x, from.y, cos(angle) * speed, sin(angle) * speed, color, Flight(random.between(0.15f, 0.5f), 4, 10f, 3f, 0.8f), null)
    }

    private fun burst(r: Rocket) {
        when (r.kind) {
            Kind.WILLOW -> repeat(46) { i ->
                val color = if (i % 5 == 0) SeasonInk.lamp else SeasonInk.gold
                spark(r, random.between(14f, 46f), random.between(0f, TURN), color, Flight(random.between(1.9f, 2.9f), 26, 17f, 1.9f, 0.85f))
            }
            Kind.RING -> {
                repeat(30) { spark(r, 42f, it / 30f * TURN, r.color, Flight(random.between(1.1f, 1.4f))) }
                repeat(14) { spark(r, 15f, it / 14f * TURN + 0.2f, SeasonInk.ivory, Flight(random.between(0.9f, 1.2f))) }
            }
            Kind.CRACKLE -> repeat(26) {
                spark(r, random.between(26f, 42f), it / 26f * TURN + random.between(-0.1f, 0.1f), r.color, Flight(random.between(0.7f, 1.05f)))
            }
            Kind.PEONY -> {
                val heart = listOf(SeasonInk.ivory, SeasonInk.gold, SeasonInk.coral).random(random)
                repeat(42) {
                    val inner = it % 3 == 0
                    val speed = if (inner) random.between(15f, 25f) else random.between(36f, 43f)
                    spark(r, speed, it / 42f * TURN + random.between(-0.08f, 0.08f), if (inner) heart else r.color, Flight(random.between(1.1f, 1.8f)))
                }
            }
        }
        lights += Light(r.x, r.y, r.color, 46f * r.size)
    }

    private fun spark(r: Rocket, speed: Float, angle: Float, color: Color, flight: Flight) {
        sparks += Spark(r.x, r.y, cos(angle) * speed * r.size, sin(angle) * speed * r.size, color, flight, r.kind)
    }

    companion object {
        const val LIGHT_S = 0.7f
        internal const val TURN = 2f * PI.toFloat()
    }
}
