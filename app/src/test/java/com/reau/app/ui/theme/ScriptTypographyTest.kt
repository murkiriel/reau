package com.reau.app.ui.theme

import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.reau.app.settings.AppLanguage
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The texts' resources as the theme sees them: the one integer it asks for. [script] changes in place, as the activity's own Resources does. */
@Suppress("DEPRECATION")
class ScriptResources(var script: Int) : Resources(null, null, null) {
    override fun getInteger(id: Int): Int = script
}

/**
 * The type by the script of the texts, in the ten languages of the app: Thai and Hindi take no space between the letters, Korean breaks its lines between words,
 * and the other seven are exactly as drawn. The theme is composed for real, with each language's own resource file.
 */
class ScriptTypographyTest {
    private val res = (File("src/main/res").takeIf { it.isDirectory } ?: File("app/src/main/res"))

    private fun folder(language: AppLanguage) = when (language) {
        AppLanguage.EN -> "values"
        AppLanguage.ID -> "values-in"
        else -> "values-" + language.tag.substringBefore('-')
    }

    /** The integer of the language's folder, or the default folder's when it has none, as Android resolves it. */
    private fun scriptOf(language: AppLanguage): Int {
        val file = File(res, folder(language) + "/typography.xml").takeIf { it.isFile } ?: File(res, "values/typography.xml")
        return Regex("""<integer name="script_typography">(\d)</integer>""").find(file.readText())!!.groupValues[1].toInt()
    }

    private val languages = AppLanguage.entries - AppLanguage.AUTO
    private val asWritten = listOf(AppLanguage.PT, AppLanguage.EN, AppLanguage.ES, AppLanguage.IT, AppLanguage.DE, AppLanguage.FR, AppLanguage.ID)

    private class Seen(val type: Typography, val mono: TextStyle, val compact: TextStyle, val bridge: TextUnit, val lock: TextUnit)

    private fun styles(t: Typography) = listOf(
        t.displayLarge, t.displayMedium, t.displaySmall, t.headlineLarge, t.headlineMedium, t.headlineSmall, t.titleLarge, t.titleMedium, t.titleSmall,
        t.bodyLarge, t.bodyMedium, t.bodySmall, t.labelLarge, t.labelMedium, t.labelSmall,
    )

    /** Composes the theme in [first], then changes the language in place to each of [then]; returns what a screen read under each. */
    private fun themed(first: AppLanguage, vararg then: AppLanguage): List<Seen> = runBlocking {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val running = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val applier = object : AbstractApplier<Unit>(Unit) {
            override fun insertTopDown(index: Int, instance: Unit) = Unit
            override fun insertBottomUp(index: Int, instance: Unit) = Unit
            override fun remove(index: Int, count: Int) = Unit
            override fun move(from: Int, to: Int, count: Int) = Unit
            override fun onClear() = Unit
        }
        val resources = ScriptResources(scriptOf(first))
        val configuration = mutableStateOf(Configuration(), neverEqualPolicy())
        var seen: Seen? = null
        val composition = Composition(applier, recomposer)
        composition.setContent {
            CompositionLocalProvider(LocalConfiguration provides configuration.value, LocalResources provides resources) {
                REauTheme(dark = true) {
                    seen = Seen(MaterialTheme.typography, REauMono, REauMonoCompact, reauTracking(0.16.em), reauTracking(1.sp))
                }
            }
        }
        val all = mutableListOf(seen!!)
        for (language in then) {
            resources.script = scriptOf(language)
            configuration.value = configuration.value
            Snapshot.sendApplyNotifications()
            repeat(5) { yield(); clock.sendFrame(0L) }
            all += seen!!
        }
        composition.dispose()
        recomposer.cancel()
        running.cancel()
        all
    }

    private fun assertAsDrawn(name: String, s: Seen) {
        assertSame(name, REauTypography, s.type)
        assertSame(name, REauMonoAsWritten, s.mono)
        assertEquals(name, REauMonoAsWritten.copy(lineHeight = 16.sp), s.compact)
        assertEquals(name, 0.16.em, s.bridge)
        assertEquals(name, 1.sp, s.lock)
    }

    private fun assertUntracked(name: String, s: Seen) {
        assertEquals(name, 0.em, s.type.labelMedium.letterSpacing)
        assertEquals(name, 0.em, s.type.labelSmall.letterSpacing)
        assertEquals(name, 0.em, s.bridge)
        assertEquals(name, 0.em, s.lock)
        // Nothing else of the type moves.
        val expected = styles(REauTypography).toMutableList()
        expected[13] = expected[13].copy(letterSpacing = 0.em)
        expected[14] = expected[14].copy(letterSpacing = 0.em)
        assertEquals(name, expected, styles(s.type))
        assertSame(name, REauMonoAsWritten, s.mono)
    }

    private fun assertKeepsWords(name: String, s: Seen) {
        val breaking = LineBreak.Simple.copy(wordBreak = LineBreak.WordBreak.Phrase)
        val drawn = styles(REauTypography)
        for ((i, style) in (styles(s.type) + s.mono + s.compact).withIndex()) {
            assertEquals("$name, style $i", breaking, style.lineBreak)
            assertEquals("$name, style $i", LocaleList("ko-KR"), style.localeList)
        }
        // Sizes and spacing stay.
        assertEquals(name, drawn.map { it.letterSpacing to it.fontSize }, styles(s.type).map { it.letterSpacing to it.fontSize })
        assertEquals(name, 0.16.em, s.bridge)
        assertEquals(name, 1.sp, s.lock)
    }

    private fun assertFor(language: AppLanguage, s: Seen) = when (language) {
        AppLanguage.TH, AppLanguage.HI -> assertUntracked(language.name, s)
        AppLanguage.KO -> assertKeepsWords(language.name, s)
        else -> assertAsDrawn(language.name, s)
    }

    @Test
    fun `the ten languages are the seven as drawn, the two without spacing and Korean`() {
        assertEquals(10, languages.size)
        assertEquals(languages.toSet(), (asWritten + AppLanguage.TH + AppLanguage.HI + AppLanguage.KO).toSet())
        for (language in languages) assertTrue("${language.name}: no folder of texts", File(res, folder(language) + "/strings.xml").isFile)
    }

    @Test
    fun `each language gets its own type`() {
        for (language in languages) assertFor(language, themed(language).single())
    }

    @Test
    fun `a change of language counts at once, with the screens open`() {
        val path = arrayOf(AppLanguage.TH, AppLanguage.KO, AppLanguage.HI, AppLanguage.EN, AppLanguage.KO, AppLanguage.PT)
        val seen = themed(AppLanguage.PT, *path)
        for ((language, s) in (listOf(AppLanguage.PT) + path).zip(seen)) assertFor(language, s)
    }

    @Test
    fun `no screen sets a letter spacing that the script cannot take back`() {
        val main = File(res.parentFile, "java/com/reau/app")
        val loose = main.walk().filter { it.extension == "kt" && it.name != "Type.kt" && it.name != "SeasonGlyphs.kt" } // the latter draws the Latin name
            .flatMap { file -> file.readLines().filter { "letterSpacing" in it && "letterSpacing = reauTracking(" !in it }.map { "${file.name}: ${it.trim()}" } }
            .toList()
        assertEquals(emptyList<String>(), loose)
    }
}
