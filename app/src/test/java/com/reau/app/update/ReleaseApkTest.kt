package com.reau.app.update

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.settings.HomeCardsStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The direct download (07/12/2026): which file of a release is the APK ([ReleaseApk.chooseApk]), which address may be opened ([ReleaseApk.apkUrlOf], malicious ones among them),
 * what is kept of it and what the card, the notice and the line do with it. REau itself downloads nothing: the browser opens the address.
 */
class ReleaseApkTest {
    private fun url(tag: String, name: String) = "https://github.com/Murkiriel/reau/releases/download/$tag/$name"
    private fun asset(tag: String, name: String) = ReleaseApk.Asset(name, url(tag, name))
    private fun page(tag: String) = "https://github.com/Murkiriel/reau/releases/tag/$tag"
    private fun latest(tag: String, assets: List<ReleaseApk.Asset>) = ReleaseCheck.fromFields(tag, page(tag), assets) as ReleaseCheck.Result.Latest

    // ── the owner's name in any case (GitHub answers `murkiriel/reau` since December 2026) ──

    @Test
    fun `GitHub answering the owner in small letters still gives the APK, of the published app and of the test build, and the page is kept as it came`() {
        val small = "https://github.com/murkiriel/reau/releases/download/v0.5.0/REau.apk"
        assertEquals(small, latest("v0.5.0", listOf(ReleaseApk.Asset("REau.apk", small))).apkUrl)
        val dev = "https://github.com/murkiriel/reau/releases/download/dev-build/REau-Dev.apk"
        assertEquals(dev, ReleaseApk.chooseApk("dev-build", listOf(ReleaseApk.Asset("REau-Dev.apk", dev, "REau-Dev.apk (0123abcd)")), dev = true))
        assertEquals(dev, UpdateCard.safeApk("dev-build", dev))
        // the test build's pre-release exactly as GitHub gives it now: the Download and its own page, not the fallback page
        val answer = DevRelease.fromRelease(
            DevRelease.Entry("dev-build", "https://github.com/murkiriel/reau/releases/tag/dev-build", true, false, listOf(ReleaseApk.Asset("REau-Dev.apk", dev, "REau-Dev.apk (892152ce)"))),
        ) as ReleaseCheck.Result.Latest
        assertEquals(dev, answer.apkUrl)
        assertEquals("https://github.com/murkiriel/reau/releases/tag/dev-build", answer.pageUrl)
        val smallPage = "https://github.com/murkiriel/reau/releases/tag/v0.5.0"
        assertEquals(smallPage, (ReleaseCheck.fromFields("v0.5.0", smallPage, emptyList()) as ReleaseCheck.Result.Latest).pageUrl)
        assertEquals(smallPage, UpdateCard.safePage(smallPage))
        assertEquals("https://github.com/MURKIRIEL/REAU/releases/download/v0.5.0/REau.apk", ReleaseApk.apkUrlOf("v0.5.0", "https://github.com/MURKIRIEL/REAU/releases/download/v0.5.0/REau.apk"))
        // only the owner and the repository: the address's own start and the rest of the path are as they always were
        assertNull(ReleaseApk.apkUrlOf("v0.5.0", "https://GITHUB.com/murkiriel/reau/releases/download/v0.5.0/REau.apk"))
    }

    @Test
    fun `any case of the owner is still only the project's own, and a look-alike letter, another owner or repository, another tag or its case are refused`() {
        // the Kelvin sign (U+212A) lower-cases to k: as an ASCII-only comparison it is not the k of Murkiriel
        assertNull(ReleaseApk.apkUrlOf("v0.5.0", "https://github.com/Mur\u212Airiel/reau/releases/download/v0.5.0/REau.apk"))
        assertFalse(ReleaseApk.isOwn("https://github.com/Mur\u212Airiel/reau/releases/tag/v0.5.0"))
        assertNull(ReleaseApk.apkUrlOf("v0.5.0", "https://github.com/murkiriel2/reau/releases/download/v0.5.0/REau.apk"))
        assertNull(ReleaseApk.apkUrlOf("v0.5.0", "https://github.com/murkiriel/reau2/releases/download/v0.5.0/REau.apk"))
        assertNull(ReleaseApk.apkUrlOf("v0.5.0", "https://github.com/murkiriel/reau/releases/download/v0.4.1/REau.apk"))
        // no tag at all between the downloads and the file's name: not this release's, of the published app or of the test build
        assertNull(ReleaseApk.apkUrlOf("v0.5.0", "https://github.com/murkiriel/reau/releases/download/REau.apk"))
        assertNull(ReleaseApk.apkUrlOf("v0.5.0", "https://github.com/Murkiriel/reau/releases/download/REau.apk"))
        assertNull(ReleaseApk.apkUrlOf("dev-build", "https://github.com/murkiriel/reau/releases/download/REau-Dev.apk"))
        assertNull(ReleaseApk.chooseApk("dev-build", listOf(ReleaseApk.Asset("REau-Dev.apk", "https://github.com/murkiriel/reau/releases/download/REau-Dev.apk")), dev = true))
        assertNull(ReleaseApk.apkUrlOf("v0.5.0", "https://github.com/murkiriel/reau/releases/download/V0.5.0/REau.apk"))
        assertNull(ReleaseApk.apkUrlOf("v0.5.0", "http://github.com/murkiriel/reau/releases/download/v0.5.0/REau.apk"))
        assertNull(ReleaseApk.apkUrlOf("v0.5.0", "https://github.com/murkiriel/reau/releases/download/v0.5.0/../REau.apk"))
        assertFalse(ReleaseApk.isOwn("https://github.com/murkiriel/rea"))
        assertEquals("https://github.com/Murkiriel/reau/releases", UpdateCard.safePage("https://github.com/Mur\u212Airiel/reau/releases/tag/v0.5.0"))
    }

    @Test
    fun `a page of the project is https, github dot com and this repository, however the owner and repository are written`() {
        for (page in listOf(
            "https://github.com/Murkiriel/reau/releases/tag/v0.5.0",
            "https://github.com/murkiriel/reau/releases/tag/v0.5.0",
            "https://github.com/MurKiriel/REau/releases/tag/v0.5.0",
            "https://github.com/murkiriel/reau/releases/tag/dev-build",
            "https://github.com/murkiriel/reau/releases",
        )) {
            assertTrue(page, ReleaseApk.isOwn(page))
            assertEquals(page, UpdateCard.safePage(page))
        }
    }

    @Test
    fun `a look-alike or an address a browser would take elsewhere is not the project's page`() {
        val project = "https://github.com/murkiriel/reau/"
        for (page in listOf(
            "http://github.com/murkiriel/reau/releases",
            "https://www.github.com/murkiriel/reau/releases",
            "https://github.com.evil.example/murkiriel/reau/releases",
            "https://github.com@evil.example/murkiriel/reau/releases",
            "https://evil.example/https://github.com/murkiriel/reau/releases",
            "https://github.co/murkiriel/reau/releases",
            "https://github.com:8443/murkiriel/reau/releases",
            "https://github.com//murkiriel/reau/releases",
            "https://github.com/murkiriel/reau-evil/releases",
            "https://github.com/murkiriel-evil/reau/releases",
            "https://github.com/evil/reau/releases",
            "https://github.com/murk\u0131riel/reau/releases",
            "https://github.com/murkiriel/reau",
            project + "../../evil/app/releases",
            project + "releases/%2e%2e/%2E%2E/evil",
            project + "releases/.%2E/.%2e/evil",
            project + "..\\..\\evil",
            project + ".\t./.\n./evil",
            project + "releases/tag/v0.5.0 https://evil.example",
        )) {
            assertFalse(page, ReleaseApk.isOwn(page))
            assertEquals(page, "https://github.com/Murkiriel/reau/releases", UpdateCard.safePage(page))
        }
    }

    // ── the published app's choice ──

    @Test
    fun `the fixed name is the choice when the release has it, and it comes before the versioned one`() {
        val both = listOf(asset("v0.5.0", "REau-0.5.0.apk"), asset("v0.5.0", "REau.apk"), asset("v0.5.0", "SHA256SUMS"))
        assertEquals(url("v0.5.0", "REau.apk"), latest("v0.5.0", both).apkUrl)
    }

    @Test
    fun `a release without the fixed name takes REau-version dot apk, the tag without its v`() {
        val old = listOf(asset("v0.4.1", "SHA256SUMS"), asset("v0.4.1", "REau-0.4.1.apk"))
        assertEquals(url("v0.4.1", "REau-0.4.1.apk"), latest("v0.4.1", old).apkUrl)
        assertEquals(url("V0.4.1", "REau-0.4.1.apk"), latest("V0.4.1", listOf(asset("V0.4.1", "REau-0.4.1.apk"))).apkUrl)
    }

    @Test
    fun `no APK of the right name is no address and the page is what opens`() {
        assertNull(latest("v0.4.1", emptyList()).apkUrl)
        assertNull("another version's APK", latest("v0.4.1", listOf(asset("v0.4.1", "REau-0.4.0.apk"))).apkUrl)
        assertNull("the checksums", latest("v0.4.1", listOf(asset("v0.4.1", "SHA256SUMS"))).apkUrl)
        assertNull("a test build's APK is not the published app's", latest("v0.4.1", listOf(asset("v0.4.1", "REau-Dev.apk"))).apkUrl)
        assertNull("not even one named for the version", latest("v0.4.1", listOf(asset("v0.4.1", "REau-Dev-0.4.1.apk"))).apkUrl)
        assertNull("a name that only ends alike", latest("v0.4.1", listOf(asset("v0.4.1", "xREau.apk"))).apkUrl)
        assertEquals(page("v0.4.1"), latest("v0.4.1", emptyList()).pageUrl)
    }

    @Test
    fun `an address of another tag, another repository, plain http or another path is not taken, and the next good file is`() {
        val evil = listOf(
            ReleaseApk.Asset("REau.apk", url("v0.3.0", "REau.apk")),
            ReleaseApk.Asset("REau.apk", "https://github.com/Someone/else/releases/download/v0.5.0/REau.apk"),
            ReleaseApk.Asset("REau.apk", "http://github.com/Murkiriel/reau/releases/download/v0.5.0/REau.apk"),
            ReleaseApk.Asset("REau.apk", "https://evil.example/Murkiriel/reau/releases/download/v0.5.0/REau.apk"),
            ReleaseApk.Asset("REau.apk", "https://github.com/Murkiriel/reau/raw/main/REau.apk"),
            ReleaseApk.Asset("REau.apk", "https://github.com/Murkiriel/reau/releases/tag/v0.5.0/REau.apk"),
            ReleaseApk.Asset("REau.apk", "https://github.com/Murkiriel/reau/releases/latest/download/REau.apk"),
            ReleaseApk.Asset("REau.apk", ""),
        )
        assertNull(latest("v0.5.0", evil).apkUrl)
        assertEquals(url("v0.5.0", "REau-0.5.0.apk"), latest("v0.5.0", evil + asset("v0.5.0", "REau-0.5.0.apk")).apkUrl)
    }

    @Test
    fun `an address whose file is not the asset's name, or is not a plain apk name, is not taken`() {
        assertNull("the name says one thing, the address another", latest("v0.5.0", listOf(ReleaseApk.Asset("REau.apk", url("v0.5.0", "Other.apk")))).apkUrl)
        assertNull(latest("v0.5.0", listOf(ReleaseApk.Asset("REau.apk", url("v0.5.0", "REau.apk") + "?token=1"))).apkUrl)
        assertNull(latest("v0.5.0", listOf(ReleaseApk.Asset("REau.apk", url("v0.5.0", "REau.apk") + "#x"))).apkUrl)
    }

    @Test
    fun `the address of an apk is exactly the project's, under the very tag, with a plain file name`() {
        val tag = "v0.5.0"
        assertEquals(url(tag, "REau.apk"), ReleaseApk.apkUrlOf(tag, url(tag, "REau.apk")))
        assertEquals("surrounding blanks do not count", url(tag, "REau.apk"), ReleaseApk.apkUrlOf(tag, " " + url(tag, "REau.apk") + "\n"))
        val bad = listOf(
            url("v0.5.1", "REau.apk"), // another tag
            url("v0.5.00", "REau.apk"),
            "http://github.com/Murkiriel/reau/releases/download/v0.5.0/REau.apk", // http
            "HTTPS://github.com/Murkiriel/reau/releases/download/v0.5.0/REau.apk",
            "https://github.com/Murkiriel/reau/releases/download/V0.5.0/REau.apk", // the tag in another case is another tag (the owner's case is free: GitHub ignores it)
            "https://github.com/Murkiriel/reau-other/releases/download/v0.5.0/REau.apk",
            "https://github.com.evil.example/Murkiriel/reau/releases/download/v0.5.0/REau.apk",
            "https://github.com@evil.example/Murkiriel/reau/releases/download/v0.5.0/REau.apk",
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/sub/REau.apk", // a folder
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/../v0.4.0/REau.apk",
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/..%2Fv0.4.0%2FREau.apk",
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/REau.apk.exe", // not an apk
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/REau.apk/",
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/.apk",
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/REau..apk", // two dots in a row
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/REau.apk?x=1",
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/REau.apk#frag",
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/RE au.apk",
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/REau.apk javascript:alert(1)",
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/",
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0",
            "https://github.com/Murkiriel/reau/releases/download//REau.apk",
            "file:///sdcard/REau.apk",
            "javascript:alert(1)",
            "https://github.com/Murkiriel/reau/releases/download/v0.5.0/REau.apk\nhttps://evil.example/x.apk",
            "",
            "   ",
        )
        for (candidate in bad) assertNull(candidate, ReleaseApk.apkUrlOf(tag, candidate))
    }

    @Test
    fun `a tag that could change the address is no tag for one`() {
        for (tag in listOf("", " ", "..", "v0/../v1", "v0.5.0/x", "v0.5.0?x", "v0.5.0#x", "v0 5", "../v0.5.0", "v0.5.0/..", "-x", "v0..5")) {
            assertNull("[$tag]", ReleaseApk.apkUrlOf(tag, "https://github.com/Murkiriel/reau/releases/download/$tag/REau.apk"))
        }
    }

    // ── the test build's choice ──

    private val devTag = "dev-build"
    private fun devFile(tag: String = devTag, name: String = "REau-Dev.apk", label: String? = "REau-Dev.apk (684a19c1)") = ReleaseApk.Asset(name, url(tag, name), label)
    private fun devRelease(assets: List<ReleaseApk.Asset>, prerelease: Boolean = true) = DevRelease.Entry(devTag, page(devTag), prerelease, false, assets)

    private fun devLatest(assets: List<ReleaseApk.Asset>) = DevRelease.fromRelease(devRelease(assets)) as ReleaseCheck.Result.Latest

    @Test
    fun `the test build downloads its one file, REau-Dev dot apk, never the published app's`() {
        val assets = listOf(asset(devTag, "REau.apk"), asset(devTag, "SHA256SUMS"), devFile(), asset(devTag, "REau-0.4.1.apk"))
        assertEquals(url(devTag, "REau-Dev.apk"), devLatest(assets).apkUrl)
        assertEquals("whatever the order", url(devTag, "REau-Dev.apk"), devLatest(assets.reversed()).apkUrl)
        assertEquals("684a19c1", devLatest(assets).commit)
        assertEquals(page(devTag), devLatest(assets).pageUrl)
    }

    @Test
    fun `the test build takes no file that is not exactly REau-Dev dot apk, a versioned one included`() {
        for (name in listOf("REau.apk", "REau-0.4.1.apk", "REau-Dev.apk.zip", "REau-Dev-x.apk", "xREau-Dev.apk", "REau-Dev-.apk", "REau-Dev-xyz.apk", "reau-dev.apk", "REau-Dev-684a19c1.apk")) {
            assertNull(name, ReleaseApk.chooseApk(devTag, listOf(asset(devTag, name)), dev = true))
        }
        assertNull("no file at all", ReleaseApk.chooseApk(devTag, emptyList(), dev = true))
        assertNull("the release has no fallback to a versioned file", ReleaseApk.chooseApk(devTag, listOf(asset(devTag, "REau-Dev-684a19c1.apk"), asset(devTag, "REau.apk")), dev = true))
    }

    @Test
    fun `the test build takes no address of another tag, repository, scheme or path`() {
        val name = "REau-Dev.apk"
        for (bad in listOf(
            url("dev-latest", name),
            url("reau-dev-0b1c2d3e", name),
            url("v0.4.1", name),
            "https://github.com/Someone/else/releases/download/$devTag/$name",
            "http://github.com/Murkiriel/reau/releases/download/$devTag/$name",
            "https://github.com/Murkiriel/reau/releases/latest/download/$name",
            "https://github.com/Murkiriel/reau/releases/download/$devTag/x/$name",
            "https://github.com/Murkiriel/reau/releases/download/$devTag/$name?x=1",
            "https://evil.example/$name",
            "",
        )) {
            assertNull(bad, ReleaseApk.chooseApk(devTag, listOf(ReleaseApk.Asset(name, bad)), dev = true))
        }
    }

    @Test
    fun `the test build's link is the fixed address of the project's own, and the answers kept by the versions before are left out`() {
        assertEquals("https://github.com/Murkiriel/reau/releases/download/dev-build/REau-Dev.apk", devLatest(listOf(devFile())).apkUrl)
        val installed = ReleaseCheck.Installed(debugBuild = true, commit = "0b1c2d3e0000")
        // an answer kept by the previous version (tag reau-dev-<hash>, its own file) is read as it was, and nothing in it breaks...
        val old = UpdateAnswer("reau-dev-684a19c1", page("reau-dev-684a19c1"), "684a19c1", 5L, url("reau-dev-684a19c1", "REau-Dev-684a19c1.apk"))
        assertEquals(url("reau-dev-684a19c1", "REau-Dev-684a19c1.apk"), old.asLatest().apkUrl)
        assertEquals("reau-dev-684a19c1", old.key)
        assertNull("a kept address of another tag is still dropped", old.copy(tag = "dev-build").asLatest().apkUrl)
        // ...but a test build does not call it new: it is of a frozen release, and it waits for the next check
        assertTrue(old.isStale(installed))
        assertNull(UpdateCard.shown(old, "0.5.0-dev+x", installed, null))
        // the same for the frozen dev-latest, with or without the commit it was asked with
        val frozen = UpdateAnswer("dev-latest", page("dev-latest"), "684a19c1", 5L, url("dev-latest", "REau-Dev.apk"))
        assertTrue(frozen.isStale(installed))
        assertTrue(frozen.copy(askedWith = "0b1c2d3e0000").isStale(installed))
        assertNull(UpdateCard.shown(frozen, "0.5.0-dev+x", installed, null))
        assertEquals(UpdateCard.Line.NONE, UpdateCard.line(frozen, "0.5.0-dev+x", installed))
        // an answer of the tag dev-build is read as ever
        val now = UpdateAnswer("dev-build", page("dev-build"), "684a19c1", 5L, url("dev-build", "REau-Dev.apk"), "0b1c2d3e0000")
        assertFalse(now.isStale(installed))
        assertEquals(url("dev-build", "REau-Dev.apk"), UpdateCard.shown(now, "0.5.0-dev+x", installed, null)?.apkUrl)
        // a published app never has a test build's answer to leave out
        assertFalse(frozen.isStale(ReleaseCheck.Installed(debugBuild = false)))
    }

    // ── what is kept, the card and the notice ──

    @Test
    fun `the address is kept with the answer, and a kept address is checked again for its tag`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        val kept = UpdateAnswer("v0.5.0", page("v0.5.0"), null, 7L, url("v0.5.0", "REau.apk"))
        HomeCardsStore(prefs).saveUpdateAnswer(kept)
        assertEquals(kept, HomeCardsStore(prefs).updateAnswer())
        HomeCardsStore(prefs).saveUpdateAnswer(UpdateAnswer("v0.5.1", page("v0.5.1"), null, 8L))
        assertNull("an answer with none leaves none behind", HomeCardsStore(prefs).updateAnswer()?.apkUrl)
        val result = ReleaseCheck.Result.Latest("v0.5.0", page("v0.5.0"), null, url("v0.5.0", "REau.apk"))
        assertEquals(url("v0.5.0", "REau.apk"), UpdateAnswer.of(result, 1L)?.apkUrl)
        assertEquals(url("v0.5.0", "REau.apk"), kept.asLatest().apkUrl)
        assertNull("an address of another tag, written by hand, is dropped", kept.copy(tag = "v0.6.0").asLatest().apkUrl)
        assertNull(kept.copy(apkUrl = "https://evil.example/REau.apk").asLatest().apkUrl)
    }

    @Test
    fun `the card carries the address only when it is the tag's own`() {
        val installed = ReleaseCheck.Installed(debugBuild = false)
        val card = UpdateCard.shown(UpdateAnswer("v0.5.0", page("v0.5.0"), null, 1L, url("v0.5.0", "REau.apk")), "0.4.1", installed, null)
        assertEquals(url("v0.5.0", "REau.apk"), card?.apkUrl)
        assertNull(UpdateCard.shown(UpdateAnswer("v0.5.0", page("v0.5.0"), null, 1L, url("v0.4.0", "REau.apk")), "0.4.1", installed, null)?.apkUrl)
        assertNotNull(UpdateCard.shown(UpdateAnswer("v0.5.0", page("v0.5.0"), null, 1L), "0.4.1", installed, null))
        assertNull(UpdateCard.safeApk("v0.5.0", null))
        assertNull(UpdateCard.safeApk("v0.5.0", "https://evil.example/REau.apk"))
        assertEquals(url("v0.5.0", "REau.apk"), UpdateCard.safeApk("v0.5.0", url("v0.5.0", "REau.apk")))
    }

    // ── the wiring, read from the source ──

    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the card, the notice and the line open the checked APK address and fall back to the page`() {
        val card = source("ui/UpdateCardView.kt")
        assertTrue(card.contains("UpdateCard.safeApk(info.tag, info.apkUrl)") && card.contains("\"update_card_download\"") && card.contains("uri.openUri(apk)"))
        assertTrue("without an address the page opens", card.contains("uri.openUri(UpdateCard.safePage(info.pageUrl))"))
        val job = source("update/UpdateNoticeAndroid.kt")
        assertTrue(job.contains("val apk = UpdateCard.safeApk(latest.tag, latest.apkUrl)") && job.contains("(apk ?: latest.pageUrl).toUri()"))
        val group = source("ui/UpdateGroup.kt")
        assertTrue(group.contains("UpdateCard.safeApk(tag, url)?.let { apk -> runCatching { uri.openUri(apk) } }"))
        assertTrue(group.contains("if (apk != null) SupportButton(CardAction(stringResource(R.string.update_button_download), \"update_download\")"))
        assertTrue(group.contains("stringResource(if (apk != null) R.string.update_button_notes else R.string.update_button_open)") && group.contains("CardAction(notes, \"update_open\")"))
        // REau opens an address in the browser and nothing more: no download, no installer, no permission to install
        for (code in listOf(card, job, group, source("update/ReleaseCheck.kt"), source("update/ReleaseApk.kt"))) {
            for (word in listOf("DownloadManager", "PackageInstaller", "REQUEST_INSTALL_PACKAGES", "FileOutputStream", "FileProvider")) assertFalse(word, code.contains(word))
        }
        assertFalse(File("src/main/AndroidManifest.xml").readText().contains("REQUEST_INSTALL_PACKAGES"))
    }

    @Test
    fun `the card and the notice say the text of the APK when they open the APK, and the old text when they open the page`() {
        val card = source("ui/UpdateCardView.kt")
        assertTrue(card.contains("stringResource(if (apk != null) R.string.update_card_text_apk else R.string.update_card_text)"))
        val job = source("update/UpdateNoticeAndroid.kt")
        assertTrue(job.contains("context.getString(if (apk != null) R.string.notif_update_text_apk else R.string.notif_update_text)"))
        // the title of a Dev notice and the other texts are not touched by the choice
        assertEquals(1, Regex("notif_update_text_apk").findAll(job).count())
        assertEquals(1, Regex("update_card_text_apk").findAll(card).count())
    }

    @Test
    fun `the home page does not say that the update check downloads nothing without saying that Download does`() {
        val root = listOf(File(".."), File(".")).first { File(it, "docs").isDirectory }
        val says = mapOf(
            "en" to "the check downloads nothing: the APK only comes down when you tap Download",
            "pt" to "a verificação não baixa nada: o APK só é baixado quando você toca em Baixar",
            "es" to "la comprobación no descarga nada: el APK solo se descarga cuando tocas Descargar",
        )
        for ((lang, sentence) in says) {
            val html = File(root, "docs/$lang/index.html").readText()
            assertTrue("$lang: $sentence", sentence in html)
            assertFalse("$lang: a bare 'downloads nothing' beside the Download button", Regex("\\((it downloads nothing|sem baixar nada|no descarga nada)\\)").containsMatchIn(html))
        }
    }

    @Test
    fun `the texts of the download are in the four languages and no longer say nothing is downloaded`() {
        val names = listOf("notif_update_text_apk", "update_button_download", "update_button_notes", "update_card_download", "update_card_text_apk")
        val english = mutableMapOf<String, String>()
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in names) {
                val value = Regex("""<string name="$name">([^<]+)</string>""").find(xml)?.groupValues?.get(1)
                assertNotNull("$folder/$name", value)
                if (folder == "values") english[name] = value!! else assertTrue("$folder/$name is the English text", english[name] != value)
            }
            val sub = Regex("""<string name="update_notice_sub">([^<]+)</string>""").find(xml)!!.groupValues[1]
            assertFalse("$folder: the daily text still says nothing is downloaded", Regex("Nothing is downloaded|Nada é baixado|No se descarga ni se instala nada|कुछ भी डाउनलोड या इंस्टॉल नहीं होता").containsMatchIn(sub))
        }
        val pt = File("src/main/res/values-pt/strings.xml").readText()
        assertTrue(pt.contains("""<string name="update_card_download">Baixar</string>""") && pt.contains("""<string name="update_button_notes">Notas</string>"""))
        assertFalse("the card with an APK does not say nothing is downloaded", english.getValue("update_card_text_apk").contains("Nothing is downloaded"))
    }
}
