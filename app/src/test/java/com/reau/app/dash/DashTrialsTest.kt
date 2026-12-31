package com.reau.app.dash

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashTrialsTest {
    @After
    fun off() = DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    @Test
    fun `every trial is off until the rider turns it on, and only that one goes on`() {
        for (trial in DashTrial.entries) assertFalse(trial.key, DashTrials.on(trial))
        assertEquals(NoTimeTrial.AS_NOW, DashTrials.noTime)
        for (trial in DashTrial.entries) {
            DashTrials.apply(setOf(trial), NoTimeTrial.AS_NOW, debugBuild = true)
            assertEquals(listOf(trial), DashTrial.entries.filter { DashTrials.on(it) })
        }
    }

    @Test
    fun `a release takes none, and lets go of the ones that were on`() {
        DashTrials.apply(DashTrial.entries.toSet(), NoTimeTrial.DASHES, debugBuild = true)
        assertTrue(DashTrials.on(DashTrial.VIDEO_NUMBERS))
        DashTrials.apply(DashTrial.entries.toSet(), NoTimeTrial.DASHES, debugBuild = false)
        assertEquals("dash trials on: none", DashTrials.line())
        assertEquals(NoTimeTrial.AS_NOW, DashTrials.noTime)
    }

    @Test
    fun `the log says what is being tried, and the keys are all different`() {
        DashTrials.apply(setOf(DashTrial.SECOND_KEYFRAME, DashTrial.VIDEO_NUMBERS), NoTimeTrial.SPACES, debugBuild = true)
        assertEquals("dash trials on: trial_video_numbers trial_second_keyframe trial_no_time=spaces", DashTrials.line())
        assertEquals(DashTrial.entries.size, DashTrial.entries.map { it.key }.toSet().size)
    }
}
