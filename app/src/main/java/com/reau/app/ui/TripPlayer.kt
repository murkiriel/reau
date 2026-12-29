package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.reau.app.trips.TripReplay
import com.reau.app.trips.TripScene
import com.reau.app.ui.components.rememberAnimationsOn
import kotlin.math.min
import kotlinx.coroutines.delay

/**
 * Where the replay of a trip stands, and how fast it goes. Kept by who opens another screen over the page ([TripScreen]), so that it is where it was at the return. Until the rider moves it, it is at the start of the
 * trip and at rest.
 */
@Stable
internal class TripPlayer(atMs: Int = 0, times: Int = TIMES[2]) {
    /** The moment of the trip that is shown. While [playing] it changes at each frame, so it is for the drawing alone. */
    var atMs by mutableIntStateOf(atMs)
        private set

    /** The same moment for what is written, which nobody could read if it changed at each frame. */
    var saidMs by mutableIntStateOf(atMs)
        private set

    /** How many times as fast as the trip did it goes. */
    var times by mutableIntStateOf(times)
    var playing by mutableStateOf(false)
        private set

    /** A finger has it: it goes nowhere by itself. */
    private var held by mutableStateOf(false)

    /** The moment shown is changing from frame to frame, by the replay or by a finger: the drawing in three dimensions is made the quick way. */
    val gliding: Boolean get() = playing || held
    private var unsaidMs = 0L

    /** How the trip was at the moment shown; null at rest, when the whole of it is drawn as if there were no replay. */
    fun scene(replay: TripReplay): TripScene? = if (playing || atMs > replay.startMs) replay.at(atMs) else null

    /** Plays, from the start again when it is at the end, or pauses. */
    fun toggle(replay: TripReplay) {
        if (playing) return pause()
        if (atMs >= replay.endMs) moveTo(replay.startMs)
        playing = true
    }

    fun pause() {
        playing = false
        held = false
        moveTo(atMs)
    }

    fun moveTo(ms: Int) {
        atMs = ms
        saidMs = ms
        unsaidMs = 0
    }

    /** Goes on by [ms] of the trip's own time, or back when that is less than 0, as far as its start and its end. */
    fun step(replay: TripReplay, ms: Int) {
        val whole = replay.startMs..replay.endMs
        moveTo((atMs.coerceIn(whole) + ms).coerceIn(whole))
    }

    /** A finger takes it to [ms]; if it was playing it goes on from there when the finger is up ([release]). */
    fun hold(ms: Int) {
        held = true
        moveTo(ms)
    }

    fun release() {
        held = false
    }

    /** Fingers may take it while [gestures] goes on. However that ends, none has it afterwards: of a gesture that is cut short nothing says that the finger was lifted, nor that it was lost. */
    suspend fun heldIn(gestures: suspend () -> Unit) {
        try {
            gestures()
        } finally {
            release()
        }
    }

    /** Goes on by [shownMs] of the screen's time, and stops at the end. */
    fun advance(replay: TripReplay, shownMs: Long) {
        if (!playing || held) return
        atMs = replay.after(atMs, shownMs, times)
        unsaidMs += shownMs
        if (atMs >= replay.endMs) pause() else if (unsaidMs >= SAID_MS) moveTo(atMs)
    }

    /** Goes on while it is not cancelled: from frame to frame, or, with the animations removed in Android ([smooth] false), by a jump each second, in which nothing glides. */
    suspend fun run(smooth: Boolean, replay: () -> TripReplay) {
        while (!smooth) {
            delay(JUMP_MS)
            advance(replay(), JUMP_MS)
        }
        var last = withFrameMillis { it }
        while (true) {
            withFrameMillis {
                advance(replay(), min(it - last, LONGEST_FRAME_MS))
                last = it
            }
        }
    }

    companion object {
        val TIMES = listOf(1, 10, 30, 60)
        const val JUMP_MS = 1_000L

        /** How far a screen reader takes it at a time. The bar by itself goes by a twentieth of the trip there: too far to say where to cut it. */
        const val STEP_MS = 10_000

        /** What is written changes no more often than this. */
        const val SAID_MS = 250L

        /** A frame that took longer (the phone was busy) does not make the bike jump. */
        const val LONGEST_FRAME_MS = 100L

        val Saver = listSaver<TripPlayer, Int>(save = { listOf(it.atMs, it.times) }, restore = { TripPlayer(it[0], it[1]) })
    }
}

/** Keeps [player] going while its page is seen; out of sight it pauses where it is. */
@Composable
internal fun TripPlaying(player: TripPlayer, replay: TripReplay) {
    val smooth = rememberAnimationsOn()
    // The trip being recorded is read again every ten seconds: the replay goes on with the new reading.
    val latest by rememberUpdatedState(replay)
    LaunchedEffect(player, player.playing, smooth) { if (player.playing) player.run(smooth) { latest } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    DisposableEffect(player) { onDispose(player::pause) }
}
