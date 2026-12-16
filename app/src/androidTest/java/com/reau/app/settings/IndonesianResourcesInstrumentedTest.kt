package com.reau.app.settings

import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.R
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Indonesian on the real resources: the folder is `values-in` (the old code that Android's own Locale answers), and the system finds it for the Locale "in" as well as for the one the
 * BCP 47 tag "id" makes (which is what [AppLanguage.ID] and LocaleManager use), the way it does when the rider picks the language.
 */
@RunWith(AndroidJUnit4::class)
class IndonesianResourcesInstrumentedTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext

    /** The Locale of the old code: the constructor that made it is deprecated, the builder is not (and Android keeps "in" as the language). */
    private val oldIn: Locale = Locale.Builder().setLanguage("in").build()

    private fun inLocale(locale: Locale) = target.createConfigurationContext(Configuration(target.resources.configuration).also { it.setLocales(LocaleList(locale)) })

    @Test
    fun theOldLocaleInFindsTheIndonesianTexts() {
        val context = inLocale(oldIn)
        assertEquals("Otomatis", context.getString(R.string.language_auto))
        assertNotEquals(inLocale(Locale.ENGLISH).getString(R.string.action_start), context.getString(R.string.action_start))
    }

    @Test
    fun theBcp47TagIdFindsTheIndonesianTexts() {
        val context = inLocale(Locale.forLanguageTag("id"))
        assertEquals("Otomatis", context.getString(R.string.language_auto))
        assertEquals(inLocale(oldIn).getString(R.string.action_start), context.getString(R.string.action_start))
    }

    @Test
    fun theTagTheAppStoresIsTheSameLocaleAsTheOldCode() {
        val stored = Locale.forLanguageTag(AppLanguage.ID.tag)
        assertEquals(inLocale(oldIn).getString(R.string.language_auto), inLocale(stored).getString(R.string.language_auto))
        // And what the system reports back, as a tag, is read as Indonesian by the app.
        assertEquals(AppLanguage.ID, AppLanguages.fromTag(stored.toLanguageTag()))
        assertEquals(AppLanguage.ID, AppLanguages.fromTag(oldIn.language))
    }
}
