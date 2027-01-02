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
 * asks for its frames in another way (CalmLoopTest), but the festive days' drawings and the heart, which keep its [turnOf] by themselves.
 */
internal object CalmLoop {
    /**
     * In which thirtieth of a second of the clock [ms] is. All that moves is drawn in the first frame of each one: two drawings that each took their own 30 would make the window be drawn up to 60 times (measured on
     * the main screen, with the heart and the waves of the motorcycle close by, 02/01/2027).
     */
    fun turnOf(ms: Long): Long = ms * A_SECOND / SECOND_MS

    /**
     * The time of the first frame of the next thirtieth of a second after the frame at [ms], or after [least] more. It wakes a little early, so as not to lose that frame; one that comes before it is passed over, with
     * nothing drawn.
     */
    suspend fun next(ms: Long, least: Long = 0L, frameMs: suspend () -> Long, pause: suspend (Long) -> Unit): Long {
        val turn = turnOf(ms + least)
        pause(((turn + 1) * SECOND_MS / A_SECOND - ms - EARLY_MS).coerceAtLeast(0L))
        var now = frameMs()
        while (turnOf(now) <= turn) now = frameMs()
        return now
    }

    /** Gives [onWay] the part of the way done (0 to 1), again and again, one way each [periodMs]. It ends only when the coroutine is cancelled. */
    suspend fun run(periodMs: Int, onWay: (Float) -> Unit, frameMs: suspend () -> Long, pause: suspend (Long) -> Unit) {
        val start = frameMs()
        var now = start
        while (true) {
            now = next(now, frameMs = frameMs, pause = pause)
            onWay(wayAt(now - start, periodMs))
        }
    }

    fun wayAt(ms: Long, periodMs: Int): Float = ms.mod(periodMs.toLong()) / periodMs.toFloat()

    /** There and back in one way: 0, 1 in the middle, and 0 again. */
    fun thereAndBack(way: Float): Float = if (way < HALF) way / HALF else (1f - way) / HALF

    private const val HALF = 0.5f
    private const val A_SECOND = 30L
    private const val SECOND_MS = 1_000L
    private const val EARLY_MS = 6L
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
