@file:Suppress("TooManyFunctions") // one small function per case; splitting them would only scatter the same thing
package com.reau.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.reau.app.ui.components.WeatherGlyphLayer
import com.reau.app.ui.components.weatherGlyphColor
import com.reau.app.ui.theme.LocalREauStatus
import com.reau.app.weather.RainAmount
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.dash.DashReadings
import com.reau.app.service.SunPlace
import com.reau.app.settings.SettingsStore
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.SwitchRow
import com.reau.app.ui.components.ValueRow
import com.reau.app.ui.components.WeatherGlyph
import com.reau.app.ui.theme.REauMono
import com.reau.app.weather.AirQuality
import com.reau.app.weather.AirQualitySeverity
import com.reau.app.weather.CurrentWeather
import com.reau.app.weather.DailyWeather
import com.reau.app.weather.HourlyWeather
import com.reau.app.weather.MoonPhase
import com.reau.app.weather.MoonPhaseCalculator
import com.reau.app.weather.UvSeverity
import com.reau.app.weather.WeatherCondition
import com.reau.app.weather.WeatherKeeper
import com.reau.app.weather.WeatherNight
import com.reau.app.weather.WeatherUnits
import com.reau.app.weather.WeatherWanting
import com.reau.app.weather.windPointIndex
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle

/**
 * The weather on a screen of its own (not loose on the main screen), from a shortcut of the main screen: the switch
 * "Clima no painel", and, with it on: now, the next 8 hours and the next 8 days (one under another, with the coloured
 * icons), the 14-day chart, the wind, the UV index, the air quality, and the sun and the moon. Off, nothing of it
 * shows, and nothing is fetched or kept unless the info ring (on by default since 21/11/2026) needs it.
 *
 * [enabled] is the switch as the settings say it; [onToggle] saves it; [onBack] leaves the screen. The keeper fetches when the
 * screen is shown with the switch on (and when REau is opened, and while the projection runs). In the pod mode ([pod], [PodLook.podSide]) the screen is a reading of the phone's own: the
 * switch "Clima no painel" and the line of what was sent to the dash are not there (the pod gets no weather: D5 of 11/12/2026) and what the forecast shows does not wait for the switch.
 */
@Composable
fun WeatherScreen(enabled: Boolean, onToggle: (Boolean) -> Unit, pod: Boolean = false, onBack: () -> Unit) {
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.tile_weather), onBack, titleTag = "weather_title")
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(start = ForecastLayout.SCREEN_PADDING.dp, end = ForecastLayout.SCREEN_PADDING.dp, top = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                WeatherContent(enabled, onToggle, pod)
            }
        }
    }
}

@Composable
private fun WeatherContent(enabled: Boolean, onToggle: (Boolean) -> Unit, pod: Boolean) {
    val context = LocalContext.current
    val kept by WeatherKeeper.snapshot.collectAsStateWithLifecycle()
    val why by WeatherKeeper.why.collectAsStateWithLifecycle()
    // The units the dash itself says it uses (03 03: Celsius or Fahrenheit; 03 04: kilometres or miles).
    val dashSettings by DashReadings.settings.collectAsStateWithLifecycle()
    val u = WeatherUnits.of(dashSettings)
    // Showing the screen, or switching the weather on, looks at once (the keeper waits between fetches by itself).
    // In the pod mode there is no switch to wait for: the reading is always on (the keeper fetches while this screen is shown, see the effect below).
    val reading = WeatherLook.reading(enabled, pod)
    // The pod mode has no switch to want the weather: while its screen is shown the keeper fetches anyway (the dash mode never asks this).
    androidx.compose.runtime.DisposableEffect(pod) {
        if (pod) WeatherWanting.shown(true)
        onDispose { if (pod) WeatherWanting.shown(false) }
    }
    LaunchedEffect(reading) {
        if (reading) runCatching { WeatherKeeper.refreshIfStale(context) }
    }
    val place = if (reading) SunPlace.saved(context, SettingsStore.open(context).load().useLocation) else null
    SettingsGroup(null, null, buildList<@Composable () -> Unit> {
        if (WeatherLook.switchShown(pod)) add { WeatherSwitch(enabled, onToggle) }
        if (reading) {
            val state = stateText(place != null, why, kept?.fetchedAtMs)
            add { ValueRow(stringResource(R.string.weather_state_title), state, "weather_state", mono = false) }
            if (WeatherLook.sentShown(pod)) add { SentRow(u, WeatherKeeper.forDash()) }
        }
    }, tag = "group_weather")
    val snapshot = kept
    val now = snapshot?.forecast?.current
    if (reading && snapshot != null && now != null) {
        // The moon of the night lines: the sunrise and the sunset of the forecast, or the sun at the saved place ([WeatherNight]).
        val offset = snapshot.forecast.utcOffsetSeconds
        val nowAtNight = WeatherNight.isNight(WeatherNight.placeNow(offset), snapshot.forecast.daily, place, offset)
        NowGroup(now, u, nowAtNight)
        HoursGroup(snapshot.forecast.hourly, u) { WeatherNight.isNight(it, snapshot.forecast.daily, place, offset) }
        DaysGroup(snapshot.forecast.daily, u)
        ChartGroup(snapshot.forecast.daily, u)
        WindGroup(now, u)
        UvGroup(snapshot.forecast.daily.firstOrNull()?.uvIndexMax)
        snapshot.air?.let { AirGroup(it) }
        SunMoonGroup(snapshot.forecast.daily.firstOrNull())
        OpenMeteoCredit()
    }
}

/** The switch "Clima no painel" (the dash's): saved first, so an answer still on its way sees it off and keeps nothing; then what was kept goes. */
@Composable
private fun WeatherSwitch(enabled: Boolean, onToggle: (Boolean) -> Unit) {
    val context = LocalContext.current
    SwitchRow(
        stringResource(R.string.weather_title), enabled,
        {
            onToggle(it)
            // The info ring (its own switch, on the Android Auto screen) keeps using the weather kept.
            if (!it && !SettingsStore.open(context).load().infoRing) WeatherKeeper.clear(context)
        },
        "dash_weather", sub = stringResource(R.string.weather_sub),
        info = Info(stringResource(R.string.weather_title), stringResource(R.string.weather_info)),
    )
}

/** The line of what was sent to the dash (the dash's). */
@Composable
private fun SentRow(u: WeatherUnits, sent: com.reau.app.dash.protocol.DashCommands.Weather?) {
    ValueRow(
        stringResource(R.string.weather_sent_title),
        if (sent == null) stringResource(R.string.weather_sent_none) else stringResource(R.string.weather_sent, u.sentTemp(sent.tempC), iconName(sent.icon)),
        "weather_sent", mono = false,
    )
}

/** The line "Situação": why there is no forecast yet, or when the last one was fetched. */
@Composable
private fun stateText(hasPlace: Boolean, why: WeatherKeeper.Why?, fetchedAtMs: Long?): String = when {
    !hasPlace -> stringResource(R.string.weather_state_no_place)
    why == WeatherKeeper.Why.NO_NETWORK -> stringResource(R.string.weather_state_no_network)
    why == WeatherKeeper.Why.FAILED -> stringResource(R.string.weather_state_failed)
    fetchedAtMs == null -> stringResource(R.string.weather_state_waiting)
    else -> stringResource(R.string.weather_state_ok, dayAndTime(fetchedAtMs, displayLocale()))
}

/** CC BY 4.0 asks for the credit where the data shows (REau opens no browser, so the address is written out). */
@Composable
private fun OpenMeteoCredit() {
    Text(
        stringResource(R.string.weather_credit), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().testTag("weather_credit"),
    )
}

private const val DAYS_SHOWN = 8
private const val HOURS_SHOWN = 8

@Composable
private fun iconName(icon: Int): String = stringResource(
    when (icon) {
        1 -> R.string.weather_icon_cloudy
        2 -> R.string.weather_icon_thunder
        3 -> R.string.weather_icon_rain
        4 -> R.string.weather_icon_snow
        5 -> R.string.weather_icon_sun
        else -> R.string.weather_icon_none
    },
)

/**
 * The name of a WMO code's condition, in the language of the screens. With [night] the sky that shows the moon says so ("Céu limpo, noite"):
 * that is the icon's description; the written name beside it stays "Céu limpo".
 */
@Composable
internal fun conditionName(code: Int?, night: Boolean = false): String = stringResource(
    when (WeatherCondition.forCode(code)) {
        WeatherCondition.CLEAR -> if (night) R.string.weather_condition_clear_night else R.string.weather_condition_clear
        WeatherCondition.PARTLY_CLOUDY -> if (night) R.string.weather_condition_partly_cloudy_night else R.string.weather_condition_partly_cloudy
        WeatherCondition.CLOUDY -> R.string.weather_condition_cloudy
        WeatherCondition.FOG -> R.string.weather_condition_fog
        WeatherCondition.DRIZZLE -> R.string.weather_condition_drizzle
        WeatherCondition.RAIN -> R.string.weather_condition_rain
        WeatherCondition.SNOW -> R.string.weather_condition_snow
        WeatherCondition.THUNDERSTORM -> R.string.weather_condition_thunderstorm
        WeatherCondition.UNKNOWN -> R.string.weather_condition_unknown
    },
)

/** The header: the icon, the big temperature, the condition and the feel, then the rest of the current reading. (When it was read is in "Situação" above.) */
@Composable
private fun NowGroup(now: CurrentWeather, u: WeatherUnits, night: Boolean) {
    val locale = displayLocale()
    val none = stringResource(R.string.bike_not_said)
    val condition = WeatherCondition.forCode(now.weatherCode)
    val name = conditionName(now.weatherCode)
    SettingsGroup(null, stringResource(R.string.weather_now), listOf(
        {
            Row(
                Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) {}.testTag("weather_now"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                WeatherGlyph(condition, conditionName(now.weatherCode, night), 48.dp, night = night)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        u.temp(now.temperatureC),
                        style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    now.apparentTemperatureC?.let {
                        Text(
                            stringResource(R.string.weather_feels, u.temp(it)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        { ValueRow(stringResource(R.string.weather_humidity), now.relativeHumidityPercent?.let { "$it %" } ?: none, "weather_humidity", mono = false) },
        { ValueRow(stringResource(R.string.weather_pressure), now.pressureHpa?.let { "${it.toInt()} hPa" } ?: none, "weather_pressure", mono = false) },
        { ValueRow(stringResource(R.string.weather_clouds), now.cloudCoverPercent?.let { "$it %" } ?: none, "weather_clouds", mono = false) },
        {
            ValueRow(
                stringResource(R.string.weather_rain_now), now.precipitationMm?.let { String.format(locale, "%.1f mm", it) } ?: none,
                "weather_rain_now", mono = false,
            )
        },
    ), tag = "group_weather_now")
}

/**
 * One line of the hours or the days, with what it says: the name ([label]), the weather [code], the chance of [rain], the temperature(s), the rain in mm,
 * and whether the line is at [night] (its icon is the moon's; the days never are).
 */
@Suppress("LongParameterList") // one value for each thing a line shows
private class ForecastEntry(
    val label: String, val code: Int?, val rain: Int?, val first: String, val second: String?, val tag: String, val rainMm: Double?,
    val night: Boolean = false,
)

/**
 * One line of the hours and of the days (the columns and their widths: [ForecastLayout]): the label at the left, then, with rain in the
 * forecast ([ForecastEntry.rainMm] at least [RainAmount.MIN_MM]), the pill with the amount just before the icon, the icon, the chance of rain and the
 * temperature(s). A line with no rain has no pill, and its icon is in the same place. The screen reader says the line with the amount in
 * words ("2,4 milímetros de chuva"), from the pill. With [twoLines] (the group's lines do not fit one, at a big system font) the name is on top and the rest under
 * it, flush right, the pill still just before the icon; nothing is cut or hidden.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ForecastLine(entry: ForecastEntry, twoLines: Boolean) {
    val pill = RainAmount.pill(entry.rainMm, displayLocale())
    val hasSecond = entry.second != null
    val modifier = Modifier.fillMaxWidth().padding(horizontal = ForecastLayout.LINE_PADDING.dp, vertical = 12.dp)
        .semantics(mergeDescendants = true) {}.testTag(entry.tag)
    if (twoLines) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(ForecastLayout.TWO_LINES_GAP.dp)) {
            ForecastLabel(entry.label, Modifier)
            FlowRow(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ForecastLayout.TWO_LINES_BETWEEN.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(ForecastLayout.TWO_LINES_GAP.dp), itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                for (group in ForecastLayout.underLabel(pill != null, hasSecond)) Row(verticalAlignment = Alignment.CenterVertically) {
                    for (column in group) ForecastCell(column, entry, pill)
                }
            }
        }
    } else {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            for (column in ForecastLayout.columns(pill != null, hasSecond)) {
                if (column == ForecastLayout.Column.LABEL) {
                    ForecastLabel(entry.label, Modifier.weight(1f).padding(end = ForecastLayout.LABEL_GAP.dp))
                } else {
                    ForecastCell(column, entry, pill)
                }
            }
        }
    }
}

/** The hour or the day's name of a line. */
@Composable
private fun ForecastLabel(label: String, modifier: Modifier) {
    Text(
        label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier,
    )
}

/** One column of a line but the name (a column with nothing to show, a dry line's pill or a missing second temperature, draws nothing). */
@Composable
private fun ForecastCell(column: ForecastLayout.Column, entry: ForecastEntry, pill: RainAmount.Pill?) {
    when (column) {
        ForecastLayout.Column.LABEL -> Unit
        ForecastLayout.Column.PILL -> if (pill != null) {
            RainPill(pill, "${entry.tag}_rain")
            Spacer(Modifier.width(ForecastLayout.PILL_TO_ICON.dp))
        }
        ForecastLayout.Column.ICON -> {
            WeatherGlyph(WeatherCondition.forCode(entry.code), conditionName(entry.code, entry.night), ForecastLayout.ICON.dp, night = entry.night)
            Spacer(Modifier.width(ForecastLayout.ICON_TO_CHANCE.dp))
        }
        ForecastLayout.Column.CHANCE -> Text(
            entry.rain?.let { stringResource(R.string.weather_rain_chance, it) } ?: "",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, softWrap = false, modifier = Modifier.widthIn(min = ForecastLayout.CHANCE_MIN.dp),
        )
        ForecastLayout.Column.FIRST -> Text(
            entry.first,
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End, maxLines = 1, softWrap = false,
            modifier = Modifier.padding(start = ForecastLayout.FIRST_GAP.dp).widthIn(min = ForecastLayout.TEMP_MIN.dp),
        )
        ForecastLayout.Column.SECOND -> if (entry.second != null) Text(
            entry.second,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End, maxLines = 1, softWrap = false,
            modifier = Modifier.padding(start = ForecastLayout.SECOND_GAP.dp).widthIn(min = ForecastLayout.TEMP_MIN.dp),
        )
    }
}

/** A group of the hours or the days: its lines are one line each, or two each when the widest does not fit one ([forecastTwoLines], measured). */
@Composable
private fun ForecastGroup(title: String, entries: List<ForecastEntry>, tag: String) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val locale = displayLocale()
        val texts = entries.map { e ->
            ForecastTexts(
                e.label, RainAmount.pill(e.rainMm, locale)?.written, e.rain?.let { stringResource(R.string.weather_rain_chance, it) } ?: "", e.first, e.second,
            )
        }
        val twoLines = forecastTwoLines(texts, maxWidth.value)
        SettingsGroup(null, title, entries.map { e -> val row: @Composable () -> Unit = { ForecastLine(e, twoLines) }; row }, tag = tag)
    }
}

/**
 * The rain of a line as a pill: the amount ("2,4 mm") in small blue text, on a faint blue fill with a thin border of the rain blue of
 * the icons, fully rounded (the colours are the theme's: [com.reau.app.ui.theme.REauStatusColors.rainText] and `rainChip`). Never
 * breaks onto a second line. A screen reader says the amount in words ("2,4 milímetros de chuva") instead of the written one.
 */
@Composable
private fun RainPill(pill: RainAmount.Pill, tag: String) {
    val described = stringResource(R.string.weather_rain_amount_cd, pill.number)
    val status = LocalREauStatus.current
    Box(
        // The tag before the clearing: a tag after clearAndSetSemantics is cleared with the rest, and the tests no longer find the pill.
        Modifier.testTag(tag).clearAndSetSemantics { contentDescription = described }
            .background(status.rainChip, CircleShape).border(ForecastLayout.PILL_BORDER.dp, Color(weatherGlyphColor(WeatherGlyphLayer.RAIN)), CircleShape)
            .padding(horizontal = ForecastLayout.PILL_PADDING.dp, vertical = 2.dp),
    ) {
        Text(pill.written, style = MaterialTheme.typography.labelSmall, color = status.rainText, maxLines = 1, softWrap = false)
    }
}

/** The next [HOURS_SHOWN] hours from this one on, one under another (the times are the place's own); [atNight] says whether an hour is at night. */
@Composable
private fun HoursGroup(hourly: List<HourlyWeather>, u: WeatherUnits, atNight: (String) -> Boolean) {
    val from = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
    val hours = hourly.filter { runCatching { !LocalDateTime.parse(it.timeIso).isBefore(from) }.getOrDefault(false) }.take(HOURS_SHOWN)
    if (hours.isEmpty()) return
    ForecastGroup(
        stringResource(R.string.weather_hours),
        hours.mapIndexed { i, h ->
            ForecastEntry(
                h.timeIso.substringAfter('T').take(5), h.weatherCode, h.precipitationProbabilityPercent, u.temp(h.temperatureC), null,
                "weather_hour_$i", h.precipitationMm, night = atNight(h.timeIso),
            )
        },
        "group_weather_hours",
    )
}

/** The next [DAYS_SHOWN] days, today first, with the high and the low. */
@Composable
private fun DaysGroup(daily: List<DailyWeather>, u: WeatherUnits) {
    val days = daily.take(DAYS_SHOWN)
    if (days.isEmpty()) return
    val locale = displayLocale()
    ForecastGroup(
        stringResource(R.string.weather_days),
        days.mapIndexed { i, d ->
            val date = runCatching { LocalDate.parse(d.dateIso) }.getOrNull()
            val head = date?.let {
                val weekday = it.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).replaceFirstChar { c -> c.uppercase(locale) }
                "%s %02d/%02d".format(weekday, it.dayOfMonth, it.monthValue)
            } ?: d.dateIso
            ForecastEntry(
                head, d.weatherCode, d.precipitationProbabilityMaxPercent, u.temp(d.tempMaxC), u.temp(d.tempMinC), "weather_day_$i", d.precipitationSumMm,
            )
        },
        "group_weather_days",
    )
}

/** The whole forecast's highs and lows as two lines (the 14-day chart). */
@Composable
private fun ChartGroup(daily: List<DailyWeather>, u: WeatherUnits) {
    if (daily.size < 2) return
    val high = MaterialTheme.colorScheme.primary
    val low = MaterialTheme.colorScheme.onSurfaceVariant
    SettingsGroup(null, stringResource(R.string.weather_chart, daily.size), listOf({
        Column(Modifier.fillMaxWidth().padding(16.dp).testTag("weather_chart"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // The legend in the text colour (yellow text on the cream card had a bad contrast), each
            // with a little line of the colour of its curve.
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendItem(stringResource(R.string.weather_chart_max, u.temp(daily.maxOf { it.tempMaxC })), high)
                LegendItem(stringResource(R.string.weather_chart_min, u.temp(daily.minOf { it.tempMinC })), low)
            }
            Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                val lo = daily.minOf { it.tempMinC }
                val span = (daily.maxOf { it.tempMaxC } - lo).coerceAtLeast(1.0)
                fun line(values: List<Double>): Path = Path().apply {
                    values.forEachIndexed { i, v ->
                        val x = i.toFloat() / (values.size - 1) * size.width
                        val y = (size.height - (v - lo) / span * size.height).toFloat()
                        if (i == 0) moveTo(x, y) else lineTo(x, y)
                    }
                }
                drawPath(line(daily.map { it.tempMaxC }), high, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                drawPath(line(daily.map { it.tempMinC }), low, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                drawLine(low.copy(alpha = 0.3f), Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                daily.forEachIndexed { i, d ->
                    // The day of the month (the date's last two characters), every other one when crowded.
                    if (daily.size <= 8 || i % 2 == 0) Text(d.dateIso.takeLast(2), style = REauMono, color = low)
                }
            }
        }
    }), tag = "group_weather_chart")
}

@Composable
private fun WindGroup(now: CurrentWeather, u: WeatherUnits) {
    val speed = now.windSpeedKmh ?: return
    SettingsGroup(null, stringResource(R.string.weather_wind), listOf({
        ValueRow(
            stringResource(R.string.weather_wind),
            u.speed(speed) + (now.windDirectionDeg?.let { " ${stringArrayResource(R.array.wind_points)[windPointIndex(it)]}" } ?: ""),
            "weather_wind", mono = false,
            sub = now.windGustsKmh?.let { stringResource(R.string.weather_gusts, u.speed(it)) },
        )
    }), tag = "group_weather_wind")
}

@Composable
private fun UvGroup(uvMax: Double?) {
    val severity = UvSeverity.forIndex(uvMax)
    val name = stringResource(
        when (severity) {
            UvSeverity.LOW -> R.string.weather_uv_severity_low
            UvSeverity.MODERATE -> R.string.weather_uv_severity_moderate
            UvSeverity.HIGH -> R.string.weather_uv_severity_high
            UvSeverity.VERY_HIGH -> R.string.weather_uv_severity_very_high
            UvSeverity.EXTREME -> R.string.weather_uv_severity_extreme
            UvSeverity.UNKNOWN -> R.string.weather_uv_severity_unknown
        },
    )
    val caution = when (severity) {
        UvSeverity.LOW -> R.string.weather_uv_caution_low
        UvSeverity.MODERATE -> R.string.weather_uv_caution_moderate
        UvSeverity.HIGH -> R.string.weather_uv_caution_high
        UvSeverity.VERY_HIGH -> R.string.weather_uv_caution_very_high
        UvSeverity.EXTREME -> R.string.weather_uv_caution_extreme
        UvSeverity.UNKNOWN -> null
    }
    SettingsGroup(null, stringResource(R.string.weather_uv), listOf({
        ValueRow(
            stringResource(R.string.weather_uv_today), listOfNotNull(uvMax?.let { "${it.toInt()}" }, name).joinToString(" "), "weather_uv", mono = false,
            sub = caution?.let { stringResource(it) },
        )
    }), tag = "group_weather_uv")
}

@Composable
private fun AirGroup(air: AirQuality) {
    val name = stringResource(
        when (AirQualitySeverity.forUsAqi(air.usAqi)) {
            AirQualitySeverity.GOOD -> R.string.weather_air_good
            AirQualitySeverity.MODERATE -> R.string.weather_air_moderate
            AirQualitySeverity.UNHEALTHY_SENSITIVE -> R.string.weather_air_unhealthy_sensitive
            AirQualitySeverity.UNHEALTHY -> R.string.weather_air_unhealthy
            AirQualitySeverity.VERY_UNHEALTHY -> R.string.weather_air_very_unhealthy
            AirQualitySeverity.HAZARDOUS -> R.string.weather_air_hazardous
            AirQualitySeverity.UNKNOWN -> R.string.weather_air_unknown
        },
    )
    val detail = listOfNotNull(
        air.pm10?.let { "PM10 ${Math.round(it)}" },
        air.pm25?.let { stringResource(R.string.weather_air_pm25, Math.round(it)) },
        air.ozoneUgM3?.let { "O₃ ${Math.round(it)}" },
    ).joinToString(" · ").ifEmpty { null }
    SettingsGroup(null, stringResource(R.string.weather_air), listOf({
        ValueRow(
            stringResource(R.string.weather_air_index), listOfNotNull(air.usAqi?.toString(), name).joinToString(" "), "weather_air", mono = false,
            sub = detail,
        )
    }), tag = "group_weather_air")
}

@Composable
private fun SunMoonGroup(today: DailyWeather?) {
    val moon = stringResource(
        when (MoonPhaseCalculator.phaseFor(System.currentTimeMillis())) {
            MoonPhase.NEW -> R.string.weather_moon_new
            MoonPhase.WAXING_CRESCENT -> R.string.weather_moon_waxing_crescent
            MoonPhase.FIRST_QUARTER -> R.string.weather_moon_first_quarter
            MoonPhase.WAXING_GIBBOUS -> R.string.weather_moon_waxing_gibbous
            MoonPhase.FULL -> R.string.weather_moon_full
            MoonPhase.WANING_GIBBOUS -> R.string.weather_moon_waning_gibbous
            MoonPhase.LAST_QUARTER -> R.string.weather_moon_last_quarter
            MoonPhase.WANING_CRESCENT -> R.string.weather_moon_waning_crescent
        },
    )
    val rows = buildList<@Composable () -> Unit> {
        today?.sunriseIso?.substringAfter('T')?.take(5)?.takeIf { it.isNotEmpty() }?.let { t ->
            add { ValueRow(stringResource(R.string.weather_sunrise), t, "weather_sunrise") }
        }
        today?.sunsetIso?.substringAfter('T')?.take(5)?.takeIf { it.isNotEmpty() }?.let { t ->
            add { ValueRow(stringResource(R.string.weather_sunset), t, "weather_sunset") }
        }
        add { ValueRow(stringResource(R.string.weather_moon), moon, "weather_moon", mono = false) }
    }
    SettingsGroup(null, stringResource(R.string.weather_sun_moon), rows, tag = "group_weather_sun_moon")
}

/** One item of the chart's legend: a short line of the curve's [colour], then [text] in the screen's own text colour. */
@Composable
private fun LegendItem(text: String, colour: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.width(18.dp).height(4.dp)) { drawRoundRect(colour, cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())) }
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}
