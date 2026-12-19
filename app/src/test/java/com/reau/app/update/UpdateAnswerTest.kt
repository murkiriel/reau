package com.reau.app.update

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.settings.HomeCardsStore
import com.reau.app.update.ReleaseCheck.Installed
import com.reau.app.update.UpdateCard.Line
import java.io.File
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The last good answer of the check for updates, the line of the Settings and the "New version" card of the home screen (R88, 06/12/2026): what is kept, when the card shows
 * (newer than the installed app, not dismissed for that version, gone by itself once the app is updated), the page it may open, the time of the line, and the wiring. The
 * decisions are pure ([UpdateCard]); the card and the job are read from the source.
 */
class UpdateAnswerTest {
    private val release = Installed(debugBuild = false)
    private fun answer(tag: String, commit: String? = null, at: Long = 1_000L) =
        UpdateAnswer(tag, "https://github.com/Murkiriel/reau/releases/tag/$tag", commit, at)

    // ── what is kept ──

    @Test
    fun `only an answer that names a release is kept`() {
        val latest = ReleaseCheck.Result.Latest("v0.5.0", "https://github.com/Murkiriel/reau/releases/tag/v0.5.0")
        assertEquals(UpdateAnswer("v0.5.0", latest.pageUrl, null, 42L, publishedAtMs = UpdateAnswer.NOT_GIVEN), UpdateAnswer.of(latest, 42L))
        val dev = ReleaseCheck.Result.Latest("dev-build", "https://github.com/Murkiriel/reau/releases/tag/dev-build", "684a19c1")
        assertEquals("684a19c1", UpdateAnswer.of(dev, 1L)?.commit)
        assertNull(UpdateAnswer.of(ReleaseCheck.Result.NoRelease, 1L))
        for (why in ReleaseCheck.Why.entries) assertNull("$why", UpdateAnswer.of(ReleaseCheck.Result.Failed(why), 1L))
    }

    @Test
    fun `the answer and the dismissed version are kept as written, and a failure does not erase them`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        assertNull(HomeCardsStore(prefs).updateAnswer())
        assertNull(HomeCardsStore(prefs).dismissedUpdate())
        HomeCardsStore(prefs).saveUpdateAnswer(answer("v0.5.0", at = 123_456L))
        assertEquals(answer("v0.5.0", at = 123_456L), HomeCardsStore(prefs).updateAnswer())
        HomeCardsStore(prefs).saveUpdateAnswer(answer("dev-build", commit = "684a19c1", at = 9L))
        assertEquals(answer("dev-build", commit = "684a19c1", at = 9L), HomeCardsStore(prefs).updateAnswer())
        // the next answer is a failure: nothing is written, the last good one stays
        UpdateAnswer.of(ReleaseCheck.Result.Failed(ReleaseCheck.Why.OFFLINE), 10L)?.let { HomeCardsStore(prefs).saveUpdateAnswer(it) }
        assertEquals("dev-build", HomeCardsStore(prefs).updateAnswer()?.tag)
        HomeCardsStore(prefs).dismissUpdate("dev-build-684a19c1")
        assertEquals("dev-build-684a19c1", HomeCardsStore(prefs).dismissedUpdate())
        assertEquals("a release after a test version has no commit left over", null, HomeCardsStore(prefs).also { it.saveUpdateAnswer(answer("v0.5.0")) }.updateAnswer()?.commit)
    }

    @Test
    fun `a watch hears the answer and the dismissing being written, by anyone, and nothing after it is closed`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        var heard = 0
        val watch = HomeCardsStore(prefs).watch { heard++ }
        // another instance over the same file, as the job's is
        HomeCardsStore(prefs).saveUpdateAnswer(answer("v0.5.0"))
        assertTrue("the answer written is heard: $heard", heard >= 1)
        val afterAnswer = heard
        HomeCardsStore(prefs).dismissUpdate("v0.5.0")
        assertTrue("the dismissing is heard", heard > afterAnswer)
        val afterDismiss = heard
        HomeCardsStore(prefs).setFirstSteps(com.reau.app.settings.FirstSteps.State.DONE)
        assertEquals("the first steps are not the update's", afterDismiss, heard)
        watch.close()
        HomeCardsStore(prefs).saveUpdateAnswer(answer("v0.6.0"))
        assertEquals("a closed watch hears nothing", afterDismiss, heard)
    }

    // ── the card ──

    @Test
    fun `the card shows while the kept answer is newer than the installed app`() {
        val card = UpdateCard.shown(answer("v0.5.0"), "0.4.1", release, null)
        assertNotNull(card)
        assertEquals("v0.5.0", card?.tag)
        assertEquals("https://github.com/Murkiriel/reau/releases/tag/v0.5.0", card?.pageUrl)
        assertFalse(card!!.dev)
    }

    @Test
    fun `the card goes by itself once the app is updated, with the same kept answer`() {
        val kept = answer("v0.5.0")
        assertNotNull(UpdateCard.shown(kept, "0.4.1", release, null))
        assertNull("the app is now the version", UpdateCard.shown(kept, "0.5.0", release, null))
        assertNull("or a later one", UpdateCard.shown(kept, "0.5.1", release, null))
    }

    @Test
    fun `the card is not shown with no answer or an answer that cannot be compared`() {
        assertNull(UpdateCard.shown(null, "0.4.1", release, null))
        assertNull(UpdateCard.shown(answer("nightly"), "0.4.1", release, null))
        assertNull(UpdateCard.shown(answer("v0.5.0"), "weird", release, null))
    }

    @Test
    fun `dismissing is for that version only, a newer one shows the card again`() {
        assertNull(UpdateCard.shown(answer("v0.5.0"), "0.4.1", release, "v0.5.0"))
        assertNotNull(UpdateCard.shown(answer("v0.5.1"), "0.4.1", release, "v0.5.0"))
        assertNotNull("another dismissal does not hide this one", UpdateCard.shown(answer("v0.5.0"), "0.4.1", release, "v0.4.9"))
    }

    @Test
    fun `the test build's card is by commit, says it is the Dev, and goes once it is the pre-release's commit`() {
        val dev = Installed(debugBuild = true, commit = "684a19c1f0e2")
        val newer = answer("dev-build", commit = "0b1c2d3e")
        val card = UpdateCard.shown(newer, "0.4.1-dev+26.12.06-10.00", dev, null)
        assertTrue(card!!.dev)
        assertEquals("dev-build", card.tag)
        assertEquals("dev-build-0b1c2d3e", card.key)
        assertNull("dismissed for that test version", UpdateCard.shown(newer, "0.4.1-dev+x", dev, "dev-build-0b1c2d3e"))
        assertNotNull("the next test version shows it again, though the tag is the same", UpdateCard.shown(answer("dev-build", commit = "aaaaaaaa"), "0.4.1-dev+x", dev, "dev-build-0b1c2d3e"))
        assertNotNull("dismissing the tag alone hides nothing", UpdateCard.shown(newer, "0.4.1-dev+x", dev, "dev-build"))
        assertNull("installed from that commit", UpdateCard.shown(newer, "0.4.1-dev+x", Installed(true, "0b1c2d3e9999"), null))
        assertNull("a commit that is not known cannot say", UpdateCard.shown(newer, "0.4.1-dev+x", Installed(true, "?"), null))
    }

    @Test
    fun `an answer kept by a version before the tag dev-build, of a reau-dev pre-release or the frozen dev-latest, is left out by the test build until the next check`() {
        val dev = Installed(debugBuild = true, commit = "684a19c1f0e2")
        val old = UpdateAnswer(
            "reau-dev-0b1c2d3e", "https://github.com/Murkiriel/reau/releases/tag/reau-dev-0b1c2d3e", "0b1c2d3e", 1L,
            "https://github.com/Murkiriel/reau/releases/download/reau-dev-0b1c2d3e/REau-Dev-0b1c2d3e.apk",
        )
        val frozen = UpdateAnswer(
            "dev-latest", "https://github.com/Murkiriel/reau/releases/tag/dev-latest", "0b1c2d3e", 1L,
            "https://github.com/Murkiriel/reau/releases/download/dev-latest/REau-Dev.apk", "684a19c1f0e2",
        )
        for (kept in listOf(old, frozen, frozen.copy(askedWith = null))) {
            assertTrue(kept.tag, kept.isStale(dev))
            assertNull("no card for ${kept.tag}", UpdateCard.shown(kept, "0.4.1-dev+x", dev, null))
            assertEquals("no line for ${kept.tag}", Line.NONE, UpdateCard.line(kept, "0.4.1-dev+x", dev))
        }
        // nothing in them breaks: the key and the address are read as they were, and a new answer of the tag dev-build replaces them
        assertEquals("reau-dev-0b1c2d3e", old.key)
        assertEquals("dev-latest", frozen.key)
        assertEquals(frozen.apkUrl, frozen.asLatest().apkUrl)
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        HomeCardsStore(prefs).saveUpdateAnswer(frozen)
        val fresh = UpdateAnswer.of(ReleaseCheck.Result.Latest("dev-build", "https://github.com/Murkiriel/reau/releases/tag/dev-build", "0b1c2d3e"), 2L, "684a19c1f0e2")!!
        HomeCardsStore(prefs).saveUpdateAnswer(fresh)
        assertEquals(fresh, HomeCardsStore(prefs).updateAnswer())
        assertNotNull("the new answer shows", UpdateCard.shown(fresh, "0.4.1-dev+x", dev, null))
        assertNotNull("a dismissal of the old key hides nothing of the new", UpdateCard.shown(fresh, "0.4.1-dev+x", dev, "dev-latest-0b1c2d3e"))
    }

    // ── an answer asked before the app was updated (07/12/2026) ──

    private fun asked(commit: String?, askedWith: String?, tag: String = "dev-build") =
        UpdateAnswer(tag, "https://github.com/Murkiriel/reau/releases/tag/$tag", commit, 1L, null, askedWith)

    @Test
    fun `the test build leaves out an answer that was asked with another commit installed, the one it has just installed included`() {
        // X was kept, the Dev Y came and was installed through the fixed file: the answer about X would call Y new again
        val answerAboutX = asked("0b1c2d3e", askedWith = "684a19c1f0e2")
        val beforeUpdate = Installed(true, "684a19c1f0e2")
        val afterUpdate = Installed(true, "aaaaaaaa1111")
        assertNotNull("while nothing was installed since, it is news", UpdateCard.shown(answerAboutX, "0.4.1-dev+x", beforeUpdate, null))
        assertNull(UpdateCard.shown(answerAboutX, "0.4.1-dev+x", afterUpdate, null))
        assertEquals(Line.DEV_NEWER, UpdateCard.line(answerAboutX, "0.4.1-dev+x", beforeUpdate))
        assertEquals(Line.NONE, UpdateCard.line(answerAboutX, "0.4.1-dev+x", afterUpdate))
        assertTrue(answerAboutX.isStale(afterUpdate))
        assertFalse(answerAboutX.isStale(beforeUpdate))
    }

    @Test
    fun `the commit asked with is compared by prefix in either length, and what cannot be compared is not stale`() {
        val answer = asked("0b1c2d3e", askedWith = "684a19c1")
        assertFalse("the 12 characters of the build against the 8 kept", answer.isStale(Installed(true, "684a19c1f0e2")))
        assertFalse(answer.isStale(Installed(true, "684A19C1F0E2")))
        assertTrue(answer.isStale(Installed(true, "f0e2684a19c1")))
        assertFalse("a commit that is not known now", answer.isStale(Installed(true, "?")))
        assertFalse("a commit that was not known then", asked("0b1c2d3e", askedWith = "?").isStale(Installed(true, "aaaaaaaa1111")))
        assertFalse("an answer kept by the version before has none", asked("0b1c2d3e", askedWith = null).isStale(Installed(true, "aaaaaaaa1111")))
    }

    @Test
    fun `the published app is never made to leave an answer out by it, whatever commit it was asked with`() {
        val answer = asked(null, askedWith = "684a19c1f0e2", tag = "v0.5.0")
        assertFalse(answer.isStale(Installed(false, "aaaaaaaa1111")))
        assertNotNull(UpdateCard.shown(answer, "0.4.1", Installed(false, "aaaaaaaa1111"), null))
        assertEquals(Line.NEWER, UpdateCard.line(answer, "0.4.1", Installed(false, "aaaaaaaa1111")))
        // not even an answer that carries a commit, when it is the published app that reads it
        assertFalse(asked("0b1c2d3e", askedWith = "684a19c1f0e2", tag = "v0.5.0").isStale(Installed(false, "aaaaaaaa1111")))
        // and a release answer read by the test build has no commit to compare
        assertFalse(answer.isStale(Installed(true, "aaaaaaaa1111")))
    }

    @Test
    fun `an answer is kept with the commit that was installed when it was asked`() {
        val dev = ReleaseCheck.Result.Latest("dev-build", "https://github.com/Murkiriel/reau/releases/tag/dev-build", "684a19c1")
        assertEquals("684a19c1f0e2", UpdateAnswer.of(dev, 5L, "684a19c1f0e2")?.askedWith)
        assertNull("none given, none kept", UpdateAnswer.of(dev, 5L)?.askedWith)
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        HomeCardsStore(prefs).saveUpdateAnswer(asked("684a19c1", askedWith = "0b1c2d3e0000"))
        assertEquals("0b1c2d3e0000", HomeCardsStore(prefs).updateAnswer()?.askedWith)
        HomeCardsStore(prefs).saveUpdateAnswer(asked("684a19c1", askedWith = null))
        assertNull("the next answer leaves none of the last one behind", HomeCardsStore(prefs).updateAnswer()?.askedWith)
    }

    // ── the instant of the publication (16/12/2026) ──

    private val published = DevRelease.instantOf("2026-12-16T12:00:00Z")!!
    private val hour = 3_600_000L
    private fun dated(commit: String? = "0b1c2d3e", publishedAtMs: Long? = published) =
        UpdateAnswer("dev-build", "https://github.com/Murkiriel/reau/releases/tag/dev-build", commit, 1L, null, "684a19c1f0e2", publishedAtMs)

    @Test
    fun `an answer keeps the instant of the publication, and none given is kept as not given, never as null`() {
        val withDate = ReleaseCheck.Result.Latest("dev-build", "https://github.com/Murkiriel/reau/releases/tag/dev-build", "0b1c2d3e", publishedAtMs = published)
        assertEquals(published, UpdateAnswer.of(withDate, 5L, "684a19c1f0e2")?.publishedAtMs)
        assertEquals("the answer had no date", UpdateAnswer.NOT_GIVEN, UpdateAnswer.of(withDate.copy(publishedAtMs = null), 5L, "684a19c1f0e2")?.publishedAtMs)
        assertEquals(0L, UpdateAnswer.NOT_GIVEN)
        assertEquals("a release has none either", UpdateAnswer.NOT_GIVEN, UpdateAnswer.of(ReleaseCheck.Result.Latest("v0.5.0", "https://github.com/Murkiriel/reau/releases/tag/v0.5.0"), 5L)?.publishedAtMs)
        assertEquals("the answer is given back to the comparison with its instant", published, dated().asLatest().publishedAtMs)
        assertNull("not given is no instant", dated(publishedAtMs = UpdateAnswer.NOT_GIVEN).asLatest().publishedAtMs)
        assertNull("nor is one kept by the version before", dated(publishedAtMs = null).asLatest().publishedAtMs)
    }

    @Test
    fun `the instant is written and read as it was, absent when it was none, and the next answer leaves none of the last one behind`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        HomeCardsStore(prefs).saveUpdateAnswer(dated())
        assertEquals(dated(), HomeCardsStore(prefs).updateAnswer())
        HomeCardsStore(prefs).saveUpdateAnswer(dated(publishedAtMs = UpdateAnswer.NOT_GIVEN))
        assertEquals(UpdateAnswer.NOT_GIVEN, HomeCardsStore(prefs).updateAnswer()?.publishedAtMs)
        HomeCardsStore(prefs).saveUpdateAnswer(dated(publishedAtMs = null))
        assertNull("no instant, none read", HomeCardsStore(prefs).updateAnswer()?.publishedAtMs)
    }

    @Test
    fun `a watch hears the instant being written too`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        var heard = 0
        HomeCardsStore(prefs).watch { heard++ }.use {
            prefs.edit().putLong("update_published_at", 5L).apply()
        }
        assertTrue("the instant is one of the keys of the answer", heard > 0)
    }

    @Test
    fun `the card and the line leave out a Dev older than the installed one, and show a newer one`() {
        val made = published - 2 * hour
        val newer = Installed(true, "684a19c1f0e2", made)
        val ahead = Installed(true, "684a19c1f0e2", published + hour)
        val card = UpdateCard.shown(dated(), "0.4.1-dev+x", newer, null)
        assertNotNull("published after the installed commit", card)
        assertTrue(card!!.dev)
        assertEquals(Line.DEV_NEWER, UpdateCard.line(dated(), "0.4.1-dev+x", newer))
        assertNull("published before the installed commit: nothing is offered", UpdateCard.shown(dated(), "0.4.1-dev+x", ahead, null))
        assertEquals("and it is told as the latest", Line.DEV_UP_TO_DATE, UpdateCard.line(dated(), "0.4.1-dev+x", ahead))
        assertNotNull("an answer that gave no date is a different commit, as before", UpdateCard.shown(dated(publishedAtMs = UpdateAnswer.NOT_GIVEN), "0.4.1-dev+x", ahead, null))
        assertEquals(Line.DEV_NEWER, UpdateCard.line(dated(publishedAtMs = UpdateAnswer.NOT_GIVEN), "0.4.1-dev+x", ahead))
        assertNotNull("a build with no git is as before", UpdateCard.shown(dated(), "0.4.1-dev+x", Installed(true, "684a19c1f0e2"), null))
    }

    @Test
    fun `an answer kept by the version before has no instant, and a test build that knows the instant of its commit leaves it out until the next check`() {
        val before = dated(publishedAtMs = null)
        val ahead = Installed(true, "684a19c1f0e2", published + hour)
        assertTrue(before.isStale(ahead))
        assertTrue("whatever the instant of the commit", before.isStale(Installed(true, "684a19c1f0e2", 1L)))
        assertNull("it does not show as a new Dev", UpdateCard.shown(before, "0.4.1-dev+x", ahead, null))
        assertEquals(Line.NONE, UpdateCard.line(before, "0.4.1-dev+x", ahead))
        assertFalse("a build that does not know the instant keeps it, as before", before.isStale(Installed(true, "684a19c1f0e2")))
        assertNotNull(UpdateCard.shown(before, "0.4.1-dev+x", Installed(true, "684a19c1f0e2"), null))
        assertFalse("an answer asked by this version is not stale for that", dated().isStale(ahead))
        assertFalse("nor one that was asked and had no date", dated(publishedAtMs = UpdateAnswer.NOT_GIVEN).isStale(ahead))
        assertFalse("the published app is never made to leave an answer out by it", before.copy(tag = "v0.5.0", commit = null).isStale(Installed(false, "684a19c1f0e2", published)))
        assertFalse("nor an answer of a release in the test build", before.copy(tag = "v0.5.0", commit = null).isStale(ahead))
        assertFalse("nor the published app with a commit in the answer", before.isStale(Installed(false, "684a19c1f0e2", published)))
    }

    // ── the instant of the published commit (18/12/2026) ──

    private val commitAt = DevRelease.instantOf("2026-12-18T05:58:00Z")!!
    private val filePutUp = DevRelease.instantOf("2026-12-18T08:45:00Z")!!
    private val atDesk = DevRelease.instantOf("2026-12-18T07:29:00Z")!!
    private fun committed(commitAtMs: Long? = commitAt, publishedAtMs: Long? = filePutUp) = dated(publishedAtMs = publishedAtMs).copy(commitAtMs = commitAtMs)

    @Test
    fun `an answer keeps the instant of the published commit, and none given is kept as none`() {
        val latest = ReleaseCheck.Result.Latest("dev-build", "https://github.com/Murkiriel/reau/releases/tag/dev-build", "0b1c2d3e", publishedAtMs = filePutUp, commitAtMs = commitAt)
        assertEquals(commitAt, UpdateAnswer.of(latest, 5L, "684a19c1f0e2")?.commitAtMs)
        assertNull("none in the answer, none kept", UpdateAnswer.of(latest.copy(commitAtMs = null), 5L, "684a19c1f0e2")?.commitAtMs)
        assertEquals("the answer is given back to the comparison with it", commitAt, committed().asLatest().commitAtMs)
        assertNull(committed(commitAtMs = null).asLatest().commitAtMs)
        assertNull("an instant that is no instant is not given back", committed(commitAtMs = 0L).asLatest().commitAtMs)
        assertNull(committed(commitAtMs = -4L).asLatest().commitAtMs)
    }

    @Test
    fun `the instant of the published commit is written and read as it was, and an answer kept before has none`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        HomeCardsStore(prefs).saveUpdateAnswer(committed())
        assertEquals(committed(), HomeCardsStore(prefs).updateAnswer())
        HomeCardsStore(prefs).saveUpdateAnswer(committed(commitAtMs = null))
        assertNull("the next answer leaves none of the last one behind", HomeCardsStore(prefs).updateAnswer()?.commitAtMs)
        assertFalse("and no key is left", prefs.contains("update_commit_at"))
        // an answer written by the version before has no such key at all
        val old = KeystoreBackedPrefsTest.FakePrefs()
        old.edit().putString("update_tag", "dev-build").putString("update_page", "https://github.com/Murkiriel/reau/releases/tag/dev-build").putString("update_commit", "0b1c2d3e")
            .putLong("update_at", 1L).putString("update_asked_with", "684a19c1f0e2").putLong("update_published_at", filePutUp).apply()
        val read = HomeCardsStore(old).updateAnswer()!!
        assertNull(read.commitAtMs)
        assertEquals(filePutUp, read.publishedAtMs)
        assertEquals(dated(publishedAtMs = filePutUp), read)
        assertTrue("a watch hears it written", run {
            var heard = 0
            HomeCardsStore(prefs).watch { heard++ }.use { prefs.edit().putLong("update_commit_at", 5L).apply() }
            heard > 0
        })
    }

    @Test
    fun `the real case in the card and the line, a Dev made at the desk is not offered the older commit put up later, and an answer kept before is read as before`() {
        val desk = Installed(true, "684a19c1f0e2", atDesk)
        assertNull("commit against commit: nothing to offer", UpdateCard.shown(committed(), "0.5.0-dev+x", desk, null))
        assertEquals(Line.DEV_UP_TO_DATE, UpdateCard.line(committed(), "0.5.0-dev+x", desk))
        assertNotNull("an answer kept before has no commit instant: by the publication, as always", UpdateCard.shown(committed(commitAtMs = null), "0.5.0-dev+x", desk, null))
        assertEquals(Line.DEV_NEWER, UpdateCard.line(committed(commitAtMs = null), "0.5.0-dev+x", desk))
        val older = Installed(true, "684a19c1f0e2", commitAt - hour)
        assertNotNull("a really newer commit is offered", UpdateCard.shown(committed(), "0.5.0-dev+x", older, null))
        assertEquals(Line.DEV_NEWER, UpdateCard.line(committed(), "0.5.0-dev+x", older))
    }

    @Test
    fun `the answer with the instant of the published commit is not stale for lacking the instant of the publication, and the one with neither still is`() {
        val ahead = Installed(true, "684a19c1f0e2", atDesk)
        assertFalse(committed().isStale(ahead))
        assertFalse("the commit's instant settles it without the file's", committed(publishedAtMs = null).isStale(ahead))
        assertTrue("neither instant: as before", committed(commitAtMs = null, publishedAtMs = null).isStale(ahead))
        assertFalse("a build that does not know its commit's instant", committed(commitAtMs = null, publishedAtMs = null).isStale(Installed(true, "684a19c1f0e2")))
        assertNull("the answer of the commit alone is compared by it", UpdateCard.shown(committed(publishedAtMs = null), "0.5.0-dev+x", ahead, null))
        assertTrue("the other reasons of staleness hold", committed().copy(tag = "dev-latest").isStale(ahead))
        assertTrue(committed().copy(askedWith = "0b1c2d3e0000").isStale(ahead))
    }

    @Test
    fun `the Settings' line and button leave the stale answer out too`() {
        val group = source("ui/UpdateGroup.kt")
        assertTrue(group.contains("stored?.takeIf { state == UpdateState.Idle && !it.isStale(installed) }?.asLatest()"))
        assertTrue(source("update/UpdateAnswer.kt").contains("if (answer.isStale(installed)) return null"))
        assertTrue(source("update/UpdateAnswer.kt").contains("if (answer.isStale(installed)) return Line.NONE"))
    }

    @Test
    fun `the published app ignores the commit of a kept answer`() {
        assertEquals(false, UpdateCard.shown(answer("v0.5.0", commit = "0b1c2d3e"), "0.4.1", release, null)?.dev)
    }

    @Test
    fun `a page that is not the project's is not opened, the project's releases are`() {
        assertEquals("https://github.com/Murkiriel/reau/releases/tag/v0.5.0", UpdateCard.safePage("https://github.com/Murkiriel/reau/releases/tag/v0.5.0"))
        for (bad in listOf("", "https://evil.example/x", "http://github.com/Murkiriel/reau/", "https://github.com/Someone/else/releases", "javascript:alert(1)")) {
            assertEquals(bad, "https://github.com/Murkiriel/reau/releases", UpdateCard.safePage(bad))
        }
    }

    // ── the line ──

    @Test
    fun `the line says newer or up to date by number for the published app and by commit for the test build`() {
        assertEquals(Line.NEWER, UpdateCard.line(answer("v0.5.0"), "0.4.1", release))
        assertEquals(Line.UP_TO_DATE, UpdateCard.line(answer("v0.5.0"), "0.5.0", release))
        assertEquals(Line.NONE, UpdateCard.line(null, "0.4.1", release))
        assertEquals(Line.NONE, UpdateCard.line(answer("nightly"), "0.4.1", release))
        val dev = Installed(true, "684a19c1f0e2")
        assertEquals(Line.DEV_NEWER, UpdateCard.line(answer("dev-build", "0b1c2d3e"), "0.4.1-dev+x", dev))
        assertEquals(Line.DEV_UP_TO_DATE, UpdateCard.line(answer("dev-build", "684a19c1"), "0.4.1-dev+x", dev))
        assertEquals(Line.NONE, UpdateCard.line(answer("dev-build", "684a19c1"), "0.4.1-dev+x", Installed(true, "?")))
    }

    @Test
    fun `the time is the hour and minute on the day it was asked, and the day and time on another`() {
        val zone = ZoneId.of("UTC")
        val at = java.time.Instant.parse("2026-12-06T14:32:10Z").toEpochMilli()
        val sameDay = UpdateCard.stamp(at, java.time.Instant.parse("2026-12-06T23:59:00Z").toEpochMilli(), zone) { "other" }
        assertEquals("14:32", sameDay.text)
        assertTrue(sameDay.sameDay)
        val next = UpdateCard.stamp(at, java.time.Instant.parse("2026-12-07T00:01:00Z").toEpochMilli(), zone) { "05/12 14:32" }
        assertEquals("05/12 14:32", next.text)
        assertFalse(next.sameDay)
        // the day is the zone's own: a few minutes after midnight in another zone is another day
        val paris = UpdateCard.stamp(at, java.time.Instant.parse("2026-12-06T23:30:00Z").toEpochMilli(), ZoneId.of("Europe/Paris")) { "x" }
        assertFalse(paris.sameDay)
    }

    // ── the wiring, read from the source ──

    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the button and the daily job keep the answer in the same place, and the job keeps its own record of what it told`() {
        val job = source("update/UpdateNoticeAndroid.kt")
        assertTrue(job.contains("UpdateAnswer.of(result, System.currentTimeMillis(), BuildConfig.GIT_COMMIT)?.let { HomeCardsStore.open(context).saveUpdateAnswer(it) }"))
        assertTrue("the answer is kept before the decision", job.indexOf("saveUpdateAnswer(it)") in 0 until job.indexOf("val decision = UpdateNotice.decide("))
        // one notification per version: the record of the notice is untouched, and apart from the card's dismissing
        assertTrue(job.contains("private const val KEY_LAST_TOLD = \"last_told_tag\"") && job.contains("putString(KEY_LAST_TOLD, result.key)"))
        assertFalse("the job does not read the card's dismissing", job.contains("dismissedUpdate"))
        val store = source("settings/HomeCardsStore.kt")
        assertFalse("the card's dismissing does not touch the notice's record", store.contains("last_told") || store.contains("update_notice"))
        val group = source("ui/UpdateGroup.kt")
        assertTrue(group.contains("UpdateAnswer.of(result, System.currentTimeMillis(), BuildConfig.GIT_COMMIT)?.let {") && group.contains("cards.saveUpdateAnswer(it)"))
        assertTrue("until the next check the line shows the kept answer", group.contains("UpdateState.Idle -> storedMessage(stored, current) ?: stringResource(R.string.update_sub_idle, current)"))
    }

    @Test
    fun `the activity reads the answer again at each return and each screen left, and the card goes through the main screen`() {
        val activity = source("MainActivity.kt") + source("ui/HomeCardsFollow.kt")
        assertTrue(activity.contains("val (updateCard, dismissUpdate) = com.reau.app.ui.rememberUpdateCard(homeCards, listOf(onScreen, nav.inSettings, nav.page))"))
        assertTrue(activity.contains("LaunchedEffect(refresh) {") && activity.contains("answer = homeCards.updateAnswer()") && activity.contains("dismissed = homeCards.dismissedUpdate()"))
        assertTrue(activity.contains("com.reau.app.update.UpdateCard.shown(answer, com.reau.app.BuildConfig.VERSION_NAME, installed, dismissed)"))
        assertTrue(activity.contains("homeCards.dismissUpdate(it.key)"))
        assertTrue("the card follows what the job writes at once, and stops listening", source("ui/HomeCardsFollow.kt").substringAfter("val watch = homeCards.watch {").contains("onDispose { watch.close() }"))
        assertTrue(activity.contains("DisposableEffect(homeCards) {"))
        assertFalse("the dismissing does not touch what the notice told", activity.contains("last_told_tag") || activity.contains("\"update_notice\""))
        assertTrue(activity.contains("updateCard = home.updateCard, onDismissUpdate = home.dismissUpdate,"))
        val main = source("ui/MainScreen.kt")
        assertTrue(main.contains("extras.updateCard?.let { UpdateAvailableCard(it, extras.onDismissUpdate) }"))
        val card = source("ui/UpdateCardView.kt")
        for (tag in listOf("\"update_card\"", "\"update_card_download\"", "\"update_card_see\"", "\"update_card_dismiss\"")) assertTrue(tag, card.contains(tag))
        assertTrue("the page is the project's own", card.contains("UpdateCard.safePage(info.pageUrl)"))
        assertTrue("the Dev says Dev", card.contains("if (info.dev) stringResource(R.string.update_card_title_dev)"))
        assertTrue("the Settings' button opens the same checked page", source("ui/UpdateGroup.kt").contains("uri.openUri(UpdateCard.safePage(url))"))
    }

    @Test
    fun `the card dismissed and the version told are kept by the key of the version, so one test version does not hide the next`() {
        assertTrue(source("update/UpdateAnswer.kt").contains("UpdateCardInfo(answer.tag, answer.pageUrl, dev = dev, apkUrl = answer.asLatest().apkUrl, key = answer.key)"))
        val follow = source("ui/HomeCardsFollow.kt")
        assertTrue(follow.contains("homeCards.dismissUpdate(it.key)") && follow.contains("dismissed = it.key"))
        assertFalse("the dismissing is not by the tag", follow.contains("dismissUpdate(it.tag)") || follow.contains("dismissed = it.tag"))
        val job = source("update/UpdateNoticeAndroid.kt")
        assertTrue(job.contains("putString(KEY_LAST_TOLD, result.key)"))
        assertFalse(job.contains("putString(KEY_LAST_TOLD, result.tag)"))
        assertTrue("the notice compares the key", source("update/UpdateNotice.kt").contains("if (latest.key == lastTold) Decision.ALREADY_TOLD else Decision.NOTIFY"))
        assertTrue("the answer's key is the version's", source("update/UpdateAnswer.kt").contains("val key: String get() = DevRelease.keyOf(tag, commit)"))
        assertTrue(source("update/ReleaseCheck.kt").contains("val key: String get() = DevRelease.keyOf(tag, commit)"))
    }

    @Test
    fun `the texts of the line and the card are in the four languages, and the Portuguese ones are the ones asked`() {
        val names = listOf(
            "update_checked_at", "update_checked_on", "update_stored_newer", "update_stored_up_to_date", "update_stored_dev_newer", "update_stored_dev_up_to_date",
            "update_card_title", "update_card_title_dev", "update_card_text", "update_card_see", "update_card_dismiss",
        )
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in names) assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
        }
        val pt = File("src/main/res/values-pt/strings.xml").readText()
        for (line in listOf(
            "<string name=\"update_checked_at\">Verificado às %1\$s:</string>", "<string name=\"update_stored_newer\">há a %1\$s.</string>",
            "<string name=\"update_stored_up_to_date\">está atualizado.</string>", "<string name=\"update_card_title\">Nova versão disponível: %1\$s</string>",
            "<string name=\"update_card_title_dev\">Novo REau Dev</string>", "<string name=\"update_card_see\">Ver</string>", "<string name=\"update_card_dismiss\">Dispensar</string>",
        )) assertTrue(line, pt.contains(line))
    }
}
