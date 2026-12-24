package com.reau.app.settings

import android.content.Context
import android.telephony.TelephonyManager
import com.reau.app.dash.nav.DrivingSide
import com.reau.app.dash.nav.DrivingSideSource

/**
 * The navigation fit on the first start of the version that has the check (16/12/2026), once: the factory fit is now 75% from x = 96 ([REauSettings.DEFAULT_NAV_FIT], 704 px wide: from 96 to 800,
 * clear of Android Auto 18.3's floating bar of apps at the left, 10 to 90 px), and where the traffic is on the left (India, the United Kingdom, Japan, Australia...) that bar is at the right
 * (from 710 px) and the window goes from 0 to 704 ([LEFT_HAND_FIT]).
 *
 * What counts as "the factory fit" (all of the fit, nothing less): the new one and the OLD one ([OLD_FACTORY], 74% from x = 90, y = 62: every phone that saved any setting before has it stored,
 * since every save writes the fit, whether the rider touched it or not). Any other navigation fit is the rider's own and is never touched. With the side known:
 *  - left-hand traffic and a factory fit (old or new): the fit becomes [LEFT_HAND_FIT] (75% from x = 0, y = 62);
 *  - right-hand traffic and the old factory fit: the fit becomes the new factory one; with the new one, nothing changes.
 * The side is known only from the rider's choice in Settings, else the SIM's country, else the mobile network's (the SIM first here, so a rider in roaming is not kept for good on the wrong
 * hand; the maneuvers' side keeps the network first). With no side known nothing is decided and nothing is marked: the next start tries again. Decided, it is marked for good
 * ([SettingsStore.navFitLeftHandOnce]), and what the rider sets after it is his, even if he goes back to a factory fit by hand. The "Voltar ao padrão" of the tab and the first save of a left-hand
 * fit that the check made are told apart from the rider's own fitting by [factoryFor] (the reset) and by [SettingsStore]'s ownFit, which takes [LEFT_HAND_FIT] as a factory fit (the fit assistant stays due).
 */
internal object LeftHandNavFit {
    /** The crop's place (px from the left of the picture) a left-hand rider gets. */
    const val LEFT_HAND_CROP_X = 0

    /** The factory navigation fit up to 16/12/2026: 74% from x = 90, y = 62 (what every phone that saved before this version has stored). */
    val OLD_FACTORY = FitParams(Fit.CROP, 74, 90, 62, 0, 0)

    /** The factory fit in left-hand traffic: the factory one with the window's left at [LEFT_HAND_CROP_X]. */
    val LEFT_HAND_FIT: FitParams get() = REauSettings.DEFAULT_NAV_FIT.copy(cropX = LEFT_HAND_CROP_X)

    /** The factory navigation fit for [side]: [LEFT_HAND_FIT] in left-hand traffic, the usual one with the other side or with none known. */
    fun factoryFor(side: DrivingSide?): FitParams = if (side == DrivingSide.LEFT_HAND) LEFT_HAND_FIT else REauSettings.DEFAULT_NAV_FIT

    /** What the check found; [line] is what the ride log says. */
    enum class Verdict(val line: String, val marked: Boolean) {
        /** The side is not known (nothing chosen, no SIM country, no mobile network country): nothing is decided and nothing is marked, the next start tries again. */
        WAIT("navigation fit: the side of the road is not known yet, checked again at the next start", false),

        /** Left-hand traffic and a factory fit (old or new): the fit becomes [LEFT_HAND_FIT]. */
        MOVE("navigation fit: left-hand traffic and the factory fit, now 75% with the crop's place at 0 px (checked once)", true),

        /** Right-hand traffic and the old factory fit: the fit becomes the new factory one. */
        UPGRADE("navigation fit: right-hand traffic and the old factory fit, now the new factory fit (checked once)", true),

        /** Right-hand traffic and the new factory fit: nothing changes. */
        RIGHT_HAND("navigation fit: right-hand traffic, the factory fit stays (checked once)", true),

        /** The rider's own fit: nothing changes. */
        OWN("navigation fit: the rider's own fit stays (checked once)", true),
    }

    fun verdict(navFit: FitParams, side: DrivingSide?): Verdict = when {
        side == null -> Verdict.WAIT
        navFit != REauSettings.DEFAULT_NAV_FIT && navFit != OLD_FACTORY -> Verdict.OWN
        side == DrivingSide.LEFT_HAND -> Verdict.MOVE
        navFit == OLD_FACTORY -> Verdict.UPGRADE
        else -> Verdict.RIGHT_HAND
    }

    /** The fit the [verdict] puts in place, null when it changes nothing. */
    fun target(verdict: Verdict): FitParams? = when (verdict) {
        Verdict.MOVE -> LEFT_HAND_FIT
        Verdict.UPGRADE -> REauSettings.DEFAULT_NAV_FIT
        else -> null
    }

    /**
     * The side of the road for the fit, or null when nothing says it: the rider's choice in [mode], else the SIM's country, else the mobile network's (ISO 3166 alpha-2, null or blank
     * when unknown). Reads now, says nothing to a log.
     */
    fun knownSide(mode: DrivingSideMode, networkCountry: () -> String?, simCountry: () -> String?): DrivingSide? =
        DrivingSideSource(clockMs = { 0L }, networkCountry = networkCountry, simCountry = simCountry, log = {}, mode = { mode }, simFirst = true).known()

    /** [knownSide] from the phone's telephony service (it needs no permission). */
    fun knownSide(context: Context, mode: DrivingSideMode): DrivingSide? {
        val telephony = { context.getSystemService(TelephonyManager::class.java) }
        return runCatching { knownSide(mode, { telephony()?.networkCountryIso }, { telephony()?.simCountryIso }) }.getOrNull()
    }

    /** The check at the start of the app ([com.reau.app.REauApp]), with the readers of the countries handed in; true when it changed the fit. [log] gets the verdict's line. */
    fun atStart(store: SettingsStore, mode: DrivingSideMode, networkCountry: () -> String?, simCountry: () -> String?, log: (String) -> Unit): Boolean =
        store.navFitLeftHandOnce({ knownSide(mode, networkCountry, simCountry) }, log)
}
