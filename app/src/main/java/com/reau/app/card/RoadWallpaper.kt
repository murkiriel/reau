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
enum class RoadSky(val key: String) { CLEAR("clear"), PARTLY("partly"), CLOUDY("cloudy"), FOG("fog"), RAIN("rain"), STORM("storm"), SNOW("snow") }

/**
 * The default wallpaper: the REau road as it is where the phone is, chosen among the pictures built in. The sun's height at the kept place ([SunPlace], rounded) says the part of the day, so long and
 * short days and both hemispheres come out right; the weather REau already has says the sky (a clear one with none that is recent); and the versions of one scene take turns, one each hour. With
 * no place, or with the weather off, the road is [ORIGINAL], the one at dusk, always.
 */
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

    // Degrees over the horizon: civil twilight begins the dawn, the low sun is a sunrise or a sunset up to LOW_SUN, the rim touches the horizon at SET, and nautical twilight ends the dusk.
    private const val DAWN_FROM = -6.0
    private const val LOW_SUN = 8.0
    private const val SET = -0.8
    private const val DUSK_UNTIL = -12.0

    /** Midday is the sun at this much of the day's highest or more. */
    private const val MIDDAY_SHARE = 0.8

    /** The versions there are of each sky, by the part of the day (its key) and the version's letter; a letter with "=" is the clear picture, which already has that sky. */
    private val VERSIONS: Map<RoadSky, String> = mapOf(
        RoadSky.CLEAR to "1a 1b 1c 2a 2b 2c 3a 3b 3c 4a 4b 4c 5a 5b 5c 6a 6b 6c 7a 7b 7c 8a 8b 8c",
        RoadSky.PARTLY to "1a 1c= 2a 2b= 2c 3a 3b= 3c 4a 4b 4c= 5a 5b 5c 6a 6b 6c 7a 7b 7c 8a 8b",
        RoadSky.CLOUDY to "1a 1c 2a 2c 3a 3c 4a 4b 5a 5b 5c 6a 6b 6c 7a 7c 8a",
        RoadSky.FOG to "1a 1b= 1c 2a 2c 3a 4a 4b 5a 5b 5c 6a 6b 6c 7a 7c 8a 8c=",
        RoadSky.RAIN to "1a 1c 2a 2c 3a 3c 4a 4b 5a 5b 5c 6a 6b 6c 7a 8a",
        RoadSky.STORM to "1a 1c 2a 3a 3c 4a 5a 5b 5c 6a 6b 6c 7a 8a",
        RoadSky.SNOW to "1a 1b 1c 2a 2c 3a 4a 4b 5a 5b 5c 6a 6b 6c 7a 7c 8a 8c",
    )

    /** The pictures there are for [moment] and [sky], in the order they take turns. */
    fun versions(moment: RoadMoment, sky: RoadSky): List<String> = VERSIONS.getValue(sky).split(' ').filter { it[0] == moment.key }.map {
        if (it.endsWith('=')) "${it.dropLast(1)}-${RoadSky.CLEAR.key}" else "$it-${sky.key}"
    }

    /** The part of the day at [place]: the sun's height, whether it is going up, and how high it gets around [epochMs]. */
    fun moment(place: DayNight.Place, epochMs: Long): RoadMoment {
        fun height(at: Long) = SolarClock.elevationDeg(place.lat, place.lng, at)
        val now = height(epochMs)
        val rising = height(epochMs + STEP_MS) > now
        return when {
            rising && now < DAWN_FROM -> RoadMoment.SMALL_HOURS
            rising && now < LOW_SUN -> RoadMoment.DAWN
            now < DUSK_UNTIL -> RoadMoment.NIGHT
            now < SET -> RoadMoment.DUSK
            now < LOW_SUN -> RoadMoment.SUNSET
            now >= MIDDAY_SHARE * (epochMs - DAY_MS / 2..epochMs + DAY_MS / 2 step SCAN_MS).maxOf(::height) -> RoadMoment.MIDDAY
            rising -> RoadMoment.MORNING
            else -> RoadMoment.AFTERNOON
        }
    }

    /** The sky of [condition]; clear with no weather, or with one REau does not know. */
    fun sky(condition: WeatherCondition?): RoadSky = when (condition) {
        null, WeatherCondition.UNKNOWN, WeatherCondition.CLEAR -> RoadSky.CLEAR
        WeatherCondition.PARTLY_CLOUDY -> RoadSky.PARTLY
        WeatherCondition.CLOUDY -> RoadSky.CLOUDY
        WeatherCondition.FOG -> RoadSky.FOG
        WeatherCondition.DRIZZLE, WeatherCondition.RAIN -> RoadSky.RAIN
        WeatherCondition.THUNDERSTORM -> RoadSky.STORM
        WeatherCondition.SNOW -> RoadSky.SNOW
    }

    /**
     * The picture for [epochMs]: [ORIGINAL] with no [place], whatever the weather. The versions change with the hour of the phone's clock ([utcOffsetMs]), and the day moves them by one, so that a part of
     * the day shorter than an hour does not always get the same one.
     */
    fun pick(place: DayNight.Place?, condition: WeatherCondition?, epochMs: Long, utcOffsetMs: Long): String {
        if (place == null) return ORIGINAL
        val versions = versions(moment(place, epochMs - Math.floorMod(epochMs, LOOK_MS)), sky(condition))
        val hours = Math.floorDiv(epochMs + utcOffsetMs, HOUR_MS)
        return versions[Math.floorMod(hours + Math.floorDiv(hours, HOURS_PER_DAY), versions.size)]
    }

    /** The picture for this moment, by the rider's settings: [ORIGINAL] with both switches of the weather off, and the place only with "Usar a localização" (and the permission). */
    fun now(context: Context, nowMs: Long = System.currentTimeMillis()): String {
        val settings = SettingsStore.open(context).load()
        if (!settings.weatherWanted) return ORIGINAL
        WeatherKeeper.attach(context)
        val condition = WeatherKeeper.snapshot.value?.condition(nowMs)
        return pick(SunPlace.saved(context, settings.useLocation), condition, nowMs, java.util.TimeZone.getDefault().getOffset(nowMs).toLong())
    }

    /** Where the picture [name] is among the assets; null for [ORIGINAL], which is the resource. */
    fun asset(name: String): String? = if (name == ORIGINAL) null else "$FOLDER/$name.webp"
}
