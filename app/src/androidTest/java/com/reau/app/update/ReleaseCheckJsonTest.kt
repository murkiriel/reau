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

    /** The shape of GitHub's answer for the fixed pre-release: other `html_url`s nested in the author and the assets, the commit in the `label` of the one file, a text in the body that looks like a field. */
    private fun devRelease(label: String = """"label":"REau-Dev.apk (684a19c1)"""", updatedAt: String = """"updated_at":"2026-12-16T12:00:00Z"""",
        body: String = "\"a \\\"quoted\\\" note and a tag_name text\"",
    ) = """{"html_url":"https://github.com/Murkiriel/reau/releases/tag/dev-build","tag_name":"dev-build","draft":false,"prerelease":true,
        "author":{"html_url":"https://github.com/x"},
        "assets":[{"name":"REau-Dev.apk",$label,"created_at":"2026-12-16T11:59:58Z",$updatedAt,"content_type":"application/vnd.android.package-archive","browser_download_url":"https://github.com/Murkiriel/reau/releases/download/dev-build/REau-Dev.apk"}],
        "body":$body}"""

    @Test
    fun theTestPreReleaseIsReadFromItsAnswerWithTheCommitOfTheLabelOfTheOneFileAndThatFileToDownload() {
        val latest = DevRelease.parse(devRelease()) as ReleaseCheck.Result.Latest
        assertEquals("dev-build", latest.tag)
        assertEquals("684a19c1", latest.commit)
        assertEquals("https://github.com/Murkiriel/reau/releases/tag/dev-build", latest.pageUrl)
        assertEquals("https://github.com/Murkiriel/reau/releases/download/dev-build/REau-Dev.apk", latest.apkUrl)
    }

    @Test
    fun theInstantTheFileWasPublishedAtIsItsUpdatedAtAndNoneWhenTheAnswerGivesNoneOrNoDate() {
        val published = DevRelease.instantOf("2026-12-16T12:00:00Z")
        assertEquals(published, (DevRelease.parse(devRelease()) as ReleaseCheck.Result.Latest).publishedAtMs)
        for (updatedAt in listOf(""""updated_at":null""", "\"updated_at\":\"\"", """"updated_at":"yesterday"""", """"updated_at":12345""")) {
            val latest = DevRelease.parse(devRelease(updatedAt = updatedAt)) as ReleaseCheck.Result.Latest
            assertEquals(updatedAt, null, latest.publishedAtMs)
            assertEquals("the rest of the answer is read as before", "684a19c1", latest.commit)
        }
        val files = ReleaseApk.assetsOf(org.json.JSONObject(devRelease(updatedAt = """"updated_at":null""")).getJSONArray("assets"))
        assertEquals(null, files.single().updatedAt)
        assertEquals("2026-12-16T12:00:00Z", ReleaseApk.assetsOf(org.json.JSONObject(devRelease()).getJSONArray("assets")).single().updatedAt)
    }

    @Test
    fun theInstantOfTheCommitIsReadFromTheLineOfTheBodyAndNoneWhenTheBodyHasNoneIsNullOrIsOfAnotherCommit() {
        val line = "<!-- reau-dev-commit: 684a19c1" + "0".repeat(32) + " 1797400680000 -->"
        val withLine = DevRelease.parse(devRelease(body = "\"REau Dev.\\n\\n$line\\n\"")) as ReleaseCheck.Result.Latest
        assertEquals(1797400680000L, withLine.commitAtMs)
        assertEquals("684a19c1", withLine.commit)
        for (body in listOf("null", "\"\"", "\"no line\"", "\"<!-- reau-dev-commit: 0b1c2d3e" + "0".repeat(32) + " 1797400680000 -->\"", "12345")) {
            val latest = DevRelease.parse(devRelease(body = body)) as ReleaseCheck.Result.Latest
            assertEquals(body, null, latest.commitAtMs)
            assertEquals("the rest of the answer is read as before", "684a19c1", latest.commit)
        }
        assertEquals("the body of the default answer has no line", null, (DevRelease.parse(devRelease()) as ReleaseCheck.Result.Latest).commitAtMs)
    }

    @Test
    fun aLabelThatIsNullAbsentOrOfAnotherFormIsABadAnswerAndNeverTheTextNull() {
        for (label in listOf(""""label":null""", "", """"label":""""", """"label":"null"""", """"label":"REau-Dev.apk"""", """"label":"REau-Dev.apk (xyz)"""", """"label":"REau Dev 684a19c1"""", """"label":"REau-Dev-684a19c1.apk"""", """"label":12345678""")) {
            assertEquals(label, ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.parse(devRelease(label)))
        }
        val files = ReleaseApk.assetsOf(org.json.JSONObject(devRelease(""""label":null""")).getJSONArray("assets"))
        assertEquals(null, files.single().label)
        assertEquals("REau-Dev.apk (684a19c1)", ReleaseApk.assetsOf(org.json.JSONObject(devRelease()).getJSONArray("assets")).single().label)
    }

    @Test
    fun aReleaseThatIsNotTheTestPreReleaseIsNoReleaseAndWhatIsNotOneIsABadAnswer() {
        assertEquals(ReleaseCheck.Result.NoRelease, DevRelease.parse("""{"tag_name":"v0.5.0","html_url":"","prerelease":false}"""))
        assertEquals(ReleaseCheck.Result.NoRelease, DevRelease.parse(devRelease().replace(""""prerelease":true""", """"prerelease":false""")))
        assertEquals("the frozen tag is not read", ReleaseCheck.Result.NoRelease, DevRelease.parse(devRelease().replace(""""tag_name":"dev-build"""", """"tag_name":"dev-latest"""")))
        assertEquals("no file with the commit", ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.parse("""{"tag_name":"dev-build","prerelease":true,"assets":[]}"""))
        for (bad in listOf("", "not json", "{}", "[]", """{"message":"Not Found"}""")) {
            assertEquals(bad, ReleaseCheck.Result.Failed(Why.BAD_ANSWER), DevRelease.parse(bad))
        }
    }
}
