package com.reau.app.card

import com.reau.app.card.motion.MotionLimits
import com.reau.app.card.motion.MotionPack
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * The clock of a moving picture: which picture of the pack is due, round and round at the pack's own pace, from the first (which whoever starts it has already shown). Time counts only while
 * [showing]. A pack with pictures closer than [MotionLimits.FRAME_MS] (made before, at 12 a second) is drawn at that step and skips the pictures in between, at the same speed. Late, it skips to the one that is due
 * and never piles up. [decode] may draw into the bitmap it was given back the last time.
 */
class MotionPlayback<B : Any>(
    private val showing: () -> Boolean,
    private val decode: (ByteArray, B?) -> B,
    private val draw: (B) -> Unit,
    private val clockMs: () -> Long,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    /** Called once, the first time the movement is on. */
    private val started: () -> Unit = {},
) {
    var drawn = 0
        private set
    var skipped = 0L
        private set
    private var spentMs = 0L
    private var begun = false

    /** The mean time a picture took to be read and drawn, in ms. */
    val meanMs: Long get() = if (drawn == 0) 0L else spentMs / drawn

    /** Runs until its coroutine is cancelled; whatever a picture throws ends it. */
    suspend fun play(reader: MotionPack.Reader) {
        val frameMs = reader.frameMs.toLong()
        // One look at each step of the stream: a picture it would not send is not read.
        val stepMs = maxOf(frameMs, MotionLimits.FRAME_MS.toLong())
        var shownMs = 0L
        var last: Long? = null
        var at = 0L
        var bitmap: B? = null
        while (currentCoroutineContext().isActive) {
            if (!showing()) {
                last = null
                pause(IDLE_MS)
                continue
            }
            if (!begun) {
                begun = true
                started()
            }
            val now = clockMs()
            last?.let { shownMs += now - it }
            last = now
            val due = shownMs / stepMs * stepMs / frameMs
            if (due > at) {
                skipped += due - at - 1
                at = due
                val picture = decode(reader.jpeg((due % reader.count).toInt()), bitmap)
                bitmap = picture
                draw(picture)
                drawn++
                spentMs += clockMs() - now
            }
            val nextMs = (shownMs / stepMs + 1) * stepMs
            pause((nextMs - shownMs - (clockMs() - now)).coerceAtLeast(1L))
        }
    }

    private companion object {
        /** How often the dash is asked whether it takes video again. */
        const val IDLE_MS = 500L
    }
}
