package com.reau.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.reau.app.ui.AaScreenMask
import com.reau.app.video.DashMask
import com.reau.app.video.MsClock
import com.reau.app.video.MsClockInk
import com.reau.app.video.MsClockOverlay

/**
 * The millisecond clock on the phone, at each of the screen's frames: the same source and format as the one on the dash's video ([MsClock]), inked the same way
 * ([MsClockInk]). With the [mask] it is where it lands on the dash's frame, as the two other texts are; full screen (no mask) it is at the top, in the middle.
 */
@Composable
fun MsClockPreview(mask: AaScreenMask?, clock: MsClockOverlay, modifier: Modifier = Modifier) {
    var text by remember { mutableStateOf(MsClock.text(MsClock.now())) }
    LaunchedEffect(Unit) {
        while (true) withFrameMillis { text = MsClock.text(MsClock.now()) }
    }
    Canvas(modifier) {
        val m = mask?.let { DashMask.of(it.mapping, it.sourceW, it.sourceH, size.width.toInt(), size.height.toInt(), it.area) }
        drawIntoCanvas {
            if (mask != null && m != null) {
                val scaleX = (m.frame.right - m.frame.left) / mask.area.width
                val scaleY = (m.frame.bottom - m.frame.top) / mask.area.height
                MsClockInk.draw(it.nativeCanvas, text, clock.size, m.frame.left + clock.x * scaleX, m.frame.top + clock.y * scaleY, scaleX)
            } else {
                val (width, _) = MsClockOverlay.box(clock.size)
                val scale = size.width / FULL_SCREEN_WIDTHS / width
                MsClockInk.draw(it.nativeCanvas, text, clock.size, (size.width - width * scale) / 2f, 0f, scale)
            }
        }
    }
}

/** Full screen, the clock takes a third of the screen's width. */
private const val FULL_SCREEN_WIDTHS = 3f
