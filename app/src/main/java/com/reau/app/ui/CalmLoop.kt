package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import com.reau.app.ui.components.LocalScreenCovered
import kotlinx.coroutines.delay

/**
 * The pace of every small drawing of the app that goes round for ever: the radar and the waves of the parked motorcycle, the line and the icon of a connection being made, the light of the network server.
 *
 * Each frame of one of them makes the phone draw the whole window again. At every frame of the screen that took most of a core of an old phone for as long as the main screen was open, next to the motorcycle and with nothing
 * else to do (measured, 01/01/2027). So each one rests between two frames: 30 a second (the owner's choice, 01/01/2027), and where the drawing is comes from the clock, so that it is no slower. Nothing that repeats for ever
 * asks for its frames in another way (CalmLoopTest), but the festive days' drawings and the heart, which rest by themselves.
 */
internal object CalmLoop {
    /** On a screen of 60, 90 or 120 frames a second the next one after this rest is 33 ms after the last. */
    const val REST_MS = 25L

    /** Gives [onWay] the part of the way done (0 to 1), again and again, one way each [periodMs]. It ends only when the coroutine is cancelled. */
    suspend fun run(periodMs: Int, onWay: (Float) -> Unit, frameMs: suspend () -> Long, pause: suspend (Long) -> Unit) {
        val start = frameMs()
        while (true) {
            pause(REST_MS)
            onWay(wayAt(frameMs() - start, periodMs))
        }
    }

    fun wayAt(ms: Long, periodMs: Int): Float = ms.mod(periodMs.toLong()) / periodMs.toFloat()

    /** There and back in one way: 0, 1 in the middle, and 0 again. */
    fun thereAndBack(way: Float): Float = if (way < HALF) way / HALF else (1f - way) / HALF

    private const val HALF = 0.5f
}

/** The part of the way done of something that goes round each [periodMs], to be read where it is drawn. Under REau's own lock it stands still: nobody sees it. */
@Composable
internal fun rememberCalmLoop(periodMs: Int): State<Float> {
    val way = remember { mutableFloatStateOf(0f) }
    val covered = LocalScreenCovered.current
    LaunchedEffect(periodMs, covered) {
        if (!covered) CalmLoop.run(periodMs, { way.floatValue = it }, ::nextFrameMs, { delay(it) })
    }
    return way
}
