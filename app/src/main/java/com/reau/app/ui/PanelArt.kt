package com.reau.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.reau.app.R
import com.reau.app.settings.PanelType

/**
 * What the screens draw for each panel type: its approved drawing (the owner's choice of 11/12/2026: strokes only, nothing behind them), its name and its one line. Pure, so the JVM tests
 * cover the choice of the drawing. The drawings come in two variants because the rider's theme ("Tema", by the sun or fixed) is the app's own, not the system's: a `drawable-night` folder
 * would follow the phone's setting, so the variant is chosen here by [LocalREauDark].
 */
internal object PanelArt {
    /** The drawing of [type]: the light strokes for the dark theme, the dark strokes for the light one. */
    @DrawableRes
    fun drawable(type: PanelType, dark: Boolean): Int = when (type) {
        PanelType.DASH -> if (dark) R.drawable.panel_dash_dark else R.drawable.panel_dash_light
        PanelType.POD -> if (dark) R.drawable.panel_pod_dark else R.drawable.panel_pod_light
    }

    /** The drawing of Android Auto's side of the bridge (the owner's choice of 15/12/2026: the phone sending its picture), in the same two variants. */
    @DrawableRes
    fun androidAuto(dark: Boolean): Int = if (dark) R.drawable.side_android_auto_dark else R.drawable.side_android_auto_light

    /** The name of [type] ("Tripper Dash", "Tripper Pod"). */
    @StringRes
    fun name(type: PanelType): Int = if (type == PanelType.DASH) R.string.panel_dash_name else R.string.panel_pod_name

    /** The line that says what [type] is and where Android Auto appears. */
    @StringRes
    fun line(type: PanelType): Int = if (type == PanelType.DASH) R.string.panel_dash_line else R.string.panel_pod_line

    /** The tag of the tile of [type] (in the selector and in the question: the same ones, so a test reads either). */
    fun tag(type: PanelType): String = if (type == PanelType.DASH) "panel_type_dash" else "panel_type_pod"
}
