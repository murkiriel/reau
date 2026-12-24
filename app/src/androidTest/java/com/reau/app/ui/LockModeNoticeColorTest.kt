package com.reau.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.data.LockModeNotice.Kind
import com.reau.app.ui.theme.LocalREauNight
import com.reau.app.ui.theme.REauDark
import com.reau.app.ui.theme.REauLight
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The lock mode's notice as the activity hosts it, with no screen's theme around it: its box is REau's, in both themes. Written for a device; not run in the unit build. */
@RunWith(AndroidJUnit4::class)
class LockModeNoticeColorTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theBoxTakesTheColourOfTheRidersTheme() {
        val night = mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalREauNight provides night.value) { LockModeNoticeDialog(Kind.HOW, listed = false) {} }
        }
        for ((dark, scheme) in listOf(true to REauDark, false to REauLight)) {
            night.value = dark
            compose.waitForIdle()
            val box = compose.onNodeWithTag("lock_notice_how").captureToImage().toPixelMap()
            // A point of the box's own padding, clear of the rounded corner, the icon and the words.
            assertEquals("night=$dark", scheme.surfaceContainer.toArgb(), box[box.width / 2, 4].toArgb())
        }
    }
}
