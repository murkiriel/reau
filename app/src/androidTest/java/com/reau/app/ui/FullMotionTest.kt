package com.reau.app.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.window.Dialog
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.SystemChanges
import com.reau.app.TestDevice
import java.util.Collections
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** With the phone's animations off, an endless animation still goes on in REau's window and in a dialog of it. */
@RunWith(AndroidJUnit4::class)
class FullMotionTest {
    private val page = Collections.synchronizedSet(mutableSetOf<Float>())
    private val dialog = Collections.synchronizedSet(mutableSetOf<Float>())

    @After
    fun back() = SystemChanges.undoAll()

    @Composable
    private fun Moving(seen: MutableSet<Float>) {
        val at = rememberInfiniteTransition(label = "t").animateFloat(0f, 1f, infiniteRepeatable(tween(1_000, easing = LinearEasing)), label = "t").value
        SideEffect { seen += at }
        Text("$at")
    }

    @Test
    fun itGoesOnWithThePhonesAnimationsOff() {
        assumeTrue("changes a setting of the phone", TestDevice.mayChangeTheSystem)
        SystemChanges.animations(false)
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.setContent {
                    Moving(page)
                    Dialog({}) { Moving(dialog) }
                }
            }
            Thread.sleep(3_000)
        }
        for (seen in listOf(page, dialog)) assertTrue("${seen.size} steps", seen.count { it > 0.05f && it < 0.95f } > 5)
    }
}
