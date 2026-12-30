package com.reau.app.settings

import com.reau.app.R
import com.reau.app.dash.video.VideoEncoder
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.stream.VideoLoop
import com.reau.app.ui.EncoderTexts
import com.reau.app.ui.encoderTexts
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The choice "Codificador de vídeo" ([REauSettings.videoEncoder]), a test of the encoder from 26/11/2026 and, since 03/12/2026 (the owner's decision), a setting of every build under
 * the lock mode, no longer experimental: the phone's own by default, kept on its own key, in the ride log's settings line, read when the video opens (nothing to restart for a
 * change), on the settings screen in the four languages. What each choice does to the
 * encoders is [com.reau.app.dash.video.VideoEncoderChoiceTest]'s.
 */
class VideoEncoderSettingTest {
    private val software = REauSettings.defaultsOf(debugBuild = false).copy(videoEncoder = VideoEncoder.SOFTWARE)

    @Test
    fun `it is the phone's own by default, on a new install, with nothing stored and after sanitizing`() {
        assertEquals(VideoEncoder.PHONE, REauSettings.defaultsOf(debugBuild = false).videoEncoder)
        assertEquals(VideoEncoder.PHONE, SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().videoEncoder)
        assertEquals(VideoEncoder.PHONE, REauSettings.defaultsOf(debugBuild = false).sanitized().videoEncoder)
        assertEquals("sanitizing does not take the rider's choice away", VideoEncoder.SOFTWARE, software.sanitized().videoEncoder)
    }

    @Test
    fun `the choice is stored under its own key by name and read back, both ways`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs, debugBuild = false).save(software)
        assertEquals("SOFTWARE", prefs.map["video_encoder"])
        assertEquals(VideoEncoder.SOFTWARE, SettingsStore(prefs, debugBuild = false).load().videoEncoder)
        SettingsStore(prefs, debugBuild = false).save(REauSettings.defaultsOf(debugBuild = false))
        assertEquals("PHONE", prefs.map["video_encoder"])
        assertEquals(VideoEncoder.PHONE, SettingsStore(prefs, debugBuild = false).load().videoEncoder)
    }

    @Test
    fun `a phone that stored the other settings but never this one, or a name that is no encoder, reads the phone's own`() {
        val older = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putInt("density", 200).putBoolean("pace_packets", false).apply() }
        assertEquals(VideoEncoder.PHONE, SettingsStore(older, debugBuild = false).load().videoEncoder)
        val odd = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putString("video_encoder", "HARDWARE_PLUS").apply() }
        assertEquals(VideoEncoder.PHONE, SettingsStore(odd, debugBuild = false).load().videoEncoder)
    }

    @Test
    fun `it does not touch the key of the other choices`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(software.copy(resumeAfterKill = true))
        assertEquals(true, prefs.map["resume_after_kill"])
    }

    @Test
    fun `the ride log's settings line says it, and a change of it is told`() {
        assertTrue("videoEncoder=PHONE" in SettingsInUse.line(REauSettings.defaultsOf(debugBuild = false)))
        assertTrue("videoEncoder=SOFTWARE" in SettingsInUse.line(software))
        assertEquals(listOf("videoEncoder: PHONE -> SOFTWARE"), REauSettings.defaultsOf(debugBuild = false).changesTo(software))
        assertTrue("videoEncoder" in SettingsInUse.LOGGED)
    }

    @Test
    fun `a change of it restarts nothing, the stream reads it when it opens`() {
        assertEquals(emptySet<LiveTuning.Step>(), LiveTuning.steps(REauSettings.defaultsOf(debugBuild = false), software))
        assertEquals(emptySet<LiveTuning.Step>(), LiveTuning.steps(software, REauSettings.defaultsOf(debugBuild = false)))
    }

    @Test
    fun `a stream started with the rider's settings takes the choice to its encoder`() {
        assertEquals(VideoEncoder.PHONE, VideoLoop.Settings().videoEncoder)
        assertEquals(VideoEncoder.PHONE, VideoLoop.Settings().withRider(REauSettings.defaultsOf(debugBuild = false)).videoEncoder)
        assertEquals(VideoEncoder.SOFTWARE, VideoLoop.Settings().withRider(software).videoEncoder)
        assertEquals("only the encoder changes: the pace, the ceiling and the picture are the same", VideoLoop.Settings().withRider(REauSettings.defaultsOf(debugBuild = false)).copy(videoEncoder = VideoEncoder.SOFTWARE), VideoLoop.Settings().withRider(software))
    }

    @Test
    fun `in every build the rider's choice is the encoder in force, all the way to the stream, a release as a debug build`() {
        // The owner's decision of 03/12/2026: no longer a tool of the dev build. What a release stores, reads, logs and builds the stream with is the rider's choice.
        assertEquals(VideoEncoder.SOFTWARE, software.sanitized(debugBuild = true).videoEncoder)
        assertEquals("a release keeps the choice too", VideoEncoder.SOFTWARE, software.sanitized(debugBuild = false).videoEncoder)
        assertEquals(VideoEncoder.PHONE, REauSettings.defaultsOf(debugBuild = false).sanitized(debugBuild = false).videoEncoder)
        assertEquals(VideoEncoder.SOFTWARE, VideoLoop.Settings().withRider(software).videoEncoder)
        assertEquals("what the stream is built with: the settings a release hands it", VideoEncoder.SOFTWARE, VideoLoop.Settings().withRider(software.sanitized(debugBuild = false)).videoEncoder)
        assertTrue("videoEncoder=SOFTWARE" in SettingsInUse.line(software.sanitized(debugBuild = false)))
        val stored = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putString("video_encoder", "SOFTWARE").apply() }
        assertEquals(VideoEncoder.SOFTWARE, SettingsStore(stored, debugBuild = false).load().sanitized(debugBuild = false).videoEncoder)
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("the stream asks for the stored choice, with no question of the build", "videoEncoder = rider.videoEncoder," in loop && "videoEncoderInUse" !in loop)
        val source = File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
        assertFalse("no \"in use\" function for the encoder any more", "fun videoEncoderInUse" in source)
        assertEquals("nothing of the stream changes with the build", VideoLoop.Settings().withRider(REauSettings.defaultsOf(debugBuild = false)), VideoLoop.Settings().withRider(REauSettings.defaultsOf(debugBuild = false).sanitized(debugBuild = false)))
    }

    @Test
    fun `the row is in the settings screen in every build, with no question of the build`() {
        val screenSource = File("src/main/java/com/reau/app/ui/SettingsScreenKeep.kt").readText()
        assertTrue(screenSource, "{ VideoEncoderChoice(s, change) }" in screenSource)
        assertFalse(screenSource, "BuildConfig" in screenSource)
        val noDashStop = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText()
        assertFalse("no row-or-none function for the encoder any more", "videoEncoderRow" in noDashStop || "debugBuild" in noDashStop.substringAfter("internal fun VideoEncoderChoice("))
    }

    @Test
    fun `its comment says the phone's own by default and that it counts from the next stream`() {
        val source = File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
        val doc = source.substringBefore("val videoEncoder: VideoEncoder = VideoEncoder.PHONE,").substringAfterLast("/**")
        assertTrue(doc, "The phone's own by default" in doc)
        assertTrue(doc, "next stream" in doc)
    }

    @Test
    fun `the choice is the second row of the section under the lock mode, with no now chip because it counts from the next stream`() {
        val screen = File("src/main/java/com/reau/app/ui/SettingsScreenKeep.kt").readText()
        assertTrue(screen, screen.indexOf("\"lock_mode\"") in 0 until screen.indexOf("{ VideoEncoderChoice(s, change) }"))
        val screenMain = File("src/main/java/com/reau/app/ui/SettingsScreen.kt").readText()
        assertFalse("it left the group \"No painel\"", "VideoEncoderChoice" in screenMain)
        val row = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText().substringAfter("internal fun VideoEncoderChoice(")
        assertTrue(row, "VideoEncoder.entries.map { stringResource(names.getValue(it)) to \"video_encoder_\${it.name}\" }," in row)
        assertTrue(row, "{ change(s.copy(videoEncoder = VideoEncoder.entries[it], videoEncoderMediaTekDefault = false)) }," in row)
        assertTrue(row, "tag = \"video_encoder\"," in row)
        assertTrue(row, "info = Info(stringResource(R.string.video_encoder_title), stringResource(texts.info))," in row)
        assertFalse("it does not apply at once", "now = true" in row)
        assertTrue(row, "val texts = encoderTexts(mediaTek, s.videoEncoder)" in row)
        assertTrue(row, "sub = stringResource(texts.sub)," in row)
        assertTrue(row, "subColor = if (texts.warns) MaterialTheme.colorScheme.error else null," in row)
        assertTrue(row, "mediaTek: Boolean = MediaTekPhone.currentKept(LocalContext.current)," in row)
    }

    @Test
    fun `on a MediaTek phone the long text recommends Android's software encoder, and with the phone's own chosen the line warns`() {
        val plain = encoderTexts(mediaTek = true, chosen = VideoEncoder.SOFTWARE)
        assertEquals(EncoderTexts(R.string.video_encoder_sub, R.string.video_encoder_info_mediatek, warns = false), plain)
        val warned = encoderTexts(mediaTek = true, chosen = VideoEncoder.PHONE)
        assertEquals(EncoderTexts(R.string.video_encoder_mediatek_warning, R.string.video_encoder_info_mediatek, warns = true), warned)
        for (chosen in VideoEncoder.entries) {
            val other = encoderTexts(mediaTek = false, chosen = chosen)
            assertEquals(EncoderTexts(R.string.video_encoder_sub, R.string.video_encoder_info, warns = false), other)
        }
    }

    @Test
    fun `the MediaTek texts are short, say which to use and what the other may do`() {
        for ((folder, software) in listOf("values" to "Android software", "values-pt" to "Software do Android")) {
            val info = string(folder, "video_encoder_info_mediatek")
            assertTrue(info, software == string(folder, "video_encoder_software") && software in info && "MediaTek" in info)
            assertTrue(info, info.split(Regex("\\s+")).size <= 100)
            assertTrue(info, info.split(Regex("\\.(\\s|$)")).filter { it.isNotBlank() }.size <= 3)
            assertTrue(folder, string(folder, "video_encoder_mediatek_warning").length <= 60)
        }
        assertTrue("may freeze" in string("values", "video_encoder_info_mediatek"))
        assertTrue("pode congelar" in string("values-pt", "video_encoder_info_mediatek"))
    }

    private fun string(folder: String, name: String) =
        Regex("""<string name="$name">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(File("src/main/res/$folder/strings.xml").readText())!!.groupValues[1]

    @Test
    fun `the texts are in the four languages and nothing says experimental or test any more`() {
        assertEquals("Video encoder", string("values", "video_encoder_title"))
        assertEquals("Codificador de vídeo", string("values-pt", "video_encoder_title"))
        assertEquals("Codificador de video", string("values-es", "video_encoder_title"))
        assertEquals("वीडियो एनकोडर", string("values-hi", "video_encoder_title"))
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            for (name in listOf("video_encoder_title", "video_encoder_sub", "video_encoder_info")) {
                assertFalse("$folder/$name is red", com.reau.app.ui.ExperimentalMark.marks(string(folder, name)))
                assertFalse("$folder/$name says it may go", Regex("(?i)may be removed|pode sair|puede salir|हट सकता").containsMatchIn(string(folder, name)))
            }
        }
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            for (name in listOf("video_encoder_sub", "video_encoder_phone", "video_encoder_software", "video_encoder_info")) {
                assertTrue("$folder/$name", string(folder, name).isNotBlank())
            }
            assertFalse("$folder: the line under the title is not itself marked", string(folder, "video_encoder_sub").contains("xperiment"))
        }
    }

    @Test
    fun `the long text says who makes the video, that the other one is Android's software, and that it counts from the next time the video opens`() {
        // 17/12/2026: the text no longer says "chip", "keyframes" or the processor, and no longer that the phone's own stays when it has no software encoder; it says who makes the video and when it counts.
        assertTrue(string("values", "video_encoder_info").let { "Android’s software" in it && "next time the video opens" in it })
        assertTrue(string("values-pt", "video_encoder_info").let { "software do Android" in it && "próxima vez que o vídeo abrir" in it })
        assertTrue(string("values-es", "video_encoder_info").let { "software de Android" in it && "próxima vez que se abra el video" in it })
        assertTrue(string("values-hi", "video_encoder_info").let { "Android का सॉफ़्टवेयर" in it && "अगली बार खुलने से लागू होता है" in it })
    }

    @Test
    fun `no text and no KDoc says as a fact that the software encoder makes smaller keyframes, which is what the test is for`() {
        // Review of 26/11/2026, S7: it was the hypothesis of the test, so "should" and "tends to", never "keeps" and "makes". Review of 03/12/2026, C1: the field showed it false on the MediaTek phone
        // (keyframes of 22 to 25 kB against 26.7 kB, the processor at 29 % against 28 %), so the long text said what the tests showed. Later that day, on a phone with another processor, the
        // software encoder made mean keyframes of 12.2 to 16.3 kB (max 32 to 43 kB) against 5.3 to 6.7 kB (max 8.5 to 12 kB) of the phone's own, with a similar processor (31 to 34 % of a core
        // against 26 to 36 %): the text now says the similar sizes only of the one MediaTek phone measured, and that on another processor the software one made keyframes 2 to 3 times larger.
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            assertFalse("$folder: the text of 17/12/2026 leaves the keyframes out", Regex("(?i)keyframe|quadros-chave|cuadros clave|कीफ़्रेम|คีย์เฟรม|fotogrammi chiave|images clés").containsMatchIn(string(folder, "video_encoder_info")))
            assertFalse("$folder: the similar sizes are no longer said of every phone", string(folder, "video_encoder_info").let { "in our tests" in it || "nos nossos testes" in it || "en nuestras pruebas" in it || "हमारे परीक्षणों में" in it })
        }
        val facts = listOf("keeps the bitrate steady", "mantém a taxa estável", "mantiene la tasa estable", "बिटरेट को स्थिर रखता है", "makes smaller keyframes", "faz quadros-chave menores",
            "hace cuadros clave más pequeños", "should keep the bitrate steady", "tends to make smaller keyframes", "deve manter a taxa estável", "costuma fazer quadros-chave menores",
            "debe mantener la tasa estable", "suele hacer cuadros clave más pequeños", "स्थिर रखना चाहिए", "आम तौर पर छोटे कीफ़्रेम", "more processor use", "mais uso do processador", "más uso del procesador")
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val info = string(folder, "video_encoder_info")
            for (fact in facts) assertFalse("$folder: $fact", fact in info)
        }
        val changelogs = mapOf(
            "CHANGELOG.md" to ("should keep a constant bitrate and tends to make smaller keyframes" to "makes much smaller keyframes"),
            "CHANGELOG.pt-br.md" to ("deve manter a taxa constante e costuma fazer quadros-chave menores" to "faz quadros-chave bem menores"),
            "CHANGELOG.es.md" to ("debe mantener la tasa constante y suele hacer fotogramas clave más pequeños" to "hace fotogramas clave mucho más pequeños"),
        )
        for ((name, pair) in changelogs) {
            val text = File("..", name).readText()
            assertTrue("$name says it as a hypothesis", pair.first in text)
            assertFalse("$name no longer says it as a fact", pair.second in text)
        }
        val kdoc = File("src/main/java/com/reau/app/dash/video/VideoEncoder.kt").readText()
        assertTrue(kdoc, "The hypothesis was that it keeps a constant bitrate and makes smaller" in kdoc && "refuted it" in kdoc && "(constant bitrate, small keyframes)" !in kdoc)
        assertFalse("the KDoc no longer says it as an expectation", "which should keep a constant bitrate and tends to make smaller keyframes" in kdoc)
        val settings = File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
        assertFalse("which keeps constant bitrate and makes small keyframes" in settings)
        assertFalse("the KDoc of the setting no longer repeats the hypothesis the field refuted", "should keep constant bitrate and tends to make smaller keyframes" in settings)
        assertTrue("the KDoc of the setting says what the test showed", "on the MediaTek phone measured it used about the same processor and made keyframes of similar size" in settings)
        assertTrue("the KDoc of the setting says what a phone with another processor showed", "on a phone with another processor (03/12/2026) it made keyframes 2 to 3 times larger" in settings)
    }
}
