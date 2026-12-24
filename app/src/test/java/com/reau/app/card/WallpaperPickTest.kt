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

    private class Writing : WallpaperStore.Imaging {
        override fun keepOriginal(source: java.io.File, original: java.io.File): WallpaperStore.Imaging.Info {
            original.writeText("original of ${source.readText()}")
            return WallpaperStore.Imaging.Info("image/jpeg", 10, 10, 10, 10)
        }

        override fun drawFrame(original: java.io.File, frame: java.io.File, params: WallpaperParams) = frame.writeText("frame of ${original.readText()}")
    }

    @get:org.junit.Rule val tmp = org.junit.rules.TemporaryFolder()

    @Test
    fun `a provider given up as slow does not take the place of the picture when it wakes up, by the choice or by the carrying over`() {
        val store = WallpaperStore(java.io.File(tmp.root, "w"), Writing())
        store.import({ java.io.ByteArrayInputStream("kept".toByteArray()) })
        val release = java.util.concurrent.CountDownLatch(1)
        val blocked = {
            object : java.io.InputStream() {
                override fun read(): Int = -1
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    // A read that an interrupt does not end, as a provider's is not.
                    while (true) {
                        try {
                            release.await()
                            return -1
                        } catch (e: InterruptedException) {
                            continue
                        }
                    }
                }
            }
        }
        val outcome = WallpaperPick.importBounded(store, 100, blocked)
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.CHOICE_TOO_SLOW), outcome)
        release.countDown()
        Thread.sleep(300)
        assertEquals("the one given up did not replace it", "original of kept", store.originalFile.readText())
    }

    @Test
    fun `a choice that is slow does not give up a newer one`() {
        val store = WallpaperStore(java.io.File(tmp.root, "w2"), Writing())
        val slowRelease = java.util.concurrent.CountDownLatch(1)
        val blocked = {
            object : java.io.InputStream() {
                override fun read(): Int = -1
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    // A read that an interrupt does not end, as a provider's is not.
                    while (true) {
                        try {
                            slowRelease.await()
                            return -1
                        } catch (e: InterruptedException) {
                            continue
                        }
                    }
                }
            }
        }
        var newer: WallpaperStore.Outcome? = null
        val slowRun = Thread { WallpaperPick.importBounded(store, 400, blocked) }.apply { start() }
        Thread.sleep(100)
        // The newer choice is still being read when the slow one is given up (at 400 ms): its own wait is longer.
        val newerSource = {
            object : java.io.InputStream() {
                private val data = java.io.ByteArrayInputStream("newer".toByteArray())
                private var waited = false
                override fun read(): Int = -1
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (!waited) { waited = true; Thread.sleep(700) }
                    return data.read(b, off, len)
                }
            }
        }
        val other = Thread { newer = WallpaperPick.importBounded(store, 5_000, newerSource) }.apply { start() }
        other.join(3_000)
        slowRun.join(3_000)
        slowRelease.countDown()
        assertEquals(WallpaperStore.Outcome.Done, newer)
        assertEquals("original of newer", store.originalFile.readText())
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
