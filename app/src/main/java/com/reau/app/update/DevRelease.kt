package com.reau.app.update

import com.reau.app.update.ReleaseCheck.Verdict
import com.reau.app.update.ReleaseCheck.Why
import org.json.JSONArray

/**
 * The test build's own question (R87, 06/12/2026). The test build, "REau Dev" (a debug build, `BuildConfig.DEBUG`), does not ask for the published release but for its own
 * newest test version: it lists the project's latest releases ([URL], the same single request, no account), takes the first PRE-release whose tag begins with [TAG_PREFIX]
 * (`reau-dev-684a19c1`: the end of the tag is the commit it was built from) and compares that commit with the one the installed app was built from ([verdict]). The page is the
 * pre-release's, opened in the browser only under the project's own address ([ReleaseCheck.RELEASES_PREFIX]), and so is its `REau-Dev*.apk` ([ReleaseCheck.chooseApk]): "Download"
 * opens it in the browser, REau itself downloads and installs nothing. The published app never asks
 * it: [urlFor] gives it the latest release as always. Pure but for [parseList], so the JVM tests cover [fromEntries].
 */
internal object DevRelease {
    /** The list the test build reads: the project's ten latest releases, pre-releases among them. */
    const val URL = "https://api.github.com/repos/Murkiriel/reau/releases?per_page=10"

    /** What a test build's pre-release tag begins with; the rest is the commit's hash (`reau-dev-684a19c1`). */
    const val TAG_PREFIX = "reau-dev-"

    private const val MIN_HASH = 7
    private const val MAX_HASH = 40

    /** The request's address: the release list for a test build, the latest release ([ReleaseCheck.URL]) for the published app. */
    fun urlFor(debugBuild: Boolean): String = if (debugBuild) URL else ReleaseCheck.URL

    /** One release of GitHub's list, with the only fields that matter. */
    class Entry(
        val tagName: String,
        val htmlUrl: String,
        val prerelease: Boolean,
        val draft: Boolean = false,
        val assets: List<ReleaseCheck.Asset> = emptyList(),
    )

    /** The test build's pre-release out of GitHub's list (a JSON array), or a bad answer. (The JSON reader is org.json, which the test JVM lacks: [fromEntries] is tested there.) */
    fun parseList(json: String): ReleaseCheck.Result {
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return ReleaseCheck.Result.Failed(Why.BAD_ANSWER)
        val entries = (0 until array.length()).mapNotNull { array.optJSONObject(it) }.map {
            Entry(
                it.optString("tag_name", ""), it.optString("html_url", ""), it.optBoolean("prerelease", false), it.optBoolean("draft", false),
                ReleaseCheck.assetsOf(it.optJSONArray("assets")),
            )
        }
        return fromEntries(entries)
    }

    /**
     * The test build's pre-release out of the list, in the order GitHub gives it (the newest first): the first that is a pre-release (not a draft) with a tag that begins with
     * [TAG_PREFIX]. None of them is no release; one whose tag does not end with a hash ([commitOf]) is a bad answer, never skipped for an older one (that would call a build "new"
     * that is not). The page is opened in the browser, so only the project's own addresses; any other falls back to the tag's page.
     */
    fun fromEntries(entries: List<Entry>): ReleaseCheck.Result {
        val first = entries.firstOrNull { it.prerelease && !it.draft && it.tagName.trim().startsWith(TAG_PREFIX) } ?: return ReleaseCheck.Result.NoRelease
        val tag = first.tagName.trim()
        val commit = commitOf(tag) ?: return ReleaseCheck.Result.Failed(Why.BAD_ANSWER)
        val page = first.htmlUrl.trim().takeIf { it.startsWith(ReleaseCheck.RELEASES_PREFIX) } ?: (ReleaseCheck.RELEASES_PREFIX + "releases/tag/" + tag)
        return ReleaseCheck.Result.Latest(tag, page, commit, ReleaseCheck.chooseApk(tag, first.assets, dev = true))
    }

    /** The commit a test build's tag ends with (`reau-dev-684a19c1` gives `684a19c1`): 7 to 40 characters of a hash in hexadecimal, lower case; null for any other tag. */
    fun commitOf(tag: String): String? {
        val whole = tag.trim()
        val hash = whole.removePrefix(TAG_PREFIX)
        return hash.takeIf { it.length != whole.length && it.length in MIN_HASH..MAX_HASH && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    /**
     * Whether the test build [installed] (the commit it was built from, the 12 characters of `BuildConfig.GIT_COMMIT`, or `?` outside a git checkout) is the one the pre-release was
     * built from, [published] (the 8 or more the tag carries): one is the start of the other. A commit that is not known cannot be compared. Different is "new": a test build is
     * not ordered by number, the pre-release is the newest the project published.
     */
    fun verdict(installed: String, published: String): Verdict {
        val have = installed.trim().lowercase()
        val there = published.trim().lowercase()
        if (have.length < MIN_HASH || there.length < MIN_HASH) return Verdict.UNKNOWN
        return if (have.startsWith(there) || there.startsWith(have)) Verdict.UP_TO_DATE else Verdict.NEWER
    }
}
