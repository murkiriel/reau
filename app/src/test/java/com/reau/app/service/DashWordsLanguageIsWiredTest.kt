package com.reau.app.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The words drawn on the dash by [LiveSides] are in the language chosen in REau. On Android 10 to 12 only the screens' and the service's contexts have it (ProjectionService.getResources follows a
 * change with the projection on); the application's context keeps the phone's.
 */
class DashWordsLanguageIsWiredTest {
    private val live = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
    private val painter = File("src/main/java/com/reau/app/card/CardPainter.kt").readText()

    private fun has(text: String, source: String = live) = assertTrue(text, text in source)

    @Test
    fun `no word is read from the application's context`() {
        val fromApplication = live.lines().map { it.trim() }.filter { line ->
            Regex("""appContext\.(getString|getText|resources)|ActionEchoText\.\w+\(appContext|ProtocolText\.context\(appContext""").containsMatchIn(line)
        }
        assertEquals(emptyList<String>(), fromApplication)
    }

    @Test
    fun `the words come from the service's context`() {
        has("    private val textContext = context\n")
        has("badgeWaiting -> textContext.getString(R.string.waiting_badge)")
        has("badgeStale -> textContext.getString(R.string.stale_badge)")
        has("ActionEchoText.volumeCard(textContext, step.card)")
        has("lockNotice(textContext.getString(R.string.lock_pill_title), textContext.getString(R.string.lock_pill_hint))")
        has("textContext.getString(R.string.battery_pill_level, pct)")
        has("textContext.getString(if (plugged) R.string.battery_pill_hint_plugged else R.string.battery_pill_hint)")
        has("ActionEchoText.callWords(textContext)")
        has("CardFailed(textContext.getString(reason))")
    }

    @Test
    fun `the card drawn again while it runs takes its words from there too`() {
        has("Setup.cardPictures(appContext, slide, textContext)")
        has("Setup.cardPictures(appContext, id, textContext)")
        has("Setup.cardPictures(appContext, words = textContext)")
        assertEquals("every redraw says its words", 3, Regex("""Setup\.cardPictures\(""").findAll(live).count())
        has("CardPainter.of(kind, context, store, words)")
        has("legibility(words.getString(R.string.card_legibility_sample))", painter)
    }

    @Test
    fun `the phone's own country stays the phone's`() = has("NavUnits.phoneRegion(appContext)")
}
