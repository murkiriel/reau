package com.reau.app.card

import com.reau.app.settings.REauSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperPickTest {
    @Test
    fun `a picture taken becomes the rider's own and clears what was said`() {
        for (before in listOf(null, REauSettings.DEFAULT_CARD, REauSettings.OWN_CARD)) {
            assertEquals(WallpaperPick.Applied(REauSettings.OWN_CARD, null), WallpaperPick.applied(WallpaperStore.Outcome.Done, before))
        }
    }

    @Test
    fun `a picture that was not taken leaves the settings as they were and says why`() {
        for (before in listOf(null, REauSettings.DEFAULT_CARD, REauSettings.OWN_CARD)) {
            assertEquals(
                WallpaperPick.Applied(before, WallpaperProblem.UNSUPPORTED),
                WallpaperPick.applied(WallpaperStore.Outcome.Failed(WallpaperProblem.UNSUPPORTED), before),
            )
        }
    }

    @Test
    fun `a choice that was passed by while it was read changes nothing`() {
        assertEquals(WallpaperPick.Applied(REauSettings.DEFAULT_CARD, null), WallpaperPick.applied(WallpaperStore.Outcome.Superseded, REauSettings.DEFAULT_CARD))
    }

    @Test
    fun `a provider that stalls ends the choice in a choice too slow, and does not hold the caller`() {
        val started = System.nanoTime()
        val outcome = WallpaperPick.bounded(100) { Thread.sleep(5_000); WallpaperStore.Outcome.Done }
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.CHOICE_TOO_SLOW), outcome)
        assertEquals("waited for no more than a moment", true, (System.nanoTime() - started) / 1_000_000 < 2_000)
    }

    @Test
    fun `an exception that gets out is the problem it says`() {
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ACCESS), WallpaperPick.bounded(1_000) { throw SecurityException("no") })
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NOT_READABLE), WallpaperPick.bounded(1_000) { error("odd") })
    }

    @Test
    fun `an outcome that arrives in time is passed on`() {
        val failed = WallpaperStore.Outcome.Failed(WallpaperProblem.TOO_BIG)
        assertEquals(failed, WallpaperPick.bounded(1_000) { failed })
        assertEquals(WallpaperStore.Outcome.Done, WallpaperPick.bounded(1_000) { WallpaperStore.Outcome.Done })
    }
}
