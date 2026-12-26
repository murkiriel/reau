package com.reau.app.card

import android.content.Context
import com.reau.app.data.SolarClock
import com.reau.app.service.DayNight
import com.reau.app.service.SunPlace
import com.reau.app.settings.SettingsStore
import com.reau.app.weather.WeatherCondition
import com.reau.app.weather.WeatherKeeper

/** The part of the day a road is drawn for, by where the sun is and not by the clock; [key] begins the picture's name. */
enum class RoadMoment(val key: Char) { DAWN('1'), MORNING('2'), MIDDAY('3'), AFTERNOON('4'), SUNSET('5'), DUSK('6'), NIGHT('7'), SMALL_HOURS('8') }

/** The sky a road is drawn with; [key] ends the picture's name. */
enum class RoadSky(val key: String) {
    CLEAR("clear"), PARTLY("partly"), MOSTLY("mostly"), CLOUDY("cloudy"), FOG("fog"), RAIN("rain"), STORM("storm"), SNOW("snow")
}

/**
 * The default wallpaper: the REau road as it is where the phone is, chosen among the pictures built in. The sun's height at the kept place ([SunPlace], rounded) says the part of the day, so long and
 * short days and both hemispheres come out right; the weather REau already has says the sky (a clear one with none that is recent); and the versions of one scene take turns, one each hour. From
 * the dusk to the dawn the moon is the one in the sky there ([RoadMoon]): its phase, and none while it is new or under the horizon. What else the air has now ([RoadAir]) is drawn on it
 * ([RoadPainter]): how much falls and the wind in it, the rainbow after a rain, the dust of bad air, the frost. With no place, or with the weather off, the road is [ORIGINAL], the one at dusk, always.
 */
@Suppress("TooManyFunctions") // one small rule for each thing the sky says
object RoadWallpaper {
    /** The road of the first versions: what the dash has with no place known or with the weather off, and the one picture that is a resource and not an asset. */
    const val ORIGINAL = "5a-clear"

    private const val FOLDER = "road"
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS
    private const val HOURS_PER_DAY = 24L

    /** How far apart the sun is looked at to tell whether it is going up. */
    private const val STEP_MS = 60_000L

    /** How often the day is looked at for the sun's highest point: it may be missed by some two degrees where the sun goes overhead, which only moves the midday by a few minutes. */
    private const val SCAN_MS = 20 * 60_000L

    /**
     * The sun is looked at every ten minutes, as often as the weather is fetched ([WeatherKeeper.REFRESH_MS]), and on the clock's own tens: the times the picture changes at, which a ride log lets one
     * see, do not give away the minute of the sunset and so the place.
     */
    private const val LOOK_MS = WeatherKeeper.REFRESH_MS

    // Degrees over the horizon: nautical twilight begins the dawn and ends the dusk, civil twilight lights the clouds, the low sun is a sunrise or a sunset up to LOW_SUN and the rim touches the
    // horizon at SET.
    private const val DAWN_FROM = -6.0
    private const val LOW_SUN = 8.0
    private const val SET = -0.8
    private const val DUSK_UNTIL = -12.0

    /**
     * Midday is a high sun: over the first height whatever the hour (the light of a tropical morning is white by nine), or over the second and at this much of the day's highest or more. The low
     * noon of a northern winter never is: its light is a morning's, then an afternoon's.
     */
    private const val HIGH_SUN = 45.0
    private const val MIDDAY_FROM = 30.0
    private const val MIDDAY_SHARE = 0.8

    /** The heights of the sun each version is right for by its light, under any sky; one that is not here is right for the whole of its part of the day. */
    private val LIGHT_AT: Map<String, ClosedFloatingPointRange<Double>> = mapOf(
        "1a" to SET..LOW_SUN, "1b" to SET..LOW_SUN, "1c" to DAWN_FROM..LOW_SUN, "1d" to DUSK_UNTIL..SET,
        "6a" to DUSK_UNTIL..-4.0, "6b" to -8.0..SET, "6c" to DUSK_UNTIL..-2.0,
    )

    /** The heights of the sun the one painted on a version stands for, where the sky lets it be seen. */
    private val SUN_AT: Map<String, ClosedFloatingPointRange<Double>> = mapOf(
        "2c" to LOW_SUN..25.0, "4b" to LOW_SUN..30.0, "5a" to SET..5.0, "5b" to 1.5..LOW_SUN, "5c" to SET..5.0,
    )

    /** The versions there are of each sky, by the part of the day (its key) and the version's letter; a letter with "=" is the clear picture, which already has that sky. */
    private val VERSIONS: Map<RoadSky, String> = mapOf(
        RoadSky.CLEAR to "1a 1c 1d 2a 2b 2c 3a 3b 3c 3d 3e 4a 4b 4c 5a 5b 5c 6a 6b 6c 7a 7b 7c 7d 8a 8b",
        RoadSky.PARTLY to "1a 1c= 1d 2a 2b= 2c 3a 3b= 3c 3d 3e 4a 4b 4c= 5a 5b 5c 6a 6b 6c 7a 7b 7c 7d 8a 8b",
        RoadSky.MOSTLY to "1a 1c 1d 2a 2b 2c 3a 3b 3c 3d 3e 4a 4b 4c 5a 5b 5c 6a 6b 6c 7c 7d 8a",
        RoadSky.CLOUDY to "1a 1c 1d 2a 2c 3a 3c 3d 3e 4a 4b 5a 5b 5c 6a 6b 6c 7a 7c 8a",
        RoadSky.FOG to "1a 1b= 1c 1d 2a 2c 3a 3d 3e 4a 4b 5a 5b 5c 6a 6b 6c 7a 7c 7d 8a 8c=",
        RoadSky.RAIN to "1a 1c 1d 2a 2c 3a 3c 3d 3e 4a 4b 5a 5b 5c 6a 6b 6c 7a 8a",
        RoadSky.STORM to "1a 1c 1d 2a 3a 3c 3d 3e 4a 5a 5b 5c 6a 6b 6c 7a 8a",
        RoadSky.SNOW to "1a 1b 1c 1d 2a 2c 3a 3d 3e 4a 4b 5a 5b 5c 6a 6b 6c 7a 7c 8a 8c",
    )

    /** The skies the moon is seen in. */
    private val MOON_SKIES = setOf(RoadSky.CLEAR, RoadSky.PARTLY, RoadSky.MOSTLY, RoadSky.FOG)

    /** The skies with nothing falling from them and no fog. */
    private val DRY_SKIES = setOf(RoadSky.CLEAR, RoadSky.PARTLY, RoadSky.MOSTLY, RoadSky.CLOUDY)

    /** The version of the heat on the asphalt, and the clear ones that have clouds painted. */
    private const val HEAT = "3c"
    private val WITH_CLOUDS = setOf("1c", "2b", "3b", "4c")

    /** The skies the sun is seen through. */
    private val SUN_SKIES = MOON_SKIES

    /** The version of the Milky Way, which a bright moon washes out. */
    private const val MILKY_WAY = "7b"

    /** Where the moon is drawn on each version that has none painted, clear of its clouds and of the name. */
    private val MOON_SPOTS: Map<String, Pair<Float, Float>> = mapOf(
        "1d" to (140f to 88f), "6a" to (140f to 88f), "6b" to (140f to 88f),
        "6c" to (392f to 112f),
        "7b" to (140f to 88f), "7c" to (140f to 88f), "7d" to (134f to 100f), "8a" to (134f to 104f), "8b" to (140f to 88f),
    )
    private const val MOON_RADIUS = 15f

    /** Where there are no clouds to keep clear of, the moon is as high as it is in the sky, by [RoadMoon.height]. */
    private val MOON_Y = floatArrayOf(132f, 116f, 100f, 84f)
    private const val FOG_STRENGTH = 0.75f

    /** The clouds, in percent of the sky: under the first no version with clouds is shown, and from each of the others on the sky is the next one. */
    private const val CLOUDLESS_UNDER = 10
    private const val PARTLY_FROM = 25
    private const val MOSTLY_FROM = 60
    private const val CLOUDY_FROM = 88

    /** The rainbow is across the sky from the sun, so it goes on the versions with no sun painted, and there is none with the sun over 42 degrees. */
    private val RAINBOW_ON = mapOf(
        RoadMoment.DAWN to "1c", RoadMoment.MORNING to "2b",
        RoadMoment.MIDDAY to "3b", RoadMoment.AFTERNOON to "4c", RoadMoment.SUNSET to "4c",
    )
    private val RAINBOW_SUN = 1.0..42.0

    /** The pictures there are for [moment] and [sky], in the order they take turns. */
    fun versions(moment: RoadMoment, sky: RoadSky): List<String> = VERSIONS.getValue(sky).split(' ').filter { it[0] == moment.key }.map {
        if (it.endsWith('=')) "${it.dropLast(1)}-${RoadSky.CLEAR.key}" else "$it-${sky.key}"
    }

    /**
     * The [versions] that go with [moon] (null: none in the sky), [air] and a sun [sunDeg] high (null: any): a full moon only where one is up, no Milky Way behind a bright one, the heat only on
     * a hot day, no painted cloud in a sky said to have none, and the light and the painted sun of that height.
     */
    fun versions(
        moment: RoadMoment, sky: RoadSky, moon: RoadMoon?, air: RoadAir = RoadAir(), sunDeg: Double? = null,
    ): List<String> = versions(moment, sky).filter { picture ->
        val version = picture.substringBefore('-')
        val lit = sunDeg == null || LIGHT_AT[version]?.contains(sunDeg) != false &&
            (sky !in SUN_SKIES || SUN_AT[version]?.contains(sunDeg) != false)
        lit && when (version) {
            // The large one is on the horizon.
            "7a" -> sky !in MOON_SKIES || moon?.full == true && moon.height <= 1
            "8c" -> sky !in MOON_SKIES || moon?.full == true
            MILKY_WAY -> moon?.bright != true
            HEAT -> sky !in DRY_SKIES || air.hot
            in WITH_CLOUDS -> sky != RoadSky.CLEAR || air.cloudPercent == null || air.cloudPercent >= CLOUDLESS_UNDER
            else -> true
        }
    }

    /** Where the moon is drawn on [picture]; null for one with its own painted, or with a sky that hides it. */
    fun moonSpot(picture: String, moon: RoadMoon): MoonSpot? {
        val sky = RoadSky.entries.first { picture.endsWith("-${it.key}") }
        val (x, y) = MOON_SPOTS[picture.substringBefore('-')]?.takeIf { sky in MOON_SKIES } ?: return null
        val open = sky == RoadSky.CLEAR || sky == RoadSky.FOG
        return MoonSpot(x, if (open) MOON_Y[moon.height] else y, MOON_RADIUS, if (sky == RoadSky.FOG) FOG_STRENGTH else 1f)
    }

    /** The part of the day at [place]: the sun's height, whether it is going up, and how high it gets around [epochMs]. */
    fun moment(place: DayNight.Place, epochMs: Long): RoadMoment {
        fun height(at: Long) = SolarClock.elevationDeg(place.lat, place.lng, at)
        val now = height(epochMs)
        val rising = height(epochMs + STEP_MS) > now
        return when {
            rising && now < DUSK_UNTIL -> RoadMoment.SMALL_HOURS
            rising && now < LOW_SUN -> RoadMoment.DAWN
            now < DUSK_UNTIL -> RoadMoment.NIGHT
            now < SET -> RoadMoment.DUSK
            now < LOW_SUN -> RoadMoment.SUNSET
            now >= HIGH_SUN -> RoadMoment.MIDDAY
            now >= MIDDAY_FROM && now >= MIDDAY_SHARE * (epochMs - DAY_MS / 2..epochMs + DAY_MS / 2 step SCAN_MS).maxOf(::height) -> RoadMoment.MIDDAY
            rising -> RoadMoment.MORNING
            else -> RoadMoment.AFTERNOON
        }
    }

    /** The sky of [air]: what falls and the fog by the condition, a dry one by how much of it the clouds cover; clear with nothing known. */
    @Suppress("CyclomaticComplexMethod") // one branch per condition
    fun sky(air: RoadAir): RoadSky = when (air.condition) {
        WeatherCondition.FOG -> RoadSky.FOG
        WeatherCondition.DRIZZLE, WeatherCondition.RAIN -> RoadSky.RAIN
        WeatherCondition.THUNDERSTORM -> RoadSky.STORM
        WeatherCondition.SNOW -> RoadSky.SNOW
        null, WeatherCondition.UNKNOWN, WeatherCondition.CLEAR -> air.cloudPercent?.let(::skyOfClouds) ?: RoadSky.CLEAR
        WeatherCondition.PARTLY_CLOUDY -> air.cloudPercent?.let(::skyOfClouds) ?: RoadSky.PARTLY
        WeatherCondition.CLOUDY -> air.cloudPercent?.let(::skyOfClouds) ?: RoadSky.CLOUDY
    }

    private fun skyOfClouds(percent: Int): RoadSky = when {
        percent < PARTLY_FROM -> RoadSky.CLEAR
        percent < MOSTLY_FROM -> RoadSky.PARTLY
        percent < CLOUDY_FROM -> RoadSky.MOSTLY
        else -> RoadSky.CLOUDY
    }

    /**
     * The road for [epochMs]: [ORIGINAL] with no [place], whatever the weather. The versions change with the hour of the phone's clock ([utcOffsetMs]), and the day moves them by one, so that a part of
     * the day shorter than an hour does not always get the same one.
     */
    fun pick(place: DayNight.Place?, air: RoadAir, epochMs: Long, utcOffsetMs: Long): RoadLook {
        if (place == null) return RoadLook(ORIGINAL)
        val look = epochMs - Math.floorMod(epochMs, LOOK_MS)
        val moment = moment(place, look)
        val sky = sky(air)
        val moon = RoadMoon.over(place, look)
        val sunDeg = SolarClock.elevationDeg(place.lat, place.lng, look)
        val rainbow = rainbowOn(moment, sky, air, sunDeg)
        val versions = rainbow?.let(::listOf) ?: versions(moment, sky, moon, air, sunDeg)
        val hours = Math.floorDiv(epochMs + utcOffsetMs, HOUR_MS)
        val picture = versions[Math.floorMod(hours + Math.floorDiv(hours, HOURS_PER_DAY), versions.size)]
        val dry = sky in DRY_SKIES
        return RoadLook(
            picture, moon = moon?.takeIf { moonSpot(picture, it) != null }, fall = fall(sky, air), haze = if (dry) air.haze else 0, rainbow = rainbow != null,
            frost = air.freezing && (dry || sky == RoadSky.FOG),
        )
    }

    private fun fall(sky: RoadSky, air: RoadAir): RoadFall? = when (sky) {
        RoadSky.RAIN -> RoadFall(snow = false, storm = false, air.amount, air.wind)
        // The rain of a storm that is only near still looks like a storm's.
        RoadSky.STORM -> RoadFall(snow = false, storm = true, maxOf(air.amount, FallAmount.STEADY), air.wind)
        RoadSky.SNOW -> RoadFall(snow = true, storm = false, air.amount, air.wind)
        else -> null
    }

    private fun rainbowOn(moment: RoadMoment, sky: RoadSky, air: RoadAir, sunDeg: Double): String? {
        val open = sky in DRY_SKIES && sky != RoadSky.CLOUDY
        if (!air.rainJustPassed || !open || sunDeg !in RAINBOW_SUN) return null
        return RAINBOW_ON[moment]?.let { "$it-${if (sky == RoadSky.MOSTLY) sky.key else RoadSky.CLEAR.key}" }
    }

    /** The road for this moment, by the rider's settings: [ORIGINAL] with "Clima no painel" off, and the place only with "Usar a localização" (and the permission). */
    fun now(context: Context, nowMs: Long = System.currentTimeMillis()): RoadLook {
        val settings = SettingsStore.open(context).load()
        if (!settings.weatherWanted) return RoadLook(ORIGINAL)
        WeatherKeeper.attach(context)
        val offsetMs = java.util.TimeZone.getDefault().getOffset(nowMs).toLong()
        return pick(SunPlace.saved(context, settings.useLocation), RoadAir.of(WeatherKeeper.snapshot.value, nowMs), nowMs, offsetMs)
    }

    /** Where the picture [name] is among the assets; null for [ORIGINAL], which is the resource. */
    fun asset(name: String): String? = if (name == ORIGINAL) null else "$FOLDER/$name.webp"
}
