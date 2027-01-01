package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** REau's animations go on whatever the phone's animation scales say (the owner, 01/01/2027); what a phone does with them is in the androidTest of the same name. */
class FullMotionTest {
    private val main = File("src/main/java/com/reau/app")

    @Test
    fun `it is the pace of the animations as they were made`() = assertEquals(1f, FullMotion.scaleFactor, 0f)

    @Test
    fun `the app's window has it before its first screen`() {
        assertTrue("        setMovingContent { AppContent() }\n" in File(main, "MainActivity.kt").readText())
        assertTrue("AndroidUiDispatcher.CurrentThread + FullMotion, lifecycle)\n    setContent(content = content)\n" in File(main, "ui/FullMotion.kt").readText())
    }

    @Test
    fun `nothing asks Android whether it may move`() {
        val asks = Regex("""ANIMATOR_DURATION_SCALE|TRANSITION_ANIMATION_SCALE|areAnimatorsEnabled|getDurationScale""")
        assertEquals(emptyList<String>(), main.walk().filter { it.extension == "kt" && asks.containsMatchIn(it.readText().lines().filterNot { line -> line.trim().startsWith("*") }.joinToString("\n")) }.map { it.name }.toList())
    }
}
