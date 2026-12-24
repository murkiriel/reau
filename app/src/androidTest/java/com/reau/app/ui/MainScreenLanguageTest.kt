package com.reau.app.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.R
import com.reau.app.service.Projection
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/**
 * A change of language while the main screen is open (16/12/2026: French to Italian by the per-app language, the status redrew in Italian
 * and the line under it stayed in French until the app was reopened). The change is made as Android makes it: a new LocalConfiguration, and
 * the same Resources object updated in place; both the status and its line must come out in the new language.
 */
@RunWith(AndroidJUnit4::class)
class MainScreenLanguageTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun written(locale: Locale, id: Int): String =
        context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(locale) }).getString(id)

    @Suppress("DEPRECATION") // updateConfiguration is what the platform does to the activity's Resources, in place
    private fun show(locale: () -> Locale, state: MainUiState) {
        compose.setContent {
            val config = Configuration(context.resources.configuration).apply { setLocale(locale()) }
            val resources = remember { Resources(context.assets, context.resources.displayMetrics, Configuration(config)) }
            resources.updateConfiguration(config, context.resources.displayMetrics)
            CompositionLocalProvider(LocalContext provides context, LocalResources provides resources, LocalConfiguration provides config) {
                MainScreen(state, {}, {}, {})
            }
        }
    }

    @Test
    fun theLineUnderTheStatusFollowsAChangeOfLanguageMadeWhileTheScreenIsOpen() {
        var locale by mutableStateOf(Locale.FRENCH)
        val sub = R.string.sub_stopped
        assertNotEquals("the two languages say it differently", written(Locale.FRENCH, sub), written(Locale.ITALIAN, sub))
        show({ locale }, MainUiState(Projection()))
        compose.onNodeWithTag("status_sub").performScrollTo().assertTextEquals(written(Locale.FRENCH, sub))
        locale = Locale.ITALIAN
        compose.waitForIdle()
        compose.onNodeWithTag("status").assertTextEquals(written(Locale.ITALIAN, R.string.status_stopped))
        compose.onNodeWithTag("status_sub").assertTextEquals(written(Locale.ITALIAN, sub))
        locale = Locale.FRENCH
        compose.waitForIdle()
        compose.onNodeWithTag("status_sub").assertTextEquals(written(Locale.FRENCH, sub))
    }
}
