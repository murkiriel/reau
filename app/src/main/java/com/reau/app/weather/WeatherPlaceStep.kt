package com.reau.app.weather

import android.content.Context
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.DayNight
import com.reau.app.service.PlaceNow
import com.reau.app.service.SunPlace
import com.reau.app.settings.SettingsStore

/**
 * The step of [WeatherKeeper.refreshIfStale] that comes before the request: the place kept goes through the [WeatherGate]; if a request is about to
 * go out (or there is no place at all) a current place is asked of Android ([PlaceNow]) once in [PlaceAskPacing.GAP_MS] at most, and if one came the
 * gate is asked again with it. The place kept stays when none comes (in time, or with the phone's location off, or where Android gives none).
 * Only a line to [resolve]'s `log` says whether it was refreshed or the last one kept, never the place. Touched only inside the keeper's lock.
 */
internal class WeatherPlaceStep(private val pacing: PlaceAskPacing = PlaceAskPacing()) {
    /** The place to go on with and the gate's verdict for it. */
    data class Resolved(val place: DayNight.Place?, val verdict: WeatherGate.Verdict)

    /**
     * The step with the world wired in: the place kept through the permission check and the switch read just now (it may have been switched off
     * since the keeper began), the ask of [PlaceNow] with the switches read again once its answer is in, and the log. [extraWanted]: a pod mode's Clima screen is open (no switch of the settings wants the weather then). [networkUp] says whether a
     * request could go out at all (a place is not worth asking for in a tunnel).
     */
    @Suppress("LongParameterList") // the keeper's state, as in the core below
    suspend fun resolve(
        app: Context,
        gate: WeatherGate,
        kept: WeatherKeeper.Snapshot?,
        keptPlace: DayNight.Place?,
        nowMs: Long,
        monoNowMs: Long,
        networkUp: () -> Boolean,
        extraWanted: () -> Boolean = { false },
    ): Resolved? = resolve(
        gate, kept, keptPlace, nowMs, monoNowMs, networkUp,
        saved = { SunPlace.saved(app, SettingsStore.open(app).load().useLocation) },
        ask = {
            PlaceNow.refresh(app, SettingsStore.open(app).load().useLocation) {
                SettingsStore.open(app).load().let { (it.weatherWanted || extraWanted()) && it.useLocation }
            }
        },
        stillWanted = { SettingsStore.open(app).load().weatherWanted || extraWanted() },
        log = { RideDiagnostics.log("weather", it) },
    )

    /**
     * [saved] gives the place kept now; [ask] asks Android for a current one and keeps it; [stillWanted] says whether the weather is still on once
     * the answer is in (the rider may have switched it off meanwhile): when not, the result is null and nothing goes on. The turn is spent only
     * when Android was really asked: a [PlaceNow.Outcome.NOT_ALLOWED] (switch off, no permission) costs nothing, so the permission just given is used at once.
     */
    @Suppress("LongParameterList") // the keeper's state and the questions to Android and the settings, handed in so a test can walk each
    suspend fun resolve(
        gate: WeatherGate,
        kept: WeatherKeeper.Snapshot?,
        keptPlace: DayNight.Place?,
        nowMs: Long,
        monoNowMs: Long,
        networkUp: () -> Boolean,
        saved: () -> DayNight.Place?,
        ask: suspend () -> PlaceNow.Outcome,
        stillWanted: () -> Boolean,
        log: (String) -> Unit,
    ): Resolved? {
        var place = saved()
        var verdict = gate.verdict(place, kept, keptPlace, nowMs, monoNowMs)
        if (verdict.asksForPlace && pacing.mayAsk(monoNowMs) && networkUp()) {
            val outcome = ask()
            if (outcome != PlaceNow.Outcome.NOT_ALLOWED) pacing.asked(monoNowMs)
            when (outcome) {
                PlaceNow.Outcome.REFRESHED -> log("location refreshed before the fetch")
                PlaceNow.Outcome.KEPT_LAST -> log("location not refreshed: kept the last one")
                PlaceNow.Outcome.NOT_ALLOWED -> Unit
            }
            if (!stillWanted()) return null
            if (outcome == PlaceNow.Outcome.REFRESHED) {
                place = saved()
                verdict = gate.verdict(place, kept, keptPlace, nowMs, monoNowMs)
            }
        }
        return Resolved(place, verdict)
    }

    /** The weather was switched off: the next ask is not held back. */
    fun reset() = pacing.reset()
}
