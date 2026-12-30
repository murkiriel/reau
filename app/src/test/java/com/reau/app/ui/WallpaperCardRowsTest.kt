package com.reau.app.ui

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import com.reau.app.card.WallpaperProblem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The wallpaper's card, composed with the real [cardRows] and stand-ins that draw nothing: what comes and goes under the buttons must not compose the rows below them again. The group
 * calls its rows one after the other, each known by its place (the loop of [com.reau.app.ui.components.SettingsGroup], written here without what it draws).
 */
class WallpaperCardRowsTest {
    private class NoApplier : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }

    private var born = 0

    @Composable
    private fun Keeps(seen: MutableList<Int>) {
        seen.add(remember { ++born })
    }

    @Composable
    private fun Group(rows: List<@Composable () -> Unit>) {
        rows.forEach { it() }
    }

    @Test
    fun `the preview and the gallery are kept when the problem or the conversion comes and goes`() = runBlocking {
        val preview = mutableListOf<Int>()
        val gallery = mutableListOf<Int>()
        val said = mutableListOf<Pair<Int?, WallpaperProblem?>>()
        val shown = mutableStateOf<Pair<Int?, WallpaperProblem?>>(null to null)
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock + Job())
        val recomposer = Recomposer(scope.coroutineContext)
        val job = scope.launch { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(NoApplier(), recomposer)
        composition.setContent {
            val (converting, problem) = shown.value
            Group(cardRows(converting, problem, {}, { percent, found -> said.add(percent to found) }, listOf({ Keeps(preview) }, { Keeps(gallery) })))
        }
        val steps = listOf(null to WallpaperProblem.ORIGINAL_GONE, null to null, 10 to null, 10 to WallpaperProblem.ORIGINAL_GONE, null to null)
        var frame = 0L
        for (step in steps) {
            shown.value = step
            Snapshot.sendApplyNotifications()
            repeat(5) {
                clock.sendFrame(++frame)
                yield()
            }
        }
        composition.dispose()
        recomposer.cancel()
        job.cancel()
        assertEquals("the preview was composed again from nothing: $preview", 1, preview.toSet().size)
        assertEquals("the gallery was composed again from nothing: $gallery", 1, gallery.toSet().size)
        assertEquals("each step reached the notes", listOf(null to null) + steps, said)
    }
}
