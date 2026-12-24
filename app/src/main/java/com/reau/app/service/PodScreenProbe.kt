package com.reau.app.service

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowInsets
import android.view.WindowManager
import com.reau.app.video.PodScreenSpec
import com.reau.app.video.PodVideoPlan

/**
 * Reads the phone's screen for the Tripper Pod mode's upright picture ([PodVideoPlan]): the whole screen in pixels (the pod's picture is full screen, under the system bars), its real dots per
 * inch, the depth of the display cutout (on any of its four edges, because the phone is held upright or on its side), and the fixed bar of the picture in pixels. Nothing here decides anything; a reading that fails is the reference phone's ([PodVideoPlan.REFERENCE_SCREEN]).
 */
internal object PodScreenProbe {
    @Suppress("TooGenericExceptionCaught") // a window service that does not answer must not stop the projection: the plan then uses the reference phone
    fun read(context: Context): PodScreenSpec = try {
        val dm = context.resources.displayMetrics
        val windows = context.getSystemService(WindowManager::class.java)
        val bounds: android.graphics.Rect
        val inset: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windows.maximumWindowMetrics
            bounds = metrics.bounds
            val cutout = metrics.windowInsets.getInsets(WindowInsets.Type.displayCutout())
            inset = PodVideoPlan.cutoutDepth(cutout.top, cutout.bottom, cutout.left, cutout.right)
        } else {
            val legacy = legacyScreen(windows)
            bounds = legacy.first
            inset = legacy.second
        }
        PodScreenSpec(
            widthPx = bounds.width(), heightPx = bounds.height(), xdpi = dm.xdpi, ydpi = dm.ydpi, densityDpi = dm.densityDpi,
            barPx = Math.round(PodVideoPlan.BAR_DP * dm.densityDpi / DP_BASE), topInsetPx = inset,
        )
    } catch (ignored: Exception) {
        PodVideoPlan.REFERENCE_SCREEN
    }

    /**
     * API 29 has no window metrics: the real size of the screen and the display's own cutout (Display.getCutout, since API 29), if it has one; the cutout's depth is 0 when the phone has none
     * (and, where the system says nothing of it, the area is a little taller than the safe one).
     */
    @Suppress("DEPRECATION") // the display of the window service, the real size of the screen: the only way before API 30
    private fun legacyScreen(windows: WindowManager): Pair<android.graphics.Rect, Int> {
        val display = windows.defaultDisplay
        val real = DisplayMetrics()
        display.getRealMetrics(real)
        val cutout = display.cutout
        val depth = cutout?.let { PodVideoPlan.cutoutDepth(it.safeInsetTop, it.safeInsetBottom, it.safeInsetLeft, it.safeInsetRight) } ?: 0
        return android.graphics.Rect(0, 0, real.widthPixels, real.heightPixels) to depth
    }

    private const val DP_BASE = 160f
}
