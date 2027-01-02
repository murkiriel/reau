package com.reau.app.ui

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import java.io.File
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The heart's beat, composed for real (Compose's runtime without its UI, frames sent by hand, as the Molecule library does): [rememberHeartScale] goes from the `LaunchedEffect` through
 * [nextFrameMs] to the scale that the icon's layer reads, with the system's animation scale at 0, with a policy of the kind a test rule installs (here it passes the frame on) and
 * without it; and, with `beating` false (the lock mode's screen is over the main screen, which stays composed), it asks for no frame at all.
 */
class HeartBeatWiringTest {
    private class Beat(val scales: List<Float>, val asked: Int, val awaiting: Boolean)

    /** What a test sees of a composed heart: the frame clock it sends frames with, the scale the layer would read, and how many frames were asked as infinite ones. */
    private class Heart(val clock: BroadcastFrameClock, val read: () -> Float, val asked: () -> Int) {
        private var now = 0L

        /** Sends one frame of 16 ms to the composition and answers the scale after it. */
        fun frame(): Float {
            now += 16_000_000L
            clock.sendFrame(now)
            return read()
        }
    }

    /** Composes `rememberHeartScale(beating())` (the runtime without its UI), runs [body] with it, and takes everything down. */
    private fun <R> composed(beating: () -> Boolean, animationScale: Float = 1f, withPolicy: Boolean = true, body: (Heart) -> R): R = runBlocking {
        val clock = BroadcastFrameClock()
        var asked = 0
        val policy = object : InfiniteAnimationPolicy {
            override suspend fun <R> onInfiniteOperation(block: suspend () -> R): R {
                asked++
                return block()
            }
        }
        val scale = object : MotionDurationScale {
            override val scaleFactor: Float = animationScale
        }
        val context = Dispatchers.Unconfined + clock + scale + (if (withPolicy) policy else kotlin.coroutines.EmptyCoroutineContext)
        val recomposer = Recomposer(context)
        val loop = launch(context, start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val applier = object : AbstractApplier<Unit>(Unit) {
            override fun insertTopDown(index: Int, instance: Unit) = Unit
            override fun insertBottomUp(index: Int, instance: Unit) = Unit
            override fun remove(index: Int, count: Int) = Unit
            override fun move(from: Int, to: Int, count: Int) = Unit
            override fun onClear() = Unit
        }
        val composition = Composition(applier, recomposer)
        var read: () -> Float = { -1f }
        composition.setContent { read = rememberHeartScale(beating()) }
        try {
            body(Heart(clock, { read() }, { asked }))
        } finally {
            composition.dispose()
            recomposer.cancel()
            loop.cancelAndJoin()
        }
    }

    private fun drive(beating: Boolean, frames: Int = 40, animationScale: Float = 1f, withPolicy: Boolean = true): Beat =
        composed({ beating }, animationScale, withPolicy) { heart ->
            val seen = List(frames) { heart.frame() }
            Beat(seen, heart.asked(), heart.clock.hasAwaiters)
        }

    /** The scale stays for the frames between two turns of [CalmLoop]: only its changes are looked at. */
    private fun tops(read: List<Float>) = read.filterIndexed { i, it -> i == 0 || it != read[i - 1] }.let { scales -> topsOf(scales) }

    private fun topsOf(scales: List<Float>) = scales.indices.filter { i -> i > 0 && i < scales.size - 1 && scales[i] > scales[i - 1] && scales[i] >= scales[i + 1] && scales[i] > 1.02f }

    @Test
    fun `composed, the heart beats through the effect and the frames up to the scale the layer reads`() {
        val beat = drive(beating = true)
        assertEquals("it starts at rest", 1f, beat.scales.first(), 0.001f)
        assertEquals("the first top is 10%", 1.10f, beat.scales.max(), 0.01f)
        assertEquals("two tops in a beat: ${beat.scales}", 2, tops(beat.scales).size)
        assertEquals("and it is back at rest when the beat ends", 1f, beat.scales.last(), 0f)
        assertTrue("the frames were asked as infinite ones: ${beat.asked}", beat.asked > 30)
    }

    @Test
    fun `it beats the same with the animation scale at 0 and with no policy of a test rule`() {
        val normal = drive(beating = true)
        assertEquals("remove animations: the same beat", normal.scales, drive(beating = true, animationScale = 0f).scales)
        assertEquals("with no policy: the same beat, a plain frame", normal.scales, drive(beating = true, withPolicy = false).scales)
        assertEquals(0, drive(beating = true, withPolicy = false).asked)
    }

    @Test
    fun `with the lock mode's screen over the main screen the heart is still and asks for no frame`() {
        val covered = drive(beating = false)
        assertTrue("still: ${covered.scales}", covered.scales.all { it == 1f })
        assertEquals("no frame asked", 0, covered.asked)
        assertFalse("and none waiting for the next one", covered.awaiting)
    }

    @Test
    fun `the beat stops in the middle when the lock mode's screen comes and begins again when it leaves`() {
        val beating = mutableStateOf(true)
        composed({ beating.value }) { heart ->
            // It beats: a few frames, and the scale is above 1.
            val rising = List(8) { heart.frame() }
            assertTrue("it beats: $rising", rising.max() > 1.03f)
            assertTrue("in the middle of the beat, with frames being asked: ${heart.asked()}", heart.asked() > 0 && heart.clock.hasAwaiters)
            // The cover comes in the middle of the beat: the next frame puts the heart back at 1 and the loop is gone.
            beating.value = false
            Snapshot.sendApplyNotifications()
            assertEquals("back at rest at once", 1f, heart.frame(), 0f)
            assertFalse("no frame awaited by the beat", heart.clock.hasAwaiters)
            val askedWhenCovered = heart.asked()
            repeat(5) { assertEquals(1f, heart.frame(), 0f) }
            assertEquals("no frame asked while it is covered", askedWhenCovered, heart.asked())
            assertFalse(heart.clock.hasAwaiters)
            // The cover goes: it begins again, from the start of a beat.
            beating.value = true
            Snapshot.sendApplyNotifications()
            val again = List(12) { heart.frame() }
            assertTrue("it beats again: $again", again.max() > 1.03f)
            assertTrue("and asks for frames again", heart.asked() > askedWhenCovered)
        }
    }

    @Test
    fun `the main screen tells the heart when the lock mode's screen covers it, and the activity gives it the mode's state`() {
        val src = File("src").takeIf { it.isDirectory } ?: File("app/src")
        val screen = File(src, "main/java/com/reau/app/ui/MainScreen.kt").readText()
        val activity = File(src, "main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue(screen.contains("startAction = { DonateAction(beating = !extras.screenCovered, PodLook.podSide(p, state.podInUse)) }"))
        assertTrue("the lock mode's own state, which is a Compose state the screen follows", activity.contains("screenCovered = lockMode.active"))
        assertTrue(File(src, "main/java/com/reau/app/ui/ScreenLockMode.kt").readText().contains("var active by mutableStateOf(false)"))
        val sheet = File(src, "main/java/com/reau/app/ui/DonateSheet.kt").readText()
        assertTrue(sheet.contains("LaunchedEffect(beating) {"))
        assertTrue("the lambda is remembered, so it is the same one at each recomposition", sheet.contains("return remember { { scale.floatValue } }"))
    }
}
