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

    private fun devAsset(label: String? = "REau-Dev.apk (684a19c1)", name: String = "REau-Dev.apk", tag: String = "dev-build", updatedAt: String? = null) =
        ReleaseApk.Asset(name, "https://github.com/Murkiriel/reau/releases/download/$tag/$name", label, updatedAt)
    private fun release(
        tag: String = "dev-build", prerelease: Boolean = true, draft: Boolean = false, url: String = page(tag), assets: List<ReleaseApk.Asset> = listOf(devAsset()), body: String? = null,
    ) = DevRelease.Entry(tag, url, prerelease, draft, assets, body)

    @Test
    fun `the test build reads the fixed pre-release, takes its commit from the label of its one file and its address from the same file`() {
        val latest = DevRelease.fromRelease(release()) as ReleaseCheck.Result.Latest
        assertEquals("dev-build", latest.tag)
        assertEquals("684a19c1", latest.commit)
        assertEquals("https://github.com/Murkiriel/reau/releases/tag/dev-build", latest.pageUrl)
        assertEquals("https://github.com/Murkiriel/reau/releases/download/dev-build/REau-Dev.apk", latest.apkUrl)
        assertEquals("dev-build-684a19c1", latest.key)
    }

    @Test
    fun `only the pre-release of the tag dev-build is the test build's release, not a release, a draft, the frozen dev-latest or another tag`() {
        for (no in listOf(release(prerelease = false), release(draft = true), release(tag = "dev-latest"), release(tag = "reau-dev-684a19c1"), release(tag = "dev-build-2"), release(tag = "v0.5.0"))) {
            assertEquals(no.tagName, ReleaseCheck.Result.NoRelease, DevRelease.fromRelease(no))
        }
        assertEquals("a tag with blanks around it is the tag, and is told as it is", "dev-build", (DevRelease.fromRelease(release(tag = " dev-build ")) as ReleaseCheck.Result.Latest).tag)
    }

    @Test
    fun `an answer with no tag at all is a bad answer, whatever else it says`() {
        for (blank in listOf("", " ", "\n")) assertEquals("[$blank]", ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.fromRelease(release(tag = blank)))
    }

    @Test
    fun `a dev-build whose file has no label of the form REau-Dev dot apk in parentheses hash is a bad answer`() {
        val badLabels = listOf(
            null, "", " ", "null", "REau-Dev.apk", "REau-Dev.apk ", "REau-Dev.apk ()", "REau-Dev.apk (xyz)", "REau-Dev.apk (684g19c1)", "REau-Dev.apk (684A19C1)", "REau-Dev.apk (12345)",
            "REau-Dev.apk (" + "a".repeat(41) + ")", "REau-Dev.apk (684a19c1) ", " REau-Dev.apk (684a19c1)", "REau-Dev.apk (684a19c1)\n", "REau-Dev.apk (684a19c1) x", "REau-Dev.apk (684a19c1",
            "REau-Dev.apk 684a19c1)", "REau-Dev.apk 684a19c1", "REau-Dev.apk  (684a19c1)", "REau-Dev.apk(684a19c1)", "reau-dev.apk (684a19c1)", "REAU-DEV.APK (684a19c1)", "REau-Dev apk (684a19c1)",
            "xREau-Dev.apk (684a19c1)", "REau-Dev.apk [684a19c1]", "REau-Dev.apk (684a19c1)(684a19c1)", "REau Dev 684a19c1", "REau Dev (684a19c1)", "REau-Dev-684a19c1", "REau-Dev-684a19c1.apk", "684a19c1", "(684a19c1)",
        )
        for (bad in badLabels) assertEquals("[$bad]", ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.fromRelease(release(assets = listOf(devAsset(label = bad)))))
    }

    @Test
    fun `a dev-build without the file REau-Dev dot apk is a bad answer, whatever the other files say, and a versioned file is not read`() {
        assertEquals(ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.fromRelease(release(assets = emptyList())))
        for (name in listOf("REau-Dev-684a19c1.apk", "REau.apk", "REau-Dev.apk.zip", "xREau-Dev.apk", "reau-dev.apk", "SHA256SUMS")) {
            assertEquals(name, ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.fromRelease(release(assets = listOf(devAsset(name = name)))))
        }
        // the commit is in the label of THE file, not of another: a label on any other file tells nothing
        val other = listOf(devAsset(name = "SHA256SUMS"), devAsset(label = null))
        assertEquals(ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.fromRelease(release(assets = other)))
        val both = listOf(devAsset(name = "REau-Dev-0b1c2d3e.apk", label = "REau-Dev.apk (0b1c2d3e)"), devAsset())
        assertEquals("the label of REau-Dev.apk is the one read", "684a19c1", (DevRelease.fromRelease(release(assets = both)) as ReleaseCheck.Result.Latest).commit)
    }

    @Test
    fun `the commit is what the label says, REau-Dev dot apk and 7 to 40 hexadecimal characters in parentheses, nothing else`() {
        assertEquals("684a19c1", DevRelease.commitOf("REau-Dev.apk (684a19c1)"))
        assertEquals("684a19c", DevRelease.commitOf("REau-Dev.apk (684a19c)"))
        assertEquals("a".repeat(40), DevRelease.commitOf("REau-Dev.apk (" + "a".repeat(40) + ")"))
        for (no in listOf("REau-Dev.apk", "REau-Dev.apk ()", "REau-Dev.apk (684a1)", "REau-Dev.apk (GGGGGGGG)", "REau-Dev.apk (684g19c1)", "REau-Dev.apk (" + "a".repeat(41) + ")", "684a19c1", "REau-Dev.apk 684a19c1",
            "REau-Dev.apk (684a19c1", "reau-dev.apk (684a19c1)", "REau-Dev.apk (684a19c1) ", " REau-Dev.apk (684a19c1)", "REau-Dev.apk (684a19c1)\n", "REau-Dev.apk  (684a19c1)", "REau-Dev.apk(684a19c1)", "REau Dev 684a19c1", "")) {
            assertNull(no, DevRelease.commitOf(no))
        }
        assertNull("no label", DevRelease.commitOf(null))
    }

    @Test
    fun `the page of the test pre-release is opened only under the project, else the tag's page is`() {
        val evil = DevRelease.fromRelease(release(url = "https://evil.example/x")) as ReleaseCheck.Result.Latest
        assertEquals("https://github.com/Murkiriel/reau/releases/tag/dev-build", evil.pageUrl)
        val other = DevRelease.fromRelease(release(url = "https://github.com/Someone/else/releases/tag/x")) as ReleaseCheck.Result.Latest
        assertTrue(other.pageUrl.startsWith(ReleaseCheck.RELEASES_PREFIX))
        val none = DevRelease.fromRelease(release(url = "")) as ReleaseCheck.Result.Latest
        assertTrue(none.pageUrl.startsWith(ReleaseCheck.RELEASES_PREFIX))
    }

    @Test
    fun `what the app keeps is told apart by the commit for the fixed release and by the tag for any other`() {
        assertEquals("dev-build-684a19c1", DevRelease.keyOf("dev-build", "684a19c1"))
        assertEquals("another test version is another key", "dev-build-0b1c2d3e", DevRelease.keyOf("dev-build", "0b1c2d3e"))
        assertEquals("a kept answer of the old pre-releases keeps its tag", "reau-dev-684a19c1", DevRelease.keyOf("reau-dev-684a19c1", "684a19c1"))
        assertEquals("so does one of the frozen dev-latest", "dev-latest", DevRelease.keyOf("dev-latest", "684a19c1"))
        assertEquals("a release has its tag", "v0.5.0", DevRelease.keyOf("v0.5.0", null))
        assertEquals("v0.5.0", DevRelease.keyOf("v0.5.0", "684a19c1"))
        assertEquals("dev-build", DevRelease.keyOf("dev-build", null))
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
        val dev = ReleaseCheck.Result.Latest("dev-build", page("dev-build"), "0b1c2d3e")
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

    // ── the instant of the commit against the instant of the publication (16/12/2026) ──

    private val published = DevRelease.instantOf("2026-12-16T12:00:00Z")!!
    private val hour = 3_600_000L

    @Test
    fun `the instant the pre-release's file was published at is the updated_at of that file, and none when there is none or it is no date`() {
        assertEquals(1_797_422_400_000L, published)
        val latest = DevRelease.fromRelease(release(assets = listOf(devAsset(updatedAt = "2026-12-16T12:00:00Z")))) as ReleaseCheck.Result.Latest
        assertEquals(published, latest.publishedAtMs)
        assertNull("no date in the answer", (DevRelease.fromRelease(release()) as ReleaseCheck.Result.Latest).publishedAtMs)
        for (bad in listOf("", " ", "yesterday", "2026-12-16", "2026-12-16 12:00:00", "1970-01-01T00:00:00Z", "1969-12-31T23:59:59Z", "null")) {
            assertNull("[$bad]", DevRelease.instantOf(bad))
            assertNull("[$bad]", (DevRelease.fromRelease(release(assets = listOf(devAsset(updatedAt = bad)))) as ReleaseCheck.Result.Latest).publishedAtMs)
        }
        assertNull(DevRelease.instantOf(null))
        assertEquals("blanks around the date do not matter", published, DevRelease.instantOf(" 2026-12-16T12:00:00Z "))
        assertEquals("a date with an offset is the same instant", published, DevRelease.instantOf("2026-12-16T09:00:00-03:00"))
    }

    @Test
    fun `only the file REau-Dev dot apk gives the instant, not another file of the release`() {
        val other = ReleaseApk.Asset("notes.txt", "https://github.com/Murkiriel/reau/releases/download/dev-build/notes.txt", null, "2030-01-01T00:00:00Z")
        for (assets in listOf(listOf(other, devAsset(updatedAt = "2026-12-16T12:00:00Z")), listOf(devAsset(updatedAt = "2026-12-16T12:00:00Z"), other))) {
            val latest = DevRelease.fromRelease(release(assets = assets)) as ReleaseCheck.Result.Latest
            assertEquals("whatever the order of the files", published, latest.publishedAtMs)
        }
    }

    @Test
    fun `a different commit is new only when it was published after the instant of the installed commit, and an older one is told as up to date`() {
        val installedAt = published - 2 * hour
        assertEquals("published later than the commit", Verdict.NEWER, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", installedAt, published))
        assertEquals("published one millisecond later", Verdict.NEWER, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", published - 1L, published))
        assertEquals("published at the very instant of the commit", Verdict.UP_TO_DATE, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", published, published))
        assertEquals("published before the commit: the installed one is newer", Verdict.UP_TO_DATE, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", published + hour, published))
        assertEquals("the same commit is up to date whatever the instants", Verdict.UP_TO_DATE, DevRelease.verdictAt("684a19c1f0e2", "684a19c1", installedAt, published))
        assertEquals("the same commit even when the instants say newer", Verdict.UP_TO_DATE, DevRelease.verdictAt("684a19c1f0e2", "684a19c1", 1L, published))
        assertEquals("a commit that is not known cannot be compared", Verdict.UNKNOWN, DevRelease.verdictAt("?", "0b1c2d3e", installedAt, published))
    }

    @Test
    fun `with no instant on one side the verdict is the commit's, as it always was`() {
        for (installedAt in listOf(0L, -1L)) assertEquals("no instant of the commit [$installedAt]", Verdict.NEWER, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", installedAt, published))
        for (publishedAt in listOf(null, 0L, -5L)) assertEquals("no instant of the publication [$publishedAt]", Verdict.NEWER, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", published, publishedAt))
        assertEquals(Verdict.NEWER, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", 0L, null))
        assertEquals(DevRelease.verdict("684a19c1f0e2", "0b1c2d3e"), DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", 0L, null))
    }

    // ── the commit against the commit (18/12/2026): the time of the published commit rides in the release's text ──

    private val full = "684a19c1" + "0123456789abcdef0123456789abcdef".substring(0, 32)
    private fun commitLine(hash: String = full, ms: String = "1797400680000") = "<!-- reau-dev-commit: $hash $ms -->"
    private val atDesk = DevRelease.instantOf("2026-12-18T07:29:00Z")!!
    private val commitPublished = DevRelease.instantOf("2026-12-18T05:58:00Z")!!
    private val filePublished = DevRelease.instantOf("2026-12-18T08:45:00Z")!!

    @Test
    fun `the real case, a Dev made at the desk from a newer commit than the published one put up later, is up to date`() {
        assertEquals("by the publication of the file it was wrong", Verdict.NEWER, DevRelease.verdictAt("a8ef0954c0de", "d1124a38", atDesk, filePublished))
        assertEquals("commit against commit", Verdict.UP_TO_DATE, DevRelease.verdictAt("a8ef0954c0de", "d1124a38", atDesk, filePublished, commitPublished))
        val answer = DevRelease.fromRelease(
            release(assets = listOf(devAsset("REau-Dev.apk (d1124a38)", updatedAt = "2026-12-18T08:45:00Z")), body = commitLine("d1124a38" + "0".repeat(32), commitPublished.toString())),
        ) as ReleaseCheck.Result.Latest
        assertEquals(commitPublished, answer.commitAtMs)
        assertEquals(filePublished, answer.publishedAtMs)
        assertEquals(Verdict.UP_TO_DATE, ReleaseCheck.verdictFor("0.5.0-dev+x", ReleaseCheck.Installed(true, "a8ef0954c0de", atDesk), answer))
    }

    @Test
    fun `a published commit later than the installed one is new, whatever the instant the file was put up`() {
        val installedAt = commitPublished - hour
        assertEquals(Verdict.NEWER, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", installedAt, null, commitPublished))
        assertEquals("even if the file was put up before the installed commit", Verdict.NEWER, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", installedAt, installedAt - hour, commitPublished))
        assertEquals("one millisecond later", Verdict.NEWER, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", commitPublished - 1L, filePublished - 2 * hour, commitPublished))
        assertEquals("the same instant of commit", Verdict.UP_TO_DATE, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", commitPublished, filePublished, commitPublished))
        assertEquals("an older published commit", Verdict.UP_TO_DATE, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", commitPublished + hour, filePublished, commitPublished))
        assertEquals("the same commit is up to date whatever the instants", Verdict.UP_TO_DATE, DevRelease.verdictAt("684a19c1f0e2", "684a19c1", 1L, filePublished, commitPublished))
        assertEquals("a build that does not know the instant of its commit is as before", Verdict.NEWER, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", 0L, filePublished, commitPublished))
        assertEquals(Verdict.UNKNOWN, DevRelease.verdictAt("?", "0b1c2d3e", installedAt, filePublished, commitPublished))
    }

    @Test
    fun `with no instant of the published commit the publication's instant decides, as it did`() {
        for (none in listOf(null, 0L, -7L)) {
            assertEquals("[$none] published after", Verdict.NEWER, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", filePublished - hour, filePublished, none))
            assertEquals("[$none] published before", Verdict.UP_TO_DATE, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", filePublished + hour, filePublished, none))
            assertEquals("[$none] no date either", Verdict.NEWER, DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", filePublished, null, none))
        }
        assertEquals(DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", filePublished, filePublished + hour), DevRelease.verdictAt("684a19c1f0e2", "0b1c2d3e", filePublished, filePublished + hour, null))
    }

    @Test
    fun `the line of the text counts only when it is well made and of the commit of the label`() {
        val ok = commitLine()
        assertEquals(1797400680000L, DevRelease.commitTimeOf(ok, "684a19c1"))
        assertEquals("the whole hash is the commit too", 1797400680000L, DevRelease.commitTimeOf(ok, full))
        assertEquals("seven characters are enough", 1797400680000L, DevRelease.commitTimeOf(ok, "684a19c"))
        assertEquals("between other lines", 1797400680000L, DevRelease.commitTimeOf("REau Dev.\n\n$ok\nmore\n", "684a19c1"))
        assertEquals("with the line ends of Windows", 1797400680000L, DevRelease.commitTimeOf("REau Dev.\r\n$ok\r\n", "684a19c1"))
        assertEquals("the last line with no end", 1797400680000L, DevRelease.commitTimeOf("REau Dev.\n$ok", "684a19c1"))
        assertNull("no text", DevRelease.commitTimeOf(null, "684a19c1"))
        assertNull("no line", DevRelease.commitTimeOf("REau Dev, a test build.\n", "684a19c1"))
        assertNull("a line of another commit", DevRelease.commitTimeOf(commitLine("0b1c2d3e" + "0".repeat(32)), "684a19c1"))
        assertNull("a label with a longer commit than the line has", DevRelease.commitTimeOf(commitLine("684a19c1" + "0".repeat(32)), "684a19c1f"))
        assertNull("a commit that is too short", DevRelease.commitTimeOf(ok, "684a19"))
        assertEquals("a label with upper case letters finds the line", 1797400680000L, DevRelease.commitTimeOf(ok, "684A19C1"))
        assertEquals("a label with spaces around finds the line", 1797400680000L, DevRelease.commitTimeOf(ok, " \t684a19c1\n"))
        for (bad in listOf(
            "<!-- reau-dev-commit: 684a19c1 1797400680000 -->", commitLine(ms = "yesterday"), commitLine(ms = "-5"), commitLine(ms = "0"), commitLine(ms = ""), commitLine(ms = "17974006800000000"),
            commitLine(hash = full.uppercase()), commitLine(hash = full.take(39) + "g"), "<!--reau-dev-commit: $full 1797400680000 -->", "<!-- reau-dev-commit: $full 1797400680000", "reau-dev-commit: $full 1797400680000",
            "see <!-- reau-dev-commit: $full 1797400680000 -->", "<!-- reau-dev-commit: $full 1797400680000 --> and more", "<!-- reau-dev-commit: $full 1797400680000 1 -->",
        )) assertNull("[$bad]", DevRelease.commitTimeOf(bad, "684a19c1"))
        assertEquals("a bad line before a good one does not hide it", 1797400680000L, DevRelease.commitTimeOf("${commitLine(ms = "x")}\n$ok", "684a19c1"))
        assertEquals("the first line of the commit counts", 1L + 1797400680000L, DevRelease.commitTimeOf("${commitLine("0b1c2d3e" + "0".repeat(32), "5")}\n${commitLine(ms = "1797400680001")}\n$ok", "684a19c1"))
    }

    @Test
    fun `the release's answer carries the instant of the commit from its text, and none for a text without the line or of another commit`() {
        val withLine = DevRelease.fromRelease(release(body = "REau Dev.\n\n${commitLine("684a19c1" + "0".repeat(32), "1797400680000")}\n")) as ReleaseCheck.Result.Latest
        assertEquals(1797400680000L, withLine.commitAtMs)
        assertEquals("684a19c1", withLine.commit)
        for (body in listOf(null, "", "REau Dev.", commitLine("0b1c2d3e" + "0".repeat(32)), commitLine(ms = "nope"))) {
            assertNull("[$body]", (DevRelease.fromRelease(release(body = body)) as ReleaseCheck.Result.Latest).commitAtMs)
        }
        assertNull("a release of the published app has none", (ReleaseCheck.fromFields("v0.5.0", page("v0.5.0")) as ReleaseCheck.Result.Latest).commitAtMs)
        val dev = ReleaseCheck.Result.Latest("dev-build", page("dev-build"), "0b1c2d3e", publishedAtMs = filePublished, commitAtMs = commitPublished)
        val release = ReleaseCheck.Result.Latest("v0.5.0", page("v0.5.0"), "684a19c1", publishedAtMs = filePublished, commitAtMs = commitPublished)
        assertEquals("the test build compares commit with commit", Verdict.UP_TO_DATE, ReleaseCheck.verdictFor("0.4.1-dev+x", ReleaseCheck.Installed(true, "684a19c1f0e2", atDesk), dev))
        assertEquals(Verdict.NEWER, ReleaseCheck.verdictFor("0.4.1-dev+x", ReleaseCheck.Installed(true, "684a19c1f0e2", commitPublished - hour), dev))
        assertEquals("the published app never looks at it", Verdict.NEWER, ReleaseCheck.verdictFor("0.4.1", ReleaseCheck.Installed(false, "684a19c1f0e2", atDesk), release))
    }

    @Test
    fun `the answer's body is read from the JSON as null when GitHub gives none, never as the text null`() {
        val code = java.io.File("src/main/java/com/reau/app/update/DevRelease.kt").readText()
        assertTrue(code.contains("""if (root.isNull("body")) null else root.optString("body", "")"""))
        assertTrue("the text goes into the release", code.contains("""ReleaseApk.assetsOf(root.optJSONArray("assets")), if (root.isNull("body"))"""))
        assertTrue("the label of the file is read whole as before", code.contains("""Regex("REau-Dev\\.apk \\(([0-9a-f]{7,40})\\)")"""))
        val script = java.io.File("../scripts/dev/publicar_dev.sh").readText()
        assertTrue("the script writes the line the app reads", script.contains("""LINHA_COMMIT="<!-- reau-dev-commit: ${'$'}COMMIT ${'$'}((HORA_COMMIT_S * 1000)) -->""""))
    }

    @Test
    fun `the test build's verdict goes through the instants, the published app's never does`() {
        val dev = ReleaseCheck.Result.Latest("dev-build", page("dev-build"), "0b1c2d3e", publishedAtMs = published)
        assertEquals(Verdict.NEWER, ReleaseCheck.verdictFor("0.4.1-dev+x", ReleaseCheck.Installed(true, "684a19c1f0e2", published - hour), dev))
        assertEquals("a Dev made after the pre-release", Verdict.UP_TO_DATE, ReleaseCheck.verdictFor("0.4.1-dev+x", ReleaseCheck.Installed(true, "684a19c1f0e2", published + hour), dev))
        assertEquals("a build that does not know its commit's instant", Verdict.NEWER, ReleaseCheck.verdictFor("0.4.1-dev+x", ReleaseCheck.Installed(true, "684a19c1f0e2"), dev))
        val noDate = dev.copy(publishedAtMs = null)
        assertEquals("an answer with no date", Verdict.NEWER, ReleaseCheck.verdictFor("0.4.1-dev+x", ReleaseCheck.Installed(true, "684a19c1f0e2", published + hour), noDate))
        val release = ReleaseCheck.Result.Latest("v0.5.0", page("v0.5.0"), "684a19c1", publishedAtMs = published)
        assertEquals("the published app reads the number", Verdict.NEWER, ReleaseCheck.verdictFor("0.4.1", ReleaseCheck.Installed(false, "684a19c1f0e2", published + hour), release))
        assertEquals(ReleaseCheck.Installed(false, "?", 0L), ReleaseCheck.Installed())
    }

    @Test
    fun `the instant of the commit is in the build and the screens and the job hand it over, and the date is read from the file`() {
        val build = java.io.File("build.gradle.kts").readText()
        assertTrue(build.contains("""commandLine("git", "log", "-1", "--no-show-signature", "--format=%ct")"""))
        assertTrue(build.contains("""buildConfigField("long", "GIT_COMMIT_TIME_MS", "${'$'}{buildGitCommitTimeMs}L")"""))
        assertTrue("the instant of no git is 0", build.contains(".getOrElse(0L)"))
        assertTrue("git's seconds become milliseconds", build.contains("seconds > 0L } ?: 0L) * 1000L"))
        val built = com.reau.app.BuildConfig.GIT_COMMIT_TIME_MS
        val since2026 = 1_767_225_600_000L
        assertTrue("the instant of this very build is 0 (no git) or milliseconds of a commit since 2026: $built", built == 0L || built in since2026..System.currentTimeMillis() + 24 * hour)
        for (path in listOf("ui/UpdateGroup.kt", "ui/HomeCardsFollow.kt", "update/UpdateNoticeAndroid.kt")) {
            val code = java.io.File("src/main/java/com/reau/app/$path").readText()
            val handed = Regex("""Installed\(\s*(com\.reau\.app\.)?BuildConfig\.DEBUG, (com\.reau\.app\.)?BuildConfig\.GIT_COMMIT, (com\.reau\.app\.)?BuildConfig\.GIT_COMMIT_TIME_MS,?\s*\)""")
            assertEquals(path, if (path == "ui/UpdateGroup.kt") 2 else 1, handed.findAll(code).count())
        }
        val code = java.io.File("src/main/java/com/reau/app/update/ReleaseApk.kt").readText()
        assertTrue(code.contains("""if (asset.isNull("updated_at")) null else asset.optString("updated_at", "").ifEmpty { null }"""))
        assertTrue("the date goes into the file", code.contains("""labelOf(it), updatedAtOf(it))"""))
        assertTrue(java.io.File("src/main/java/com/reau/app/update/DevRelease.kt").readText().contains("instantOf(file.updatedAt)"))
    }

    @Test
    fun `the published app keeps asking for the latest release, and only a debug build asks for the fixed pre-release`() {
        assertEquals("https://api.github.com/repos/Murkiriel/reau/releases/latest", DevRelease.urlFor(false))
        assertEquals(ReleaseCheck.URL, DevRelease.urlFor(false))
        assertEquals("https://api.github.com/repos/Murkiriel/reau/releases/tags/dev-build", DevRelease.urlFor(true))
        assertEquals("dev-build", DevRelease.TAG)
        val code = java.io.File("src/main/java/com/reau/app/update/ReleaseCheck.kt").readText()
        assertTrue("the published app's answer is read as before", code.contains("if (debugBuild) DevRelease.parse(it) else parse(it)"))
        val dev = java.io.File("src/main/java/com/reau/app/update/DevRelease.kt").readText()
        assertTrue("the release is read from GitHub's fields", listOf("\"tag_name\"", "\"html_url\"", "\"prerelease\"", "\"draft\"").all { dev.contains(it) })
    }

    @Test
    fun `the label of a file is read from the JSON as null when GitHub gives none, never as the text null`() {
        val code = java.io.File("src/main/java/com/reau/app/update/ReleaseApk.kt").readText()
        assertTrue(code.contains("""if (asset.isNull("label")) null else asset.optString("label", "")"""))
        assertTrue("the label goes into the file", code.contains("""it.optString("browser_download_url", ""), labelOf(it), updatedAtOf(it))"""))
        assertNull("a file has no label unless it is given one", ReleaseApk.Asset("REau-Dev.apk", "https://github.com/Murkiriel/reau/releases/download/dev-build/REau-Dev.apk").label)
    }

    @Test
    fun `the debug flag that the screens and the job hand to the request is the build's own`() {
        for (path in listOf("ui/UpdateGroup.kt", "update/UpdateNoticeAndroid.kt")) {
            val code = java.io.File("src/main/java/com/reau/app/$path").readText()
            assertTrue(path, code.contains("""ReleaseCheck.fetch("REau/${'$'}{BuildConfig.VERSION_NAME}", BuildConfig.DEBUG)"""))
        }
        val job = java.io.File("src/main/java/com/reau/app/update/UpdateNoticeAndroid.kt").readText()
        assertTrue(job, job.contains("ReleaseCheck.Installed(BuildConfig.DEBUG, BuildConfig.GIT_COMMIT, BuildConfig.GIT_COMMIT_TIME_MS)"))
        assertTrue("the Dev's notice has its own title", job.contains("if (BuildConfig.DEBUG) {\n                    context.getString(R.string.notif_update_dev_title)"))
    }

    @Test
    fun `the new texts are in the four languages and say the Dev is new or the latest`() {
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = java.io.File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("update_dev_newer", "update_dev_up_to_date", "notif_update_dev_title")) assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
        }
        val pt = java.io.File("src/main/res/values-pt/strings.xml").readText()
        assertTrue(pt.contains("<string name=\"notif_update_dev_title\">Há um REau Dev novo</string>"))
        assertTrue(pt.contains("<string name=\"update_dev_newer\">Há um REau Dev novo (%1\$s). Você tem o %2\$s.</string>"))
    }
}
