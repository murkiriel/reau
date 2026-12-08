package com.reau.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.reau.app.ui.theme.Grafite
import com.reau.app.ui.theme.Marfim
import com.reau.app.video.DashGlass

/** What a mask of the dash's glass draws, in its order. */
enum class MaskLayer { OUTSIDE_SHADE, OFF_GLASS_SHADE, GLASS_EDGE, MANEUVER_RING }

/**
 * The layers of the two masks: the "Tela do Android Auto"'s ([PanelMaskOverlay]) shows the dash's own maneuver ring where it covers the picture; the wallpaper editor's
 * ([WallpaperMask]) never does, because in the wallpaper mode the dash is never sent a ring: the picture is the whole of what is seen.
 */
object MaskLayers {
    fun forAndroidAutoScreen(): List<MaskLayer> = listOf(MaskLayer.OUTSIDE_SHADE, MaskLayer.OFF_GLASS_SHADE, MaskLayer.GLASS_EDGE, MaskLayer.MANEUVER_RING)

    fun forWallpaper(): List<MaskLayer> = listOf(MaskLayer.OUTSIDE_SHADE, MaskLayer.OFF_GLASS_SHADE, MaskLayer.GLASS_EDGE)
}

/**
 * The editor's mask over the picture, with the exact geometry of the glass ([DashGlass]): [window] is where the dash's 526×300 frame is on the screen, so the glass is the circle of
 * radius 263 at (263, 263) of it. Outside the frame Grafite at 50 %, inside it but off the glass at 40 % (as the Android Auto screen's mask), the glass's rim in Marfim. No ring.
 */
@Composable
fun WallpaperMask(window: Rect, modifier: Modifier = Modifier) {
    val layers = MaskLayers.forWallpaper()
    Canvas(modifier) {
        val k = window.width / DashGlass.FRAME_W
        val glass = Path().apply {
            addOval(Rect(Offset(window.left + DashGlass.CENTER_X * k, window.top + DashGlass.CENTER_Y * k), DashGlass.RADIUS * k))
        }
        val frame = Path().apply { addRect(window) }
        val seen = Path().apply { op(glass, frame, PathOperation.Intersect) }
        val all = Path().apply { addRect(Rect(0f, 0f, size.width, size.height)) }
        for (layer in layers) {
            when (layer) {
                MaskLayer.OUTSIDE_SHADE -> drawPath(Path().apply { op(all, frame, PathOperation.Difference) }, Grafite.copy(alpha = OUTSIDE_SHADE))
                MaskLayer.OFF_GLASS_SHADE -> drawPath(Path().apply { op(frame, seen, PathOperation.Difference) }, Grafite.copy(alpha = OFF_GLASS_SHADE))
                MaskLayer.GLASS_EDGE -> drawPath(seen, Marfim.copy(alpha = GLASS_EDGE_ALPHA), style = Stroke(1.5.dp.toPx()))
                MaskLayer.MANEUVER_RING -> Unit
            }
        }
    }
}
