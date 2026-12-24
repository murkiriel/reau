package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/**
 * The voice in the headset with a false speech engine and a false audio focus: the focus is asked for before a phrase and given back after it
 * (whatever came of it), the switch off says and asks nothing, a voice that is not ready or lacks the language costs a line in the log and nothing
 * else, and the engine is made at the first phrase and let go with the projection.
 */
class RiderVoiceTest {
    private val events = mutableListOf<String>()
    private val log = mutableListOf<String>()
    private var now = 1_000L
    private var switchOn = true
    private var focusGranted = true
    private var made = 0
    private var failToMake = false
    private var engineAnswersAtOnce: Pair<Boolean, String?>? = null
    private val engines = mutableListOf<FakeEngine>()

    /** Says nothing: keeps the phrase and its `done` until the test ends it. */
    private inner class FakeEngine : SpeechEngine {
        val spoken = mutableListOf<Pair<String, Locale>>()
        val english = mutableListOf<() -> String>()
        val pending = mutableListOf<(Boolean, String?) -> Unit>()
        var shutdowns = 0
        var finishAtOnce: Pair<Boolean, String?>? = null

        override fun speak(text: String, locale: Locale, english: () -> String, done: (said: Boolean, why: String?) -> Unit) {
            events += "speak"
            spoken += text to locale
            this.english += english
            val answer = finishAtOnce
            if (answer != null) done(answer.first, answer.second) else pending += done
        }

        override fun shutdown() {
            shutdowns++
            events += "shutdown"
        }
    }

    private val focus = object : FocusPort {
        var requests = 0
        var abandons = 0
        override fun request(): Boolean {
            requests++
            events += "focus"
            return focusGranted
        }

        override fun abandon() {
            abandons++
            events += "abandon"
        }
    }

    private fun voice(locale: Locale = Locale.forLanguageTag("pt-BR")) = RiderVoice(
        enabled = { switchOn },
        words = { cue -> "words of $cue" },
        englishWords = { cue -> "english words of $cue" },
        locale = { locale },
        engineFactory = {
            made++
            if (failToMake) throw IllegalStateException("no engine")
            FakeEngine().also { it.finishAtOnce = engineAnswersAtOnce; engines += it }
        },
        focus = focus,
        clockMs = { now },
        log = { log += it },
    )

    @Test
    fun `the focus is asked for before the phrase and given back after it ends`() {
        val v = voice()
        v.say(VoiceCue.DASH_GONE)
        assertEquals("the focus is held while the phrase is said", listOf("focus", "speak"), events)
        engines.single().pending.single().invoke(true, null)
        assertEquals(listOf("focus", "speak", "abandon"), events)
        assertEquals(1 to 1, focus.requests to focus.abandons)
    }

    @Test
    fun `a phrase really said is a line in the log, and one not said is not`() {
        val v = voice()
        v.say(VoiceCue.APP_BACK)
        assertEquals("nothing is written while the phrase is being said", emptyList<String>(), log)
        engines.single().pending.removeAt(0).invoke(true, null)
        assertEquals(listOf("voice: APP_BACK said"), log)
        now += 5_000
        v.say(VoiceCue.PHONE_HOT)
        engines.single().pending.removeAt(0).invoke(false, "the speech engine is not ready")
        assertEquals("a phrase that could not be said has its own line, not the said one", 2, log.size)
        assertTrue(log.toString(), "PHONE_HOT not said" in log[1])
    }

    @Test
    fun `the app being back is said in the words of its cue, and with the switch off it is silent and writes nothing`() {
        val v = voice()
        v.say(VoiceCue.APP_BACK)
        assertEquals(listOf("words of APP_BACK"), engines.single().spoken.map { it.first })
        switchOn = false
        now += 120_000
        events.clear()
        log.clear()
        v.say(VoiceCue.APP_BACK)
        assertTrue("the rider's switch is the rider's: $events", events.isEmpty())
        assertTrue(log.toString(), log.isEmpty())
    }

    @Test
    fun `the phrase is the words of the cue in the language of the app`() {
        val v = voice(Locale.forLanguageTag("es"))
        v.say(VoiceCue.WIFI_OFF)
        assertEquals(listOf("words of WIFI_OFF" to Locale.forLanguageTag("es")), engines.single().spoken)
    }

    @Test
    fun `with the switch off nothing is asked of the audio or the engine, not even to make it`() {
        switchOn = false
        val v = voice()
        for (cue in VoiceCue.entries) v.say(cue)
        assertTrue("events $events", events.isEmpty())
        assertEquals(0, made)
        assertEquals(0, focus.requests)
        assertTrue("a silent switch writes nothing: $log", log.isEmpty())
    }

    @Test
    fun `the switch is read at each phrase`() {
        val v = voice()
        switchOn = false
        v.say(VoiceCue.PHONE_HOT)
        assertEquals(0, made)
        switchOn = true
        v.say(VoiceCue.PHONE_HOT)
        assertEquals(1, engines.single().spoken.size)
    }

    @Test
    fun `an engine that is not ready is a line in the log and the focus given back, no more`() {
        val v = voice()
        v.say(VoiceCue.DASH_GONE)
        engines.single().pending.single().invoke(false, "the speech engine is not ready")
        assertEquals(listOf("focus", "speak", "abandon"), events)
        assertTrue(log.toString(), log.any { "DASH_GONE not said" in it && "not ready" in it })
    }

    @Test
    fun `a voice that lacks the language of the app is a line in the log and the next phrase may try again`() {
        val v = voice()
        v.say(VoiceCue.WIFI_OFF)
        engines.single().pending.single().invoke(false, "the voice lacks the language pt-BR")
        assertTrue(log.toString(), log.any { "lacks the language" in it })
        // Not said, so the minute does not hold the phrase back: the voice may have been installed meanwhile.
        v.say(VoiceCue.WIFI_OFF)
        assertEquals(2, engines.single().spoken.size)
    }

    @Test
    fun `an engine that fails at once is the same, the focus given back and the reason in the log`() {
        engineAnswersAtOnce = false to "the speech engine refused the phrase"
        val v = voice()
        v.say(VoiceCue.PHONE_HOT)
        assertEquals(listOf("focus", "speak", "abandon"), events)
        assertTrue(log.toString(), log.any { "PHONE_HOT not said" in it && "refused the phrase" in it })
    }

    @Test
    fun `an engine that cannot even be made costs the phrase only`() {
        failToMake = true
        val v = voice()
        v.say(VoiceCue.PHONE_HOT)
        assertEquals(listOf("focus", "abandon"), events)
        assertTrue(log.toString(), log.any { "IllegalStateException" in it })
    }

    @Test
    fun `a focus Android refuses, a call for one, keeps the phrase back`() {
        focusGranted = false
        val v = voice()
        v.say(VoiceCue.DASH_GONE)
        assertEquals(0, made)
        assertEquals(listOf("focus"), events)
        assertTrue(log.toString(), log.any { "refused the audio focus" in it })
    }

    @Test
    fun `the same phrase is not said again within the minute, and is after it`() {
        val v = voice()
        v.say(VoiceCue.PHONE_HOT)
        engines.single().pending.removeAt(0).invoke(true, null)
        now += 59_999
        v.say(VoiceCue.PHONE_HOT)
        assertEquals(1, engines.single().spoken.size)
        assertTrue(log.toString(), log.any { "PHONE_HOT not said (REPEATED)" in it })
        now += 1
        v.say(VoiceCue.PHONE_HOT)
        assertEquals(2, engines.single().spoken.size)
    }

    @Test
    fun `the dash being back is said only after its going was said`() {
        val v = voice()
        v.say(VoiceCue.DASH_BACK)
        assertEquals(0, made)
        v.say(VoiceCue.DASH_GONE)
        engines.single().pending.removeAt(0).invoke(true, null)
        now += 5_000
        v.say(VoiceCue.DASH_BACK)
        assertEquals(listOf("words of DASH_GONE", "words of DASH_BACK"), engines.single().spoken.map { it.first })
    }

    @Test
    fun `a going that could not be said does not make its return worth saying`() {
        val v = voice()
        v.say(VoiceCue.DASH_GONE)
        engines.single().pending.removeAt(0).invoke(false, "the speech engine is not ready")
        now += 5_000
        v.say(VoiceCue.DASH_BACK)
        assertEquals(1, engines.single().spoken.size)
    }

    @Test
    fun `one phrase at a time, and one whose end never comes is given up after a while`() {
        val v = voice()
        v.say(VoiceCue.DASH_GONE)
        now += 1_000
        v.say(VoiceCue.WIFI_OFF)
        assertEquals("the second waits for no one: it is dropped", 1, engines.single().spoken.size)
        assertEquals(1, focus.requests)
        val lost = engines.single().pending.removeAt(0)
        now += RiderVoice.MAX_SPEECH_MS
        v.say(VoiceCue.WIFI_OFF)
        assertEquals(2, engines.single().spoken.size)
        // The end of the phrase given up comes late: it is none of the new phrase's business.
        val abandonsBefore = focus.abandons
        lost.invoke(true, null)
        assertEquals(abandonsBefore, focus.abandons)
        assertFalse(events.last() == "abandon")
    }

    @Test
    fun `the engine is made once, at the first phrase, and let go with the projection`() {
        val v = voice()
        assertEquals(0, made)
        v.say(VoiceCue.WIFI_OFF)
        engines.single().pending.removeAt(0).invoke(true, null)
        now += 120_000
        v.say(VoiceCue.PHONE_HOT)
        assertEquals("the same engine", 1, made)
        engines.single().pending.removeAt(0).invoke(true, null)
        events.clear()
        v.release()
        assertEquals(1, engines.single().shutdowns)
        assertEquals("the focus is let go too", listOf("shutdown", "abandon"), events)
    }

    @Test
    fun `the next projection starts clean, with a new engine and nothing remembered`() {
        val v = voice()
        v.say(VoiceCue.DASH_GONE)
        engines.single().pending.removeAt(0).invoke(true, null)
        v.release()
        now += 1_000
        v.say(VoiceCue.DASH_BACK)
        assertEquals("no going was said in this projection", 1, made)
        v.say(VoiceCue.DASH_GONE)
        assertEquals(2, made)
        assertEquals("the minute does not carry over", 1, engines.last().spoken.size)
    }

    @Test
    fun `releasing a voice that never spoke does nothing but give the focus back`() {
        val v = voice()
        v.release()
        assertEquals(0, made)
        assertEquals(listOf("abandon"), events)
    }

    @Test
    fun `a projection that ends while the engine tells its start failed leaves nobody waiting`() {
        val engineLock = Any() // Android's: held while the start is told, and asked for by the shutdown
        val told = CountDownLatch(1)
        val leaving = CountDownLatch(1)
        lateinit var startFailed: () -> Unit
        val engine = object : SpeechEngine {
            override fun speak(text: String, locale: Locale, english: () -> String, done: (said: Boolean, why: String?) -> Unit) {
                startFailed = { done(false, "the speech engine is not ready") }
            }

            override fun shutdown() {
                leaving.countDown()
                synchronized(engineLock) { events += "shutdown" }
            }
        }
        val v = RiderVoice({ switchOn }, { "words" }, { "words" }, { Locale.ENGLISH }, { engine }, focus, { now }, { log += it })
        v.say(VoiceCue.DASH_GONE)

        val mainThread = thread(isDaemon = true) {
            synchronized(engineLock) {
                told.countDown()
                leaving.await()
                startFailed()
            }
        }
        told.await()
        val release = thread(isDaemon = true) { v.release() }
        release.join(5_000)
        mainThread.join(5_000)

        assertFalse("the end of the projection is stuck", release.isAlive)
        assertFalse("the main thread is stuck", mainThread.isAlive)
        assertTrue("$events", "shutdown" in events)
    }

    // ── a voice that lacks the language of the app: the English words, in English ──

    private val asked = mutableListOf<Locale>()
    private fun pick(vararg has: Locale) = phraseFor("words", Locale.forLanguageTag("pt-BR"), { "english words" }) { asked += it; it in has }

    @Test
    fun `with the language of the app the phrase is as before, and English is not even asked for`() {
        var read = false
        val phrase = phraseFor("words", Locale.forLanguageTag("pt-BR"), { read = true; "english words" }) { asked += it; true }
        assertEquals(Phrase("words", Locale.forLanguageTag("pt-BR")), phrase)
        assertEquals(listOf(Locale.forLanguageTag("pt-BR")), asked)
        assertFalse(read)
    }

    @Test
    fun `without it the English words are said in English, not the app's words`() {
        assertEquals(Phrase("english words", Locale.ENGLISH), pick(Locale.ENGLISH))
        assertEquals("the app's first, then English, which stays set", listOf(Locale.forLanguageTag("pt-BR"), Locale.ENGLISH), asked)
    }

    @Test
    fun `without English either nothing is said`() {
        assertEquals(null, pick())
    }

    @Test
    fun `the engine is given the English words of the cue, and the log says when they were the ones said`() {
        val v = voice()
        v.say(VoiceCue.PHONE_HOT)
        assertEquals("english words of PHONE_HOT", engines.single().english.single()())
        engines.single().pending.single().invoke(true, "in English, the voice lacks the language pt-BR")
        assertEquals(listOf("voice: PHONE_HOT said (in English, the voice lacks the language pt-BR)"), log)
    }

    @Test
    fun `the service takes the English words from the English resources, and the engine chooses by what the voice has`() {
        val service = java.io.File("src/main/java/com/reau/app/service/ProjectionService.kt").readText()
        assertTrue("englishWords = { cue -> englishString(this, VoiceWords.of(cue)) }," in service)
        val android = java.io.File("src/main/java/com/reau/app/service/RiderVoiceAndroid.kt").readText()
        assertTrue("english.setLocales(LocaleList(Locale.ENGLISH))" in android)
        assertTrue("return base.createConfigurationContext(english).getString(id)" in android)
        assertTrue("phraseFor(asked.text, asked.locale, asked.english)" in android)
        assertTrue("language != TextToSpeech.LANG_MISSING_DATA && language != TextToSpeech.LANG_NOT_SUPPORTED" in android)
        assertTrue("engine.speak(phrase.text, " in android)
        assertTrue("toSay?.let { w -> engine?.let { say(it, w) } }" in android)
    }
}
