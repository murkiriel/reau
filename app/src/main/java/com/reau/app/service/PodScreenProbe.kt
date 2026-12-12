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
 * inch, the cutout above it, and the fixed bar of the picture in pixels. Nothing here decides anything; a reading that fails is the reference phone's ([PodVideoPlan.REFERENCE_SCREEN]).
 */
internal object PodScreenProbe {
    @Suppress("TooGenericExceptionCaught") // a window service that does not answer must not stop the projection: the plan then uses the reference phone
    fun read(context: Context): PodScreenSpec = try {
        val dm = context.resources.displayMetrics
        val windows = context.getSystemService(WindowManager::class.java)
        val bounds: android.graphics.Rect
        var inset = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windows.maximumWindowMetrics
            bounds = metrics.bounds
            val cutout = metrics.windowInsets.getInsets(WindowInsets.Type.displayCutout())
            inset = maxOf(cutout.top, cutout.left, cutout.right)
        } else {
            val real = DisplayMetrics()
            @Suppress("DEPRECATION") // the real size of the screen before API 30
            windows.defaultDisplay.getRealMetrics(real)
            bounds = android.graphics.Rect(0, 0, real.widthPixels, real.heightPixels)
        }
        PodScreenSpec(
            widthPx = bounds.width(), heightPx = bounds.height(), xdpi = dm.xdpi, ydpi = dm.ydpi, densityDpi = dm.densityDpi,
            barPx = Math.round(PodVideoPlan.BAR_DP * dm.densityDpi / DP_BASE), topInsetPx = inset,
        )
    } catch (ignored: Exception) {
        PodVideoPlan.REFERENCE_SCREEN
    }

    private const val DP_BASE = 160f
}
