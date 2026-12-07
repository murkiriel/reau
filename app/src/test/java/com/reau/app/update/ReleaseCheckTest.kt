package com.reau.app.update

import com.reau.app.update.ReleaseCheck.Verdict
import com.reau.app.update.ReleaseCheck.Why
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The manual check for a newer release on GitHub: how the answer is read and how the versions are compared (nothing is downloaded). */
class ReleaseCheckTest {
    private fun page(tag: String) = "https://github.com/Murkiriel/reau/releases/tag/$tag"

    @Test
    fun `the latest release is read from its tag and its page`() {
        val latest = ReleaseCheck.fromFields("v0.2.0", page("v0.2.0")) as ReleaseCheck.Result.Latest
        assertEquals("v0.2.0", latest.tag)
        assertEquals("https://github.com/Murkiriel/reau/releases/tag/v0.2.0", latest.pageUrl)
    }

    @Test
    fun `a page that is not the project's own is not opened, the project's releases are`() {
        val latest = ReleaseCheck.fromFields("v0.2.0", "https://evil.example/download") as ReleaseCheck.Result.Latest
        assertEquals("https://github.com/Murkiriel/reau/releases", latest.pageUrl)
        val other = ReleaseCheck.fromFields("v0.2.0", "https://github.com/Someone/else/releases/tag/v0.2.0") as ReleaseCheck.Result.Latest
        assertTrue(other.pageUrl.startsWith(ReleaseCheck.RELEASES_PREFIX))
        val none = ReleaseCheck.fromFields("v0.2.0", "") as ReleaseCheck.Result.Latest
        assertEquals("https://github.com/Murkiriel/reau/releases", none.pageUrl)
    }

    @Test
    fun `a tag that is no version is a bad answer, never a crash`() {
        for (bad in listOf("", "  ", "nightly", "latest", "v")) {
            assertEquals(bad, ReleaseCheck.Result.Failed(Why.BAD_ANSWER), ReleaseCheck.fromFields(bad, page("x")))
        }
    }

    @Test
    fun `the status of the answer says what it is before the body is read`() {
        assertNull(ReleaseCheck.failureOf(200))
        assertEquals(ReleaseCheck.Result.NoRelease, ReleaseCheck.failureOf(404))
        assertEquals(ReleaseCheck.Result.Failed(Why.LIMITED), ReleaseCheck.failureOf(403))
        assertEquals(ReleaseCheck.Result.Failed(Why.LIMITED), ReleaseCheck.failureOf(429))
        assertEquals(ReleaseCheck.Result.Failed(Why.SERVER), ReleaseCheck.failureOf(503))
        assertEquals(ReleaseCheck.Result.Failed(Why.BAD_ANSWER), ReleaseCheck.failureOf(301))
    }

    @Test
    fun `the numbers of a version come from a tag, a release name or a debug build's name`() {
        assertEquals(listOf(0, 1, 0), ReleaseCheck.coreOf("v0.1.0"))
        assertEquals(listOf(0, 1, 0), ReleaseCheck.coreOf("0.1.0-dev+26.10.21-07.53"))
        assertEquals(listOf(1, 2, 0), ReleaseCheck.coreOf("v1.2"))
        assertEquals(listOf(0, 10, 3), ReleaseCheck.coreOf("0.10.3"))
        for (bad in listOf("", "nightly", "v", "1.x.0", "1..0", "1.2.3.4", "99999999.0.0")) assertNull(bad, ReleaseCheck.coreOf(bad))
    }

    @Test
    fun `a newer release is told, a same or older one is up to date, a debug build is its own case`() {
        assertEquals(Verdict.NEWER, ReleaseCheck.verdict("0.1.0", "v0.1.1"))
        assertEquals(Verdict.NEWER, ReleaseCheck.verdict("0.1.9", "v0.2.0"))
        assertEquals("ten is more than nine", Verdict.NEWER, ReleaseCheck.verdict("0.9.0", "v0.10.0"))
        assertEquals(Verdict.NEWER, ReleaseCheck.verdict("0.9.9", "v1.0.0"))
        assertEquals(Verdict.UP_TO_DATE, ReleaseCheck.verdict("0.1.0", "v0.1.0"))
        assertEquals("ahead of the published one", Verdict.UP_TO_DATE, ReleaseCheck.verdict("0.2.0", "v0.1.0"))
        assertEquals(Verdict.DEV_BUILD, ReleaseCheck.verdict("0.1.0-dev+26.10.21-07.53", "v0.1.0"))
        assertEquals("a debug build before the published release still hears of it", Verdict.NEWER, ReleaseCheck.verdict("0.1.0-dev+26.10.21-07.53", "v0.2.0"))
        assertEquals(Verdict.UNKNOWN, ReleaseCheck.verdict("weird", "v0.1.0"))
        assertEquals(Verdict.UNKNOWN, ReleaseCheck.verdict("0.1.0", "nightly"))
    }

    @Test
    fun `the address asked is the project's latest release on GitHub's API, over https`() {
        assertEquals("https://api.github.com/repos/Murkiriel/reau/releases/latest", ReleaseCheck.URL)
        assertTrue(ReleaseCheck.RELEASES_PREFIX.startsWith("https://"))
    }

    // ── the test build's own pre-release (R87, 06/12/2026) ──

    private fun versioned(commit: String) = ReleaseApk.Asset("REau-Dev-$commit.apk", "https://github.com/Murkiriel/reau/releases/download/dev-latest/REau-Dev-$commit.apk")
    private fun fixedApk() = ReleaseApk.Asset("REau-Dev.apk", "https://github.com/Murkiriel/reau/releases/download/dev-latest/REau-Dev.apk")
    private fun release(
        tag: String = "dev-latest", prerelease: Boolean = true, draft: Boolean = false, url: String = page(tag), assets: List<ReleaseApk.Asset> = listOf(fixedApk(), versioned("684a19c1")),
    ) = DevRelease.Entry(tag, url, prerelease, draft, assets)

    @Test
    fun `the test build reads the fixed pre-release, takes its commit from the versioned file and its address from the fixed one`() {
        val latest = DevRelease.fromRelease(release()) as ReleaseCheck.Result.Latest
        assertEquals("dev-latest", latest.tag)
        assertEquals("684a19c1", latest.commit)
        assertEquals("https://github.com/Murkiriel/reau/releases/tag/dev-latest", latest.pageUrl)
        assertEquals("https://github.com/Murkiriel/reau/releases/download/dev-latest/REau-Dev.apk", latest.apkUrl)
        assertEquals("dev-latest-684a19c1", latest.key)
    }

    @Test
    fun `only the pre-release of the tag dev-latest is the test build's release, not a release, a draft or another tag`() {
        for (no in listOf(release(prerelease = false), release(draft = true), release(tag = "reau-dev-684a19c1"), release(tag = "dev-latest-2"), release(tag = "v0.5.0"))) {
            assertEquals(no.tagName, ReleaseCheck.Result.NoRelease, DevRelease.fromRelease(no))
        }
        assertEquals("a tag with blanks around it is the tag, and is told as it is", "dev-latest", (DevRelease.fromRelease(release(tag = " dev-latest ")) as ReleaseCheck.Result.Latest).tag)
    }

    @Test
    fun `an answer with no tag at all is a bad answer, whatever else it says`() {
        for (blank in listOf("", " ", "\n")) assertEquals("[$blank]", ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.fromRelease(release(tag = blank)))
    }

    @Test
    fun `a dev-latest without a versioned file with a hash is a bad answer`() {
        val fixedOnly = listOf(fixedApk())
        val badNames = listOf("REau-Dev-.apk", "REau-Dev-xyz.apk", "REau-Dev-684g19c1.apk", "684a19c1.apk", "-684a19c1.apk", "REau-Dev-684A19C1.apk", "REau-Dev-12345.apk", "REau-Dev-" + "a".repeat(41) + ".apk", "REau-Dev-684a19c1-x.apk", "REau-Dev-684a19c1.apk.zip", "xREau-Dev-684a19c1.apk", "REau-684a19c1.apk", "SHA256SUMS")
        for (bad in badNames) {
            val assets = fixedOnly + ReleaseApk.Asset(bad, "https://github.com/Murkiriel/reau/releases/download/dev-latest/$bad")
            assertEquals(bad, ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.fromRelease(release(assets = assets)))
        }
        assertEquals(ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.fromRelease(release(assets = emptyList())))
    }

    @Test
    fun `two versioned files that name different commits are a bad answer to try again, the same commit twice is not`() {
        val both = listOf(fixedApk(), versioned("684a19c1"), versioned("0b1c2d3e"))
        assertEquals(ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.fromRelease(release(assets = both)))
        assertEquals("the other order too", ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.fromRelease(release(assets = both.reversed())))
        val same = DevRelease.fromRelease(release(assets = listOf(fixedApk(), versioned("684a19c1"), versioned("684a19c1")))) as ReleaseCheck.Result.Latest
        assertEquals("684a19c1", same.commit)
    }

    @Test
    fun `the commit is what the versioned file is named for, 7 to 40 hexadecimal characters`() {
        assertEquals("684a19c1", DevRelease.commitOf("REau-Dev-684a19c1.apk"))
        assertEquals("684a19c", DevRelease.commitOf("REau-Dev-684a19c.apk"))
        assertEquals("a".repeat(40), DevRelease.commitOf("REau-Dev-" + "a".repeat(40) + ".apk"))
        for (no in listOf("REau-Dev.apk", "REau-Dev-.apk", "REau-Dev-684a1.apk", "REau-Dev-GGGGGGGG.apk", "REau-Dev-684g19c1.apk", "684a19c1.apk", "-684a19c1.apk", "REau-Dev-684a19c1", "reau-dev-684a19c1.apk", "REau-Dev-684a19c1.apk ", "")) assertNull(no, DevRelease.commitOf(no))
    }

    @Test
    fun `the page of the test pre-release is opened only under the project, else the tag's page is`() {
        val evil = DevRelease.fromRelease(release(url = "https://evil.example/x")) as ReleaseCheck.Result.Latest
        assertEquals("https://github.com/Murkiriel/reau/releases/tag/dev-latest", evil.pageUrl)
        val other = DevRelease.fromRelease(release(url = "https://github.com/Someone/else/releases/tag/x")) as ReleaseCheck.Result.Latest
        assertTrue(other.pageUrl.startsWith(ReleaseCheck.RELEASES_PREFIX))
        val none = DevRelease.fromRelease(release(url = "")) as ReleaseCheck.Result.Latest
        assertTrue(none.pageUrl.startsWith(ReleaseCheck.RELEASES_PREFIX))
    }

    @Test
    fun `what the app keeps is told apart by the commit for the fixed release and by the tag for any other`() {
        assertEquals("dev-latest-684a19c1", DevRelease.keyOf("dev-latest", "684a19c1"))
        assertEquals("another test version is another key", "dev-latest-0b1c2d3e", DevRelease.keyOf("dev-latest", "0b1c2d3e"))
        assertEquals("a kept answer of the old pre-releases keeps its tag", "reau-dev-684a19c1", DevRelease.keyOf("reau-dev-684a19c1", "684a19c1"))
        assertEquals("a release has its tag", "v0.5.0", DevRelease.keyOf("v0.5.0", null))
        assertEquals("v0.5.0", DevRelease.keyOf("v0.5.0", "684a19c1"))
        assertEquals("dev-latest", DevRelease.keyOf("dev-latest", null))
    }

    @Test
    fun `the installed commit is compared with the pre-release's by prefix, in either length`() {
        assertEquals(Verdict.UP_TO_DATE, DevRelease.verdict("684a19c1f0e2", "684a19c1"))
        assertEquals(Verdict.UP_TO_DATE, DevRelease.verdict("684a19c1", "684a19c1f0e2"))
        assertEquals(Verdict.UP_TO_DATE, DevRelease.verdict("684A19C1F0E2", "684a19c1"))
        assertEquals("a different commit is a new Dev", Verdict.NEWER, DevRelease.verdict("684a19c1f0e2", "0b1c2d3e"))
        assertEquals("only the start counts", Verdict.NEWER, DevRelease.verdict("f0e2684a19c1", "684a19c1"))
        assertEquals("a commit that is not known", Verdict.UNKNOWN, DevRelease.verdict("?", "684a19c1"))
        assertEquals(Verdict.UNKNOWN, DevRelease.verdict("", "684a19c1"))
        assertEquals(Verdict.UNKNOWN, DevRelease.verdict("684a19c1", ""))
    }

    @Test
    fun `the test build's verdict is by commit and the published app's is by number, whatever commit the answer has`() {
        val dev = ReleaseCheck.Result.Latest("dev-latest", page("dev-latest"), "0b1c2d3e")
        assertEquals(Verdict.NEWER, ReleaseCheck.verdictFor("0.4.1-dev+26.12.06-10.00", ReleaseCheck.Installed(true, "684a19c1f0e2"), dev))
        assertEquals(Verdict.UP_TO_DATE, ReleaseCheck.verdictFor("0.4.1-dev+x", ReleaseCheck.Installed(true, "0b1c2d3e0000"), dev))
        // the published app reads the tag as a version, and a tag that is no version is not comparable
        assertEquals(Verdict.UNKNOWN, ReleaseCheck.verdictFor("0.4.1", ReleaseCheck.Installed(false, "684a19c1f0e2"), dev))
        val release = ReleaseCheck.Result.Latest("v0.5.0", page("v0.5.0"), "684a19c1")
        assertEquals("the commit of a release answer is ignored", Verdict.NEWER, ReleaseCheck.verdictFor("0.4.1", ReleaseCheck.Installed(false, "684a19c1f0e2"), release))
        for (current in listOf("0.4.1", "0.5.0", "0.5.1", "0.4.1-dev+26.12.06-10.00", "weird")) {
            for (tag in listOf("v0.5.0", "v0.4.1", "v0.3.0", "junk")) {
                val latest = ReleaseCheck.Result.Latest(tag, page(tag))
                assertEquals("$current $tag", ReleaseCheck.verdict(current, tag), ReleaseCheck.verdictFor(current, ReleaseCheck.Installed(false, "684a19c1f0e2"), latest))
            }
        }
        assertEquals("a test build with an answer that has no commit reads it by number", ReleaseCheck.verdict("0.4.1", "v0.5.0"), ReleaseCheck.verdictFor("0.4.1", ReleaseCheck.Installed(true, "684a19c1f0e2"), ReleaseCheck.Result.Latest("v0.5.0", page("v0.5.0"))))
    }

    @Test
    fun `the published app keeps asking for the latest release, and only a debug build asks for the fixed pre-release`() {
        assertEquals("https://api.github.com/repos/Murkiriel/reau/releases/latest", DevRelease.urlFor(false))
        assertEquals(ReleaseCheck.URL, DevRelease.urlFor(false))
        assertEquals("https://api.github.com/repos/Murkiriel/reau/releases/tags/dev-latest", DevRelease.urlFor(true))
        assertEquals("dev-latest", DevRelease.TAG)
        val code = java.io.File("src/main/java/com/reau/app/update/ReleaseCheck.kt").readText()
        assertTrue("the published app's answer is read as before", code.contains("if (debugBuild) DevRelease.parse(it) else parse(it)"))
        val dev = java.io.File("src/main/java/com/reau/app/update/DevRelease.kt").readText()
        assertTrue("the release is read from GitHub's fields", listOf("\"tag_name\"", "\"html_url\"", "\"prerelease\"", "\"draft\"").all { dev.contains(it) })
    }

    @Test
    fun `the debug flag that the screens and the job hand to the request is the build's own`() {
        for (path in listOf("ui/UpdateGroup.kt", "update/UpdateNoticeAndroid.kt")) {
            val code = java.io.File("src/main/java/com/reau/app/$path").readText()
            assertTrue(path, code.contains("""ReleaseCheck.fetch("REau/${'$'}{BuildConfig.VERSION_NAME}", BuildConfig.DEBUG)"""))
        }
        val job = java.io.File("src/main/java/com/reau/app/update/UpdateNoticeAndroid.kt").readText()
        assertTrue(job, job.contains("ReleaseCheck.Installed(BuildConfig.DEBUG, BuildConfig.GIT_COMMIT)"))
        assertTrue("the Dev's notice has its own title", job.contains("if (BuildConfig.DEBUG) {\n                    context.getString(R.string.notif_update_dev_title)"))
    }

    @Test
    fun `the new texts are in the four languages and say the Dev is new or the latest`() {
        for (folder in listOf("values", "values-pt", "values-es", "values-hi")) {
            val xml = java.io.File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("update_dev_newer", "update_dev_up_to_date", "notif_update_dev_title")) assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
        }
        val pt = java.io.File("src/main/res/values-pt/strings.xml").readText()
        assertTrue(pt.contains("<string name=\"notif_update_dev_title\">Há uma REau Dev nova</string>"))
        assertTrue(pt.contains("<string name=\"update_dev_newer\">Há uma REau Dev nova (%1\$s). Você tem a %2\$s.</string>"))
    }
}
