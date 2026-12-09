package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WallpaperNoticeEpisodeTest {
    @Test
    fun `a problem is told once however many times the loop meets it`() {
        val episode = WallpaperNoticeEpisode()
        assertEquals(WallpaperProblem.MISSING, episode.after(WallpaperProblem.MISSING))
        repeat(5) { assertNull(episode.after(WallpaperProblem.MISSING)) }
    }

    @Test
    fun `a drawing that went well ends the episode, and the same problem after it is told again`() {
        val episode = WallpaperNoticeEpisode()
        episode.after(WallpaperProblem.TOO_SLOW)
        assertNull(episode.after(WallpaperProblem.TOO_SLOW))
        assertNull("nothing to tell of a drawing that went well", episode.after(null))
        assertEquals(WallpaperProblem.TOO_SLOW, episode.after(WallpaperProblem.TOO_SLOW))
    }

    @Test
    fun `another problem in the same episode is told`() {
        val episode = WallpaperNoticeEpisode()
        episode.after(WallpaperProblem.MISSING)
        assertEquals(WallpaperProblem.DRAW_FAILED, episode.after(WallpaperProblem.DRAW_FAILED))
        assertNull(episode.after(WallpaperProblem.DRAW_FAILED))
    }

    @Test
    fun `with no problem there is never anything to tell`() {
        val episode = WallpaperNoticeEpisode()
        repeat(3) { assertNull(episode.after(null)) }
    }
}
