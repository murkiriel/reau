package com.reau.app.weather

import com.reau.app.settings.REauSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pod mode's Clima screen (13/12/2026): the pod has no switch that wants the weather ("Clima no painel" is the dash's), so with that switch off the screen waited for
 * ever at "Buscando o clima". While a pod mode's Clima screen is shown the keeper wants the weather; the dash mode never asks this, and the keeper behaves as it always did.
 */
class WeatherPodScreenTest {
    @Test
    fun `the weather is wanted when the settings want it or a pod screen is open, and never otherwise`() {
        assertFalse(WeatherWanting.of(settingsWant = false, podScreens = 0))
        assertTrue(WeatherWanting.of(settingsWant = true, podScreens = 0))
        assertTrue(WeatherWanting.of(settingsWant = false, podScreens = 1))
        assertTrue(WeatherWanting.of(settingsWant = false, podScreens = 2))
        assertTrue(WeatherWanting.of(settingsWant = true, podScreens = 1))
    }

    @Test
    fun `the settings' own rule is the weather's switch, whatever the ring says`() {
        assertFalse(REauSettings(dashWeather = false, infoRing = false).weatherWanted)
        assertTrue(REauSettings(dashWeather = true, infoRing = false).weatherWanted)
        assertFalse(REauSettings(dashWeather = false, infoRing = true).weatherWanted)
    }

    @Test
    fun `the keeper asks the extra want at each of its three reads and the place step at its two, and the screen counts itself in only in the pod mode`() {
        val keeper = File("src/main/java/com/reau/app/weather/WeatherKeeper.kt").readText()
        assertEquals("the three reads of the settings go through WeatherWanting.of(), and each stops when it is not wanted", 3, Regex("""if \(!WeatherWanting\.of\(SettingsStore\.open\(app\)\.load\(\)\.weatherWanted\)""").findAll(keeper).count())
        assertFalse("none reads the settings alone", Regex("""if \(!SettingsStore\.open\(app\)\.load\(\)\.weatherWanted\)""").containsMatchIn(keeper))
        assertTrue(keeper.contains("extraWanted = { WeatherWanting.podScreens() > 0 }"))
        val step = File("src/main/java/com/reau/app/weather/WeatherPlaceStep.kt").readText()
        assertTrue(step.contains("(it.weatherWanted || extraWanted()) && it.useLocation") && step.contains("stillWanted = { SettingsStore.open(app).load().weatherWanted || extraWanted() },"))
        val screen = File("src/main/java/com/reau/app/ui/WeatherScreen.kt").readText()
        assertTrue(screen.contains("if (pod) WeatherWanting.shown(true)") && screen.contains("onDispose { if (pod) WeatherWanting.shown(false) }"))
        assertTrue("the effect that counts comes before the one that fetches", screen.indexOf("WeatherWanting.shown(true)") < screen.indexOf("WeatherKeeper.refreshIfStale(context)"))
    }
}
