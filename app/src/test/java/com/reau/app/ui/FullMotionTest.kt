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
    fun `the process has it before its first window, once`() {
        assertTrue("    private fun create() {\n        runCatching { com.reau.app.ui.FullMotion.everywhere() }\n" in File(main, "REauApp.kt").readText())
        assertTrue("createLifecycleAwareWindowRecomposer(AndroidUiDispatcher.CurrentThread + FullMotion) }" in File(main, "ui/FullMotion.kt").readText())
        assertEquals(listOf("REauApp.kt"), main.walk().filter { it.extension == "kt" && "FullMotion.everywhere()" in it.readText() }.map { it.name }.toList())
    }

    @Test
    fun `nothing of any screen moves under the lock mode`() {
        assertTrue("com.reau.app.ui.components.LocalScreenCovered provides lockMode.active," in File(main, "MainActivity.kt").readText())
        assertEquals("one place says it, for every screen", listOf("MainActivity.kt"), main.walk().filter { it.extension == "kt" && "LocalScreenCovered provides" in it.readText() }.map { it.name }.toList())
        for (file in listOf("ui/components/Basics.kt", "ui/components/Bridge.kt")) assertTrue(file, "if (kind == StatusKind.CONNECTING && !LocalScreenCovered.current) {" in File(main, file).readText())
        assertTrue("LaunchedEffect(image, version, lifecycle, covered) {\n        if (covered) return@LaunchedEffect\n" in File(main, "ui/WallpaperScreen.kt").readText())
        assertTrue("if (player.playing && !covered) player.run { latest }" in File(main, "ui/TripPlayer.kt").readText())
        assertTrue("    LocalScreenCovered.current -> FULL_ALPHA\n" in File(main, "ui/ServerBadge.kt").readText())
    }

    @Test
    fun `nothing asks Android whether it may move`() {
        val asks = Regex("""ANIMATOR_DURATION_SCALE|TRANSITION_ANIMATION_SCALE|areAnimatorsEnabled|getDurationScale""")
        assertEquals(emptyList<String>(), main.walk().filter { it.extension == "kt" && asks.containsMatchIn(it.readText().lines().filterNot { line -> line.trim().startsWith("*") }.joinToString("\n")) }.map { it.name }.toList())
    }
}
