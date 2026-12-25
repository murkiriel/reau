package com.reau.app.stream

import com.reau.app.dash.DashTrial
import com.reau.app.dash.DashTrials
import com.reau.app.dash.NoTimeTrial
import java.io.File
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [DashTrial.SECOND_KEYFRAME]: one more keyframe soon after a stream's first; off, none is ever asked for. */
class SecondKeyframeTrialTest {
    @After
    fun off() = DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    @Test
    fun `off, no keyframe is ever wanted`() {
        assertFalse(VideoTrials.now().secondKeyframe)
        val second = SecondKeyframe(on = false)
        repeat(3) { second.keyframeOut() }
        assertFalse(second.take())
    }

    @Test
    fun `on, one is wanted after the first keyframe and never again in the stream`() {
        DashTrials.apply(setOf(DashTrial.SECOND_KEYFRAME), NoTimeTrial.AS_NOW, debugBuild = true)
        assertTrue(VideoTrials.now().secondKeyframe)
        val second = SecondKeyframe(on = true)
        assertFalse("nothing before the first", second.take())
        second.keyframeOut()
        assertTrue(second.take())
        assertFalse(second.take())
        repeat(5) { second.keyframeOut() }
        assertFalse(second.take())
    }

    @Test
    fun `the loop counts its keyframes going out and asks at the poll, not under the gradual refresh`() {
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("secondKeyframe = SecondKeyframe(trials.secondKeyframe)" in loop)
        assertTrue("secondKeyframe.keyframeOut()" in loop)
        assertTrue("askForSecondKeyframe(g, SystemClock.elapsedRealtime())" in loop)
        assertTrue("if (!secondKeyframe.take() || running.gradualOn) return" in loop)
    }
}
