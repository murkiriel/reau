package com.reau.app.ui.season

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** One season on the bar. [step] moves it, and the two drawings go behind and in front of the name, in the units of [SeasonStage]. */
sealed interface SeasonScene {
    /** The seconds since it began. */
    val t: Float

    fun step(dt: Float)
    fun behind(scope: DrawScope)
    fun front(scope: DrawScope)

    companion object {
        /** The moment a scene that does not move shows: the hat and the presents in their places, or the year whole. */
        private const val STILL_CHRISTMAS_S = 8f
        const val STILL_NEW_YEAR_S = 3.4f

        /** At Christmas a wide bar waits for the motorcycle to be gone: before that the last present is still in the air. */
        fun stillAt(season: Season, stage: SeasonStage): Float =
            if (season == Season.CHRISTMAS) maxOf(STILL_CHRISTMAS_S, stage.whenAt(stage.right + 40f) + 1f) else STILL_NEW_YEAR_S

        /** The scene of [season], already at its still moment when it will not be [moving]. */
        @Suppress("LongParameterList") // what a scene is made of, and the chance the tests set
        fun of(season: Season, stage: SeasonStage, glyphs: SeasonGlyphs, year: Int, moving: Boolean, random: Random = Random.Default): SeasonScene {
            val scene = when (season) {
                Season.CHRISTMAS -> ChristmasScene(stage, glyphs.nameTops(), random)
                Season.NEW_YEAR -> Season.halves(year).let { (l, r) ->
                    NewYearScene(stage, SeasonYear.of(stage, glyphs.points(l), glyphs.points(r), random), glyphs.namePath(), random)
                }
            }
            if (!moving) scene.run(stillAt(season, stage))
            return scene
        }

        private fun SeasonScene.run(seconds: Float) {
            while (t < seconds) step(0.04f)
        }
    }
}

private const val STEP_S = 0.05f
private const val MOST_S = 0.2f

/** Moves the scene by the [ms] since the last frame, in short steps: after a rest it is where the clock says, with its trails whole. A long stop of the phone counts little. */
internal fun SeasonScene.goOn(ms: Long) {
    var left = (ms / 1000f).coerceIn(0f, MOST_S)
    do {
        val dt = minOf(left, STEP_S)
        step(dt)
        left -= dt
    } while (left > 0f)
}

/** Santa rides along the bar's line and throws a hat on the R and three presents: one on the E, two beside the name. They stay; each new pass only stirs them. */
class ChristmasScene(private val stage: SeasonStage, private val tops: NameTops, private val random: Random) : SeasonScene {
    override var t = 0f
        private set
    private val snow = SeasonSnow(stage, tops, random)
    private val powder = ArrayList<Powder>()

    private class Powder(var x: Float, var y: Float, val vx: Float, var vy: Float, val life: Float, val r: Float) {
        var age = 0f
    }

    private class Gift(val x: Float, val y: Float, val size: Float, val arc: Float, val paper: Color, val ribbon: Color)

    private val gifts = listOf(
        Gift(172.5f, SeasonStage.BASE - 19.4f, 0.95f, 9f, SeasonInk.green, SeasonInk.gold),
        Gift(226f, stage.bottom - 0.4f, 1.15f, 17f, SeasonInk.coral, SeasonInk.ivory),
        Gift(236.5f, stage.bottom - 0.4f, 0.9f, 17f, SeasonInk.blue, SeasonInk.gold),
    )

    private val bike: Float get() = stage.bikeAt(t % stage.pass)

    override fun step(dt: Float) {
        t += dt
        snow.step(dt, t)
        if (bike > stage.left - 10f && bike < stage.right + 30f) repeat(2) {
            powder += Powder(
                bike - 9f + random.between(-1f, 1f), stage.bottom - 1f, random.between(-18f, -4f), random.between(-14f, -3f),
                random.between(0.4f, 0.95f), random.between(0.4f, 1.15f),
            )
        }
        for (p in powder) {
            p.age += dt
            p.vy += 26f * dt
            p.x += p.vx * dt
            p.y = minOf(stage.bottom, p.y + p.vy * dt)
        }
        powder.removeAll { it.age >= it.life }
    }

    override fun behind(scope: DrawScope) = with(scope) {
        for (f in snow.flakes) drawCircle(SeasonInk.white, f.r, Offset(f.x, f.y), (0.35f + f.r * 0.45f) * (1f + f.y / 9f).coerceIn(0f, 1f))
    }

    override fun front(scope: DrawScope) = with(scope) {
        gathered()
        for (g in gifts) gift(g)
        for (p in powder) drawCircle(SeasonInk.white, p.r, Offset(p.x, p.y), 1f - p.age / p.life)
        if (bike < stage.right + 40f) at(bike, stage.bottom + 0.2f, scaleX = 0.86f) { santaRide(t) }
        hat()
    }

    private fun DrawScope.gathered() {
        val white = Path().apply {
            for (i in 0 until tops.size) {
                val h = snow.onName[i]
                if (h > 0.12f) addRect(Rect(Offset(tops.xOf(i) - 0.17f, tops.at(i) - h), Size(0.36f, h + 0.35f)))
            }
            moveTo(stage.left, stage.bottom)
            for (i in snow.onLine.indices step 2) lineTo(stage.left + i, stage.bottom - LINE_SNOW - snow.onLine[i])
            lineTo(stage.right, stage.bottom - LINE_SNOW)
            lineTo(stage.right, stage.bottom)
            close()
        }
        drawPath(white, SeasonInk.white)
    }

    private fun DrawScope.gift(g: Gift) {
        val since = t - stage.whenAt(g.x - 20f)
        val k = since / FLIGHT_S
        if (k <= 0f) return
        if (k < 1f) {
            val fromX = g.x - 29f
            val fromY = stage.bottom - 15f
            val y = fromY + (g.y - fromY) * k - sin(k * PI.toFloat()) * g.arc
            at(fromX + (g.x - fromX) * k, y, (1f - k) * -SeasonFireworks.TURN, g.size * (0.45f + 0.55f * k)) {
                present(g.paper, g.ribbon)
            }
        } else {
            val after = since - FLIGHT_S
            val hop = exp(-4f * after) * abs(sin(after * 9f)) * 3f
            val wind = gust(t, g.x)
            at(g.x, g.y - hop - abs(wind) * 2f, wind * 0.16f, g.size) { present(g.paper, g.ribbon) }
        }
    }

    private fun DrawScope.hat() {
        val since = t - stage.whenAt(SeasonStage.NAME_X - 16f)
        val k = since / FLIGHT_S
        if (k <= 0f) return
        if (k < 1f) {
            val e = 1f - (1f - k) * (1f - k)
            val fromX = SeasonStage.NAME_X - 26f
            val fromY = stage.bottom - 16f
            val size = 0.36f + 0.58f * e
            at(
                fromX + (HAT_X - fromX) * e, fromY + (HAT_Y - fromY) * e - sin(k * PI.toFloat()) * 7f, HAT_TILT - (1f - e) * SeasonFireworks.TURN, -size, size,
            ) { santaHat(0.35f * (1f - k)) }
            return
        }
        val after = since - FLIGHT_S
        val spring = exp(-4.2f * after) * sin(after * 15f)
        val wind = gust(t, SeasonStage.NAME_X + 6f)
        at(HAT_X, HAT_Y + spring * 0.6f - abs(wind) * 3.2f, HAT_TILT - wind * 0.22f, -0.94f * (1f + spring * 0.1f), 0.94f * (1f - spring * 0.15f)) {
            santaHat(sin(t * 1.7f) * 0.1f + spring * 0.5f + wind * 0.9f)
        }
    }

    /** The wind of the motorcycle at [x], from its second pass on: 0 at rest, a swing that dies in a second and a half. */
    internal fun gust(now: Float, x: Float): Float {
        val since = now - stage.whenAt(x)
        val passes = floor(since / stage.pass)
        val after = since - passes * stage.pass
        if (passes < 1f || after >= 1.6f) return 0f
        return exp(-3f * after) * sin(minOf(after * 7.5f, 2f * SeasonFireworks.TURN))
    }

    private companion object {
        const val FLIGHT_S = 0.8f

        /** The thin snow the line has from the start. */
        const val LINE_SNOW = 0.6f
        const val HAT_X = SeasonStage.NAME_X + 4.6f
        const val HAT_Y = SeasonStage.BASE - 18.5f
        const val HAT_TILT = -0.36f
    }
}

/**
 * Two bursts, one on each side of the name, become the two halves of the new year; they shine and fall. Around them golden willows come down slowly, away from the digits, and
 * fireworks of every kind fill the wait for the next year.
 */
class NewYearScene(private val stage: SeasonStage, private val year: SeasonYear, private val name: Path?, private val random: Random) : SeasonScene {
    override var t = 0f
        private set
    private val fireworks = SeasonFireworks(stage.bottom, random)
    private var round = -1

    /** When this round's two rockets burst, or null while they rise. */
    private var burstAt: Float? = null
    private var nextLoose = 0f
    private var loose = 0
    private var nextWillow = 0f
    private var willows = 0

    override fun step(dt: Float) {
        t += dt
        val into = t % ROUND_S
        if ((t / ROUND_S).toInt() > round) {
            round = (t / ROUND_S).toInt()
            burstAt = null
            fireworks.launch(stage.digitsLeft, SeasonYear.BURST_Y, SeasonInk.ivory, 0.9f, SeasonFireworks.Kind.PEONY)
            fireworks.launch(stage.digitsRight, SeasonYear.BURST_Y, SeasonInk.gold, 0.9f, SeasonFireworks.Kind.PEONY)
        }
        fireworks.step(dt)
        if (burstAt == null && fireworks.rockets.isEmpty()) burstAt = t
        if (into in WILLOWS_FROM_S..WILLOWS_TO_S && t >= nextWillow) {
            val place = stage.left + stage.width * WILLOW_PLACES[willows % WILLOW_PLACES.size] + random.between(-7f, 7f)
            fireworks.launch(place, random.between(9f, 15f), SeasonInk.gold, random.between(1f, 1.35f), SeasonFireworks.Kind.WILLOW)
            willows++
            nextWillow = t + random.between(0.55f, 0.8f)
        }
        if (into in LOOSE_FROM_S..LOOSE_TO_S && t >= nextLoose) {
            val place = stage.left + stage.width * PLACES[loose % PLACES.size] + random.between(-8f, 8f)
            fireworks.launch(place, random.between(14f, 24f), COLORS[loose % COLORS.size], random.between(0.85f, 1.1f), KINDS[loose % KINDS.size])
            loose++
            nextLoose = t + 0.3f
        }
    }

    override fun behind(scope: DrawScope) = with(scope) {
        for (l in fireworks.lights) glow(l, 0.42f)
        for (r in fireworks.rockets) trail(r.trail, 1f) { i, n -> (if (i > n - 4) SeasonInk.white else SeasonInk.gold) to i / n.toFloat() }
        for (s in fireworks.sparks) spark(s)
        val since = burstAt?.let { t - it }
        if (since != null) digits(since)
    }

    /** The dots of the year, some hundreds, handed over by colour and strength: a dozen drawings a frame instead of one for each. */
    private fun DrawScope.digits(since: Float) {
        val groups = HashMap<Pair<Color, Int>, ArrayList<Offset>>()
        for (dot in year.all()) {
            val p = year.place(dot, since) ?: continue
            val color = if (p.shine > 0.93f) SeasonInk.white else if (dot.left) SeasonInk.ivory else SeasonInk.gold
            groups.getOrPut(color to (p.alpha * SHADES).roundToInt()) { ArrayList() } += Offset(p.x, p.y)
        }
        val width = 1.24f * maxOf(0.75f, stage.digitScale)
        for ((look, points) in groups) drawPoints(points, PointMode.Points, look.first, width, StrokeCap.Round, alpha = look.second.toFloat() / SHADES)
    }

    /** The letters take the colour of each burst for a moment. */
    override fun front(scope: DrawScope) = with(scope) {
        val letters = name ?: return@with
        for (l in fireworks.lights) {
            drawPath(letters, Brush.radialGradient(listOf(l.color, l.color.copy(alpha = 0f)), Offset(l.x, l.y), 75f), 0.6f * l.strength)
        }
    }

    private fun DrawScope.glow(l: SeasonFireworks.Light, strength: Float) {
        val center = Offset(l.x, l.y)
        drawCircle(Brush.radialGradient(listOf(l.color, l.color.copy(alpha = 0f)), center, l.radius), l.radius, center, strength * l.strength)
    }

    private inline fun DrawScope.trail(trail: SeasonFireworks.Trail, width: Float, look: (Int, Int) -> Pair<Color, Float>) {
        for (i in 1 until trail.size) {
            val (color, alpha) = look(i, trail.size)
            drawLine(color, Offset(trail.x[i - 1], trail.y[i - 1]), Offset(trail.x[i], trail.y[i]), width, StrokeCap.Round, alpha = alpha)
        }
    }

    private fun DrawScope.spark(s: SeasonFireworks.Spark) {
        val n = s.trail.size
        if (n < 2) return
        val share = s.age / s.flight.life
        val alpha = ((1f - share) * 1.6f).coerceIn(0f, 1f)
        val middle = Offset(s.trail.x[n / 2], s.trail.y[n / 2])
        val head = Offset(s.x, s.y)
        drawLine(s.color, Offset(s.trail.x[0], s.trail.y[0]), middle, s.flight.width, StrokeCap.Round, alpha = alpha * 0.4f)
        drawLine(s.color, middle, head, s.flight.width, StrokeCap.Round, alpha = alpha)
        if (share < 0.4f) drawCircle(SeasonInk.white, s.flight.width * 0.55f, head, alpha)
    }

    internal val yearShown: Boolean get() = burstAt?.let { t - it > SeasonYear.GATHER_S && t - it < SeasonYear.FALL_S } == true

    internal companion object {
        const val ROUND_S = 9f
        const val SHADES = 6
        const val LOOSE_FROM_S = 5.6f
        const val LOOSE_TO_S = 7.8f
        const val WILLOWS_FROM_S = 1.2f
        const val WILLOWS_TO_S = 7.2f

        /** Behind the name and at the two ends: never behind the digits. */
        internal val WILLOW_PLACES = floatArrayOf(0.5f, 0.1f, 0.9f)
        val PLACES = floatArrayOf(0.19f, 0.5f, 0.8f, 0.36f, 0.64f)
        val COLORS = listOf(SeasonInk.gold, SeasonInk.coral, SeasonInk.blue, SeasonInk.gold, SeasonInk.green, SeasonInk.coral)
        val KINDS = listOf(
            SeasonFireworks.Kind.PEONY, SeasonFireworks.Kind.RING, SeasonFireworks.Kind.PEONY, SeasonFireworks.Kind.CRACKLE, SeasonFireworks.Kind.WILLOW,
        )
    }
}
