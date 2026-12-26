package com.reau.app.service

import com.reau.app.card.CardShow
import com.reau.app.card.MotionPlayback
import com.reau.app.card.motion.MotionPack
import com.reau.app.util.FailureText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * The movement of the wallpaper's picture on the dash: one at a time, on a coroutine of its own. [source] gives the pictures of the picture named, [draw]
 * puts one on the dash under the turn of its movement, which [stop] gives up before anything else is drawn. A picture that fails ends the movement, said once, and [still] puts the still one back.
 * The ride log gets no name and no address.
 */
@Suppress("LongParameterList") // the sides of one movement, each given by the test or the live sides
internal class WallpaperMovie<B : Any>(
    private val scope: CoroutineScope,
    private val source: (id: String) -> File?,
    private val showing: () -> Boolean,
    private val decode: (ByteArray, B?) -> B,
    private val draw: (B, CardShow.Turn) -> Unit,
    private val still: (id: String, CardShow.Turn) -> Unit,
    /** The pace the stream to the dash really has, in frames a second; null when it cannot be told. */
    private val streamFps: () -> Int?,
    private val log: (String) -> Unit,
    private val warn: (String) -> Unit,
    private val clockMs: () -> Long,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private class Playing(val id: String, val turn: CardShow.Turn, var job: Job? = null) {
        @Volatile var lapMs: Long? = null
    }

    private var current: Playing? = null

    /** The movement of the picture [id] begins, from its first picture (which is the one on the dash). */
    @Synchronized
    fun play(id: String) {
        stop()
        val playing = Playing(id, CardShow.Turn())
        current = playing
        playing.job = scope.launch { run(playing) }
    }

    /** No movement from now on: nothing of it is drawn after this returns. The picture that was moving, or null. */
    @Synchronized
    fun stop(): String? = current?.let {
        current = null
        it.turn.abandon()
        it.job?.cancel()
        it.id
    }

    /** How long one round of the picture [id] takes while it is the one moving; null when it is not, or its movement failed. */
    @Synchronized
    fun lapMs(id: String): Long? = current?.takeIf { it.id == id }?.lapMs

    @Suppress("TooGenericExceptionCaught") // whatever a file or a decoder throws ends the movement, never the projection
    private suspend fun run(playing: Playing) {
        var playback: MotionPlayback<B>? = null
        var began = false
        try {
            val file = source(playing.id) ?: return
            MotionPack.Reader(file).use { reader ->
                playing.lapMs = reader.count.toLong() * reader.frameMs
                val clock = MotionPlayback(showing, decode, { draw(it, playing.turn) }, clockMs, pause) {
                    began = true
                    log(
                        "the moving wallpaper starts: ${reader.count} pictures, ${reader.count * reader.frameMs} ms, ${file.length() / 1024} KiB, " +
                            "it asks ${"%.1f".format(java.util.Locale.US, 1000.0 / reader.frameMs)} fps, the stream runs at ${streamFps() ?: "?"} fps",
                    )
                }
                playback = clock
                clock.play(reader)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(playing, e)
        } catch (e: OutOfMemoryError) {
            failed(playing, e)
        } finally {
            playback?.takeIf { began }?.let {
                log("the moving wallpaper stops: ${it.drawn} pictures drawn, ${it.skipped} skipped, ${it.meanMs} ms a picture")
            }
        }
    }

    private fun failed(playing: Playing, e: Throwable) {
        // A movement that failed holds no slide back.
        playing.lapMs = null
        warn("the moving wallpaper failed, the still picture stays: ${FailureText.of(e)}")
        runCatching { still(playing.id, playing.turn) }
    }
}
