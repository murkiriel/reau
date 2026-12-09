package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WallpaperNoticeEpisodeTest {
    private val both = listOf("a", "b")

    @Test
    fun `a problem of a slide is told once however many times the loop meets it`() {
        val episode = WallpaperNoticeEpisode()
        assertEquals(WallpaperProblem.MISSING, episode.after("a", WallpaperProblem.MISSING, both))
        repeat(5) { assertNull(episode.after("a", WallpaperProblem.MISSING, both)) }
    }

    @Test
    fun `a broken slide and a good one over many rounds are told once, not at every round`() {
        val episode = WallpaperNoticeEpisode()
        val told = mutableListOf<WallpaperProblem>()
        repeat(10) {
            episode.after("a", WallpaperProblem.NOT_READABLE, both)?.let { told += it }
            assertNull("a good slide has nothing to tell", episode.after("b", null, both))
        }
        assertEquals(listOf(WallpaperProblem.NOT_READABLE), told)
    }

    @Test
    fun `the same slide drawing well ends its episode, and the same problem after it is told again`() {
        val episode = WallpaperNoticeEpisode()
        episode.after("a", WallpaperProblem.TOO_SLOW, both)
        assertNull(episode.after("a", WallpaperProblem.TOO_SLOW, both))
        assertNull("nothing to tell of a drawing that went well", episode.after("a", null, both))
        assertEquals(WallpaperProblem.TOO_SLOW, episode.after("a", WallpaperProblem.TOO_SLOW, both))
    }

    @Test
    fun `a slide that is no longer in the list is told again when it comes back`() {
        val episode = WallpaperNoticeEpisode()
        episode.after("a", WallpaperProblem.MISSING, both)
        assertNull(episode.after("b", null, listOf("b")))
        assertEquals(WallpaperProblem.MISSING, episode.after("a", WallpaperProblem.MISSING, both))
    }

    @Test
    fun `another problem of the same slide, and the same problem of another slide, are told`() {
        val episode = WallpaperNoticeEpisode()
        episode.after("a", WallpaperProblem.MISSING, both)
        assertEquals(WallpaperProblem.DRAW_FAILED, episode.after("a", WallpaperProblem.DRAW_FAILED, both))
        assertNull(episode.after("a", WallpaperProblem.DRAW_FAILED, both))
        assertEquals(WallpaperProblem.DRAW_FAILED, episode.after("b", WallpaperProblem.DRAW_FAILED, both))
    }

    @Test
    fun `with no problem there is never anything to tell`() {
        val episode = WallpaperNoticeEpisode()
        repeat(3) { assertNull(episode.after("a", null, both)) }
    }
}
