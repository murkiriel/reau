package com.reau.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.settings.FixedCrop
import com.reau.app.settings.REauSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** "Trocar o recorte automaticamente", in Ajustes > Avançado since 22/12/2026: a touch hands over that switch and nothing else, and it says so. */
@RunWith(AndroidJUnit4::class)
class AutoCropSwitchTest {
    @get:Rule val compose = createComposeRule()

    private val before = REauSettings(fixedCrop = FixedCrop.APPS)
    private var settings by mutableStateOf(before)

    @Test
    fun aTouchTurnsItOffAndOnAgainAndChangesNothingElse() {
        compose.setContent { SettingsScreen(settings, SettingsActions({ settings = it }, {}, {}, {})) }
        compose.openAdvanced()
        compose.onNodeWithTag("auto_crop").performScrollTo().assertIsOn().performClick()
        compose.onNodeWithTag("auto_crop").assertIsOff()
        assertEquals(before.copy(autoCrop = false).sanitized(), settings)
        compose.onNodeWithTag("auto_crop").performClick().assertIsOn()
        assertEquals("the crop chosen for when it is off is kept", before.sanitized(), settings)
    }
}
