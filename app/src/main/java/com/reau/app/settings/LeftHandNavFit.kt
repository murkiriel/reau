package com.reau.app.settings

import com.reau.app.dash.nav.DrivingSide

/**
 * The navigation fit's horizontal place on a first start in left-hand traffic (16/12/2026). The factory fit ([REauSettings.DEFAULT_NAV_FIT]) was measured on a right-hand phone: its crop
 * window (704 px wide) starts 96 px from the left of the picture, which leaves Android Auto's floating bar of apps (10 to 90 px, at the left) out of the dash's picture. Where that bar is on the
 * right (left-hand traffic: India, the United Kingdom, Japan, Australia...; from 710 px) the factory window takes it in. The place that is right there is 0 px: the window goes from 0 to 704.
 *
 * The check is made once ([SettingsStore.navFitLeftHandOnce]): at the first start of the version that has it, so on a new install and on an install that already had the app.
 * It acts only when the rider never touched the navigation fit (all of it equal to the factory one: any other change is the rider's own fitting) and the side is left-hand.
 * What the rider sets after it is his, and the check never runs again, even if he goes back to the factory fit.
 */
internal object LeftHandNavFit {
    /** The crop's place (px from the left of the picture) a left-hand rider gets. */
    const val LEFT_HAND_CROP_X = 0

    /** What the check found; [line] is what the ride log says. */
    enum class Verdict(val line: String, val marked: Boolean) {
        /** The side is not known (no mobile network country, no SIM, nothing chosen): nothing is decided and nothing is marked, the next start tries again. */
        WAIT("navigation fit: the side of the road is not known yet, checked again at the next start", false),

        /** Left-hand traffic and the factory fit: the crop's place goes to [LEFT_HAND_CROP_X]. */
        MOVE("navigation fit: left-hand traffic and the factory fit, the crop's place is 0 px (checked once)", true),

        /** Right-hand traffic: nothing changes. */
        RIGHT_HAND("navigation fit: right-hand traffic, the factory fit stays (checked once)", true),

        /** Left-hand traffic, but the rider's own fit: nothing changes. */
        OWN("navigation fit: the rider's own fit stays (checked once)", true),
    }

    fun verdict(navFit: FitParams, side: DrivingSide?): Verdict = when {
        side == null -> Verdict.WAIT
        side != DrivingSide.LEFT_HAND -> Verdict.RIGHT_HAND
        navFit != REauSettings.DEFAULT_NAV_FIT -> Verdict.OWN
        else -> Verdict.MOVE
    }
}
