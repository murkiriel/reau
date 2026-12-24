package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The store of the place, the weather keeper and the projection's loop need Android to run, so the lines that only an emulator could prove
 * (the keeper's own calls) are read from the source, as the other "are wired" tests do. What can be run on the JVM is run:
 * the permission gate of the place (SunPlaceTest, SunPlaceSavedTest), what comes before any network (WeatherGateTest) and the waits
 * (WeatherBackoffTest).
 *
 * Classes: the place's store read by SunPlace alone is a rule of form (b); the lines of the keeper that call the gate, the backoff and
 * the store are (c): they sit inside `refreshIfStale`, which needs a Context, a network and the settings.
 */
class PlaceAndWeatherAreWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private val sunPlace = File(main, "service/SunPlace.kt").readText()
    private val keeper = File(main, "weather/WeatherKeeper.kt").readText()
    private val live = File(main, "service/LiveSides.kt").readText()
    private val step = File(main, "weather/WeatherPlaceStep.kt").readText()

    @Test
    fun `the place kept is given through the permission check of Android and the store of the place`() {
        val saved = sunPlace.substringAfter("fun saved(context: Context").substringBefore("/** [saved] with the question")
        assertTrue(saved.contains("context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED"))
        assertTrue(saved.contains("read(context)"))
    }

    @Test
    fun `the store of the place is read by SunPlace alone, so nothing can skip the gate`() {
        val readers = main.walkTopDown().filter { it.isFile && it.extension == "kt" && it.readText().contains("reau_sun_place") }.map { it.name }.toList()
        assertEquals(listOf("SunPlace.kt"), readers)
    }

    @Test
    fun `the weather asks for the place through SunPlace and puts it through the gate before any request`() {
        val refresh = keeper.substringAfter("suspend fun refreshIfStale(").substringBefore("internal fun url(")
        assertTrue(refresh.contains("app, WeatherGate(maxAgeMs, respectBackoff, backoff), snapshotState.value, cachedPlace, nowMs, monoNowMs, networkUp = { networks.isNotEmpty() },"))
        assertTrue("the place is read through the permission check and the switch as it is now, not as the keeper began",
            step.contains("saved = { SunPlace.saved(app, SettingsStore.open(app).load().useLocation) },"))
        assertTrue(step.contains("var verdict = gate.verdict(place, kept, keptPlace, nowMs, monoNowMs)"))
        assertTrue(refresh.contains("if (verdict == WeatherGate.Verdict.NO_PLACE) whyState.value = Why.NO_PLACE"))
        assertTrue(refresh.contains("if (verdict != WeatherGate.Verdict.GO || place == null) return@withLock"))
        assertTrue("the request is built after the gate", refresh.indexOf("url(place)") > refresh.indexOf("if (verdict != WeatherGate.Verdict.GO"))
    }

    @Test
    fun `a current place is asked of Android before the fetch through the step, with the rule of the place and the switches read again`() {
        val refresh = keeper.substringAfter("suspend fun refreshIfStale(").substringBefore("internal fun url(")
        assertTrue(refresh.contains("placeStep.resolve("))
        assertTrue(step.contains("PlaceNow.refresh(app, SettingsStore.open(app).load().useLocation) {"))
        assertTrue("still wanted is read again, with the weather and the location", step.contains("(it.weatherWanted || extraWanted()) && it.useLocation"))
        assertTrue(step.contains("stillWanted = { SettingsStore.open(app).load().weatherWanted || extraWanted() },"))
        assertTrue("switched off while the location was on its way: nothing goes on", refresh.contains(") ?: return@withLock"))
        assertTrue("the place is asked before the request goes out", refresh.indexOf("placeStep.resolve(") < refresh.indexOf("if (networks.isEmpty()) {"))
        assertTrue("the network is looked at once, and only when the step wants it",
            refresh.contains("val networks by lazy { withInternet(app) }") && !refresh.contains("val networks = withInternet(app)"))
        assertTrue(keeper.substringAfter("fun clear(").substringBefore("/** The weather as the dash's heartbeat").contains("placeStep.reset()"))
        assertTrue("it is asked only when the verdict says so, with a network, paced, and again through the gate",
            step.contains("if (verdict.asksForPlace && pacing.mayAsk(monoNowMs) && networkUp()) {") &&
                step.contains("if (outcome != PlaceNow.Outcome.NOT_ALLOWED) pacing.asked(monoNowMs)") &&
                step.contains("verdict = gate.verdict(place, kept, keptPlace, nowMs, monoNowMs)"))
    }

    @Test
    fun `the location switched off takes the weather kept with the place, and an answer on its way is not kept`() {
        val learn = File(main, "service/PhonePlace.kt").readText().substringAfter("fun learn(").substringBefore("fun mayScan(")
        val off = learn.substringAfter("if (!useLocation) {\n").substringBefore("\n        }\n").lines().map { it.trim() }
        assertEquals("the place, then the weather of it, whose store has the place too", listOf("SunPlace.forget(context)", "WeatherKeeper.clear(context)", "return"), off)
        val answers = keeper.substringAfter("val forecast = parsed?.getOrNull()").substringBefore("snapshotState.value = fresh")
        val looks = Regex(Regex.escape("|| !SettingsStore.open(app).load().useLocation) return@withLock")).findAll(answers).count()
        assertEquals("the switch is read again after the forecast and after the air quality, before anything is kept", 2, looks)
        val activity = File(main, "MainActivity.kt").readText()
        assertTrue("the screens say at once that there is no place, or show the weather of the one just learned",
            activity.contains("learnSunPlace(this, thenWeather = true, then = { if (refit) ProjectionService.refit(this) })"))
    }

    @Test
    fun `a fetch counts its age from the start of its own try, so the next one falls at ten minutes and not at eleven`() {
        val refresh = keeper.substringAfter("suspend fun refreshIfStale(").substringBefore("internal fun url(")
        assertTrue(refresh.contains("val fresh = Snapshot(forecast, nowMs, air, monoAtMs = monoNowMs)"))
    }

    @Test
    fun `the log says only that the place was refreshed or kept, never the place`() {
        assertTrue(step.contains("log = { RideDiagnostics.log(\"weather\", it) },"))
        assertTrue(step.contains("log(\"location refreshed before the fetch\")"))
        assertTrue(step.contains("log(\"location not refreshed: kept the last one\")"))
        assertEquals("only those two lines reach the log from the step", 2, Regex("\\blog\\(").findAll(step.substringAfter("val outcome = ask()")).count())
        assertTrue(!step.contains("place.lat") && !step.contains("place.lng") && !step.contains("\$"))
        val placeNow = File(main, "service/PlaceNow.kt").readText()
        assertTrue("PlaceNow writes nothing to the log", !placeNow.contains("RideDiagnostics") && !placeNow.contains("Log."))
    }

    @Test
    fun `the place asked is a one-off balanced fix, never a registration that keeps the location on`() {
        val placeNow = File(main, "service/PlaceNow.kt").readText()
        assertTrue(placeNow.contains("LocationManagerCompat.getCurrentLocation("))
        assertTrue(!placeNow.contains("requestLocationUpdates"))
        assertTrue("the fix is cancelled when the wait ends", placeNow.contains("cont.invokeOnCancellation { signal.cancel() }"))
        assertTrue(placeNow.contains("withTimeoutOrNull(timeoutMs)"))
        assertTrue("the real ask waits the short deadline", placeNow.contains("timeoutMs = ASK_TIMEOUT_MS,"))
        assertTrue("the permission check is the rule of the place", placeNow.contains("LocationUse.mayReadPlace(useLocation, fineGranted, coarseGranted)"))
    }

    @Test
    fun `a failed request starts the backoff, a success or a clear starts it over, and the projection's look respects it`() {
        val refresh = keeper.substringAfter("suspend fun refreshIfStale(").substringBefore("internal fun url(")
        val failure = refresh.substringAfter("if (forecast?.current == null) {").substringBefore("return@withLock")
        assertTrue(failure.contains("val wait = backoff.failed(monoNowMs)"))
        assertTrue(failure.contains("next try in "))
        assertTrue("the gate comes before any network", refresh.indexOf("placeStep.resolve(") < refresh.indexOf("if (networks.isEmpty()) {"))
        assertTrue(refresh.contains("        backoff.succeeded()\n"))
        assertTrue(keeper.substringAfter("fun clear(").substringBefore("/** The weather as the dash's heartbeat").contains("backoff.reset()"))
        assertTrue(live.contains("WeatherKeeper.refreshIfStale(context, respectBackoff = true)"))
    }

    @Test
    fun `no network is not a failure that waits longer, since nothing was sent and the first minute with a network is the wanted one`() {
        val refresh = keeper.substringAfter("suspend fun refreshIfStale(").substringBefore("internal fun url(")
        val noNetwork = refresh.substringAfter("if (networks.isEmpty()) {").substringBefore("}")
        assertTrue(!noNetwork.contains("backoff"))
    }
}
