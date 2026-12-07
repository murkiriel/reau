package com.reau.app.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.update.ReleaseCheck.Why
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The JSON of GitHub's answer, read by org.json (which the test JVM lacks): the rest of the check is in ReleaseCheckTest. */
@RunWith(AndroidJUnit4::class)
class ReleaseCheckJsonTest {
    /** The shape of GitHub's "latest release": other `html_url`s nest in the author and the assets, the release's own is on top. */
    private val answer = """{"url":"https://api.github.com/repos/Murkiriel/reau/releases/1","html_url":"https://github.com/Murkiriel/reau/releases/tag/v0.2.0",
        "id":1,"author":{"login":"x","html_url":"https://github.com/x"},"tag_name":"v0.2.0","name":"REau 0.2.0","draft":false,"prerelease":false,
        "assets":[{"name":"REau-0.2.0-completa.apk","browser_download_url":"https://github.com/Murkiriel/reau/releases/download/v0.2.0/REau-0.2.0-completa.apk"},
        {"name":"REau-0.2.0.apk","browser_download_url":"https://github.com/Murkiriel/reau/releases/download/v0.2.0/REau-0.2.0.apk","uploader":{"html_url":"https://github.com/x"}}],
        "body":"a \"quoted\" note, with { braces } and a tag_name text"}"""

    @Test
    fun theReleaseIsReadFromTheTopOfTheAnswer() {
        val latest = ReleaseCheck.parse(answer) as ReleaseCheck.Result.Latest
        assertEquals("v0.2.0", latest.tag)
        assertEquals("https://github.com/Murkiriel/reau/releases/tag/v0.2.0", latest.pageUrl)
    }

    @Test
    fun theApkIsReadFromTheAssetsOfTheAnswer() {
        val latest = ReleaseCheck.parse(answer) as ReleaseCheck.Result.Latest
        assertEquals("https://github.com/Murkiriel/reau/releases/download/v0.2.0/REau-0.2.0.apk", latest.apkUrl)
        val none = ReleaseCheck.parse("""{"tag_name":"v0.2.0","html_url":"https://github.com/Murkiriel/reau/releases/tag/v0.2.0"}""") as ReleaseCheck.Result.Latest
        assertEquals(null, none.apkUrl)
        val odd = ReleaseCheck.parse("""{"tag_name":"v0.2.0","assets":[1,"x",{"name":"REau.apk"},{"browser_download_url":"https://github.com/Murkiriel/reau/releases/download/v0.2.0/REau.apk"}]}""")
        assertEquals(null, (odd as ReleaseCheck.Result.Latest).apkUrl)
    }

    @Test
    fun whatIsNotAReleaseIsABadAnswerAndNeverACrash() {
        for (bad in listOf("", "not json", "{}", """{"tag_name":""}""", """{"tag_name":"nightly"}""", "[]", """{"message":"Not Found"}""")) {
            assertEquals(bad, ReleaseCheck.Result.Failed(Why.BAD_ANSWER), ReleaseCheck.parse(bad))
        }
    }

    /** The shape of GitHub's list of releases: pre-releases and releases mixed, the newest first, other `html_url`s nested in the authors and assets. */
    private val list = """[
        {"html_url":"https://github.com/Murkiriel/reau/releases/tag/v0.5.0","tag_name":"v0.5.0","draft":false,"prerelease":false,"author":{"html_url":"https://github.com/x"}},
        {"html_url":"https://github.com/Murkiriel/reau/releases/tag/reau-dev-684a19c1","tag_name":"reau-dev-684a19c1","draft":false,"prerelease":true,
         "author":{"html_url":"https://github.com/x"},
         "assets":[{"name":"REau-Dev-684a19c1.apk","browser_download_url":"https://github.com/Murkiriel/reau/releases/download/reau-dev-684a19c1/REau-Dev-684a19c1.apk"}],"body":"a \"quoted\" note and a tag_name text"},
        {"html_url":"https://github.com/Murkiriel/reau/releases/tag/reau-dev-0b1c2d3e","tag_name":"reau-dev-0b1c2d3e","draft":false,"prerelease":true}]"""

    @Test
    fun theTestPreReleaseIsReadFromTheListAndTheReleaseBeforeItIsLeftAlone() {
        val latest = DevRelease.parseList(list) as ReleaseCheck.Result.Latest
        assertEquals("reau-dev-684a19c1", latest.tag)
        assertEquals("684a19c1", latest.commit)
        assertEquals("https://github.com/Murkiriel/reau/releases/tag/reau-dev-684a19c1", latest.pageUrl)
        assertEquals("https://github.com/Murkiriel/reau/releases/download/reau-dev-684a19c1/REau-Dev-684a19c1.apk", latest.apkUrl)
    }

    @Test
    fun aListWithNoTestPreReleaseIsNoReleaseAndWhatIsNotAListIsABadAnswer() {
        assertEquals(ReleaseCheck.Result.NoRelease, DevRelease.parseList("[]"))
        assertEquals(ReleaseCheck.Result.NoRelease, DevRelease.parseList("""[{"tag_name":"v0.5.0","html_url":"","prerelease":false}]"""))
        for (bad in listOf("", "not json", "{}", """{"message":"Not Found"}""")) {
            assertEquals(bad, ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.parseList(bad))
        }
    }
}
