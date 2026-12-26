package com.reau.app.stream

import com.reau.app.settings.REauSettings
import com.reau.app.settings.VideoPace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * The navigation did not move with the pace of 6 fps outside it (26/12/2026): long seeded rides with the navigation's screen alone (cool and hot, with and without a route) give what the governor of BEFORE that change
 * gave. The digests below were recorded from that code (the commit before), never from the one under test.
 *
 * In REau's pace the whole trace is the same, to the letter. In the Original one the decisions (the pace, the bitrate, a new encoder, the lines of the log other than the 5 s window) are the same; what differs is how the
 * keyframe of each second is made: the encoder, built for 4, can now be fed 6 on a light screen, so it is asked for a longer interval and the loop asks for the keyframes by the clock, in the navigation too.
 */
class NavOnlyUnchangedTest {
    private fun config(pace: VideoPace, name: String): GovernorConfig {
        val s = VideoLoop.Settings().withRider(REauSettings(videoPace = pace).sanitized(debugBuild = false))
        return GovernorConfig(name, s.ceilingFps, s.bitrateBps, s.keyframeSec, s.lightScreenFps, s.profileBFps)
    }

    private val reau = config(VideoPace.REAU, "REau")

    // What a phone hot at the start of the stream gets in REau's pace: the encoder built for 4.
    private val reauHot = reau.copy(name = "REau, hot at the start", ceilingFps = 4)
    private val original = config(VideoPace.ORIGINAL, "Original")

    private fun navOnly(seed: Int): List<Step> =
        GovernorSequences.of(seed).map { if (it is Step.Poll) Step.Poll(it.scene.copy(menu = false)) else it }

    private fun traces(c: GovernorConfig): List<String> = (1..SEEDS).flatMap { GovernorTrace.record(c, navOnly(it)) }

    /** The decisions alone: no keyframe request, no window line, no stats and none of the values the video loop reads of the encoder's keyframes. */
    private fun decisions(c: GovernorConfig): List<String> = traces(c).mapNotNull { line ->
        val said = line.substring(minOf(line.length, TIME_COLUMN))
        if (said.startsWith("pace=") || said.startsWith("bitrate=") || said.startsWith("rebuild(") || (said.startsWith("log: ") && GovernorTrace.WINDOW_LINE !in said)) line.take(TIME_COLUMN) + said else null
    }

    private fun digest(lines: List<String>): String =
        MessageDigest.getInstance("SHA-256").digest(lines.joinToString("\n").toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    @Test
    fun `the rides have the heat, the route and no route, and the profiles really move in them`() {
        val scenes = (1..SEEDS).flatMap { navOnly(it) }.filterIsInstance<Step.Poll>().map { it.scene }
        assertTrue(scenes.none { it.menu })
        assertTrue(scenes.any { it.thermalStatus >= 3 } && scenes.any { it.thermalStatus == 0 })
        assertTrue(scenes.any { it.route == null } && scenes.any { it.route != null })
        val said = traces(reau)
        assertTrue(said.any { "nav profile: FULL -> REDUCED" in it } && said.any { "nav profile: REDUCED -> FULL" in it })
    }

    @Test
    fun `REau's navigation is the same to the letter, cool or hot at the start`() {
        assertEquals(REAU_DIGEST, digest(traces(reau)))
        assertEquals(REAU_HOT_DIGEST, digest(traces(reauHot)))
    }

    @Test
    fun `the Original's navigation decides the same pace and bitrate and builds no encoder`() {
        assertEquals(ORIGINAL_DIGEST, digest(decisions(original)))
    }

    private companion object {
        const val SEEDS = 40
        const val TIME_COLUMN = 9
        const val REAU_DIGEST = "20ef5c35d7e06a8146d237a080516e562f80ac82aabb2db284f367a227366cef"
        const val REAU_HOT_DIGEST = "71bc0ece498e5d57c6d692ca6dbe5aae314e884f90cb608596adc5399a41064c"
        const val ORIGINAL_DIGEST = "a589638bc9972a3b254fc9e5ad61f3c48142be77f22263d9e840bb496ae078ac"
    }
}
