package com.reau.app.weather

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.settings.SettingsStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** With "Clima no painel" never switched on, the weather is never fetched, and not even asked about. */
@RunWith(AndroidJUnit4::class)
class WeatherKeeperDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val kept = context.getSharedPreferences(KEPT_PREFS, Context.MODE_PRIVATE)
    private var keptBefore: Map<String, Any?> = emptyMap()

    /**
     * The tests start with no weather kept and give back what the phone had: on a real phone the app may already hold a real forecast (kept on disk, and read by
     * [WeatherKeeper.attach] whenever a switch lets the keeper look), and a test that asks "nothing is kept" must not depend on it, nor destroy it.
     */
    @Before
    fun setUp() {
        keptBefore = kept.all.toMap()
        WeatherKeeper.clear(context)
    }

    @After
    fun tearDown() {
        WeatherKeeper.clear(context)
        val restore = kept.edit()
        for ((key, value) in keptBefore) {
            when (value) {
                is String -> restore.putString(key, value)
                is Long -> restore.putLong(key, value)
                is Int -> restore.putInt(key, value)
                is Float -> restore.putFloat(key, value)
                is Boolean -> restore.putBoolean(key, value)
            }
        }
        restore.commit()
        WeatherKeeper.attach(context) // the keeper in memory goes back to what the phone had kept
    }

    @Test
    fun withTheSwitchOffNothingIsFetchedAndNothingIsSaid() {
        val store = SettingsStore.open(context)
        val before = store.load()
        try {
            // The keeper looks only with the dash's weather on (weatherWanted), whatever the info ring says.
            store.save(before.copy(dashWeather = false, infoRing = false, useLocation = true))
            WeatherKeeper.clear(context)
            runBlocking { WeatherKeeper.refreshIfStale(context) }
            runBlocking { WeatherKeeper.refreshIfStale(context, maxAgeMs = WeatherKeeper.OPEN_GAP_MS) }
            assertNull("nothing kept", WeatherKeeper.snapshot.value)
            // Past the switch it would have said NO_PLACE, NO_NETWORK or FAILED: it did not even look.
            assertEquals(WeatherKeeper.Why.NONE, WeatherKeeper.why.value)
        } finally {
            store.save(before)
        }
    }

    /** "Clima no painel" is the one switch: off, the info ring on asks for nothing; on, the keeper looks (here, no place: it says so). */
    @Test
    fun theInfoRingAloneAsksForNothing() {
        val store = SettingsStore.open(context)
        val before = store.load()
        try {
            store.save(before.copy(dashWeather = false, infoRing = true, useLocation = false))
            WeatherKeeper.clear(context)
            runBlocking { WeatherKeeper.refreshIfStale(context) }
            assertEquals(WeatherKeeper.Why.NONE, WeatherKeeper.why.value)
            store.save(before.copy(dashWeather = true, infoRing = true, useLocation = false))
            runBlocking { WeatherKeeper.refreshIfStale(context) }
            assertEquals(WeatherKeeper.Why.NO_PLACE, WeatherKeeper.why.value)
        } finally {
            store.save(before)
            WeatherKeeper.clear(context)
        }
    }

    @Test
    fun switchedOffAgainWhatWasKeptIsGone() {
        WeatherKeeper.clear(context)
        assertNull(WeatherKeeper.snapshot.value)
        assertEquals(WeatherKeeper.Why.NONE, WeatherKeeper.why.value)
        assertNull(WeatherKeeper.forDash())
    }

    private companion object {
        /** The file where the keeper keeps the last weather (the keeper's own name for it, private to it). */
        const val KEPT_PREFS = "reau_weather"
    }
}
