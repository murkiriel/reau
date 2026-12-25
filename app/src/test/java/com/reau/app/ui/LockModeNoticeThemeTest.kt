package com.reau.app.ui

import android.content.res.Configuration
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import com.reau.app.ui.theme.LocalREauNight
import com.reau.app.ui.theme.REauDark
import com.reau.app.ui.theme.REauLight
import com.reau.app.ui.theme.REauTypography
import com.reau.app.ui.theme.ScriptResources
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The lock mode's notice is drawn outside every screen's theme, so it brings REau's own: composed for real (Compose's runtime without its UI, so the window of the
 * dialog itself is left to the device test), what is read inside it is REau's scheme of the rider's "Tema", and the dialog is drawn inside it.
 */
class LockModeNoticeThemeTest {
    private fun themed(night: Boolean?): Pair<ColorScheme, Typography> {
        val recomposer = Recomposer(EmptyCoroutineContext)
        val applier = object : AbstractApplier<Unit>(Unit) {
            override fun insertTopDown(index: Int, instance: Unit) = Unit
            override fun insertBottomUp(index: Int, instance: Unit) = Unit
            override fun remove(index: Int, count: Int) = Unit
            override fun move(from: Int, to: Int, count: Int) = Unit
            override fun onClear() = Unit
        }
        val composition = Composition(applier, recomposer)
        var seen: Pair<ColorScheme, Typography>? = null
        val read = @androidx.compose.runtime.Composable {
            LockModeNoticeTheme { seen = MaterialTheme.colorScheme to MaterialTheme.typography }
        }
        composition.setContent {
            // The theme asks the texts' resources for their script (REauScript): here, a language written as drawn.
            CompositionLocalProvider(LocalConfiguration provides Configuration(), LocalResources provides ScriptResources(0)) {
                if (night == null) read() else CompositionLocalProvider(LocalREauNight provides night) { read() }
            }
        }
        composition.dispose()
        recomposer.cancel()
        return seen!!
    }

    @Test
    fun `the box is REau's in the dark theme and in the light one`() {
        for ((night, scheme) in listOf(true to REauDark, false to REauLight)) {
            val (colors, type) = themed(night)
            assertEquals("the box, night=$night", scheme.surfaceContainer, colors.surfaceContainer)
            assertEquals("the icon and the buttons", scheme.primary, colors.primary)
            assertEquals("the title", scheme.onSurface, colors.onSurface)
            assertEquals("the text", scheme.onSurfaceVariant, colors.onSurfaceVariant)
            assertSame(REauTypography, type)
        }
        assertEquals("dark when nobody says, as the app", REauDark.surfaceContainer, themed(null).first.surfaceContainer)
    }

    @Test
    fun `the dialog and its colours are inside that theme`() {
        val src = File("src").takeIf { it.isDirectory } ?: File("app/src")
        val dialog = File(src, "main/java/com/reau/app/ui/LockModeNoticeLook.kt").readText().substringAfter("internal fun LockModeNoticeDialog(")
        assertTrue(dialog.substringBefore("\n").endsWith("= LockModeNoticeTheme {"))
        assertTrue(dialog.contains("val colors = MaterialTheme.colorScheme"))
        assertTrue(dialog.contains("containerColor = colors.surfaceContainer"))
    }
}
