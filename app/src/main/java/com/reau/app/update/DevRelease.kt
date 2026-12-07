package com.reau.app.update

import com.reau.app.update.ReleaseCheck.Verdict
import com.reau.app.update.ReleaseCheck.Why
import org.json.JSONObject

/**
 * The test build's own question (R87, 06/12/2026; the fixed release, 07/12/2026). The test build, "REau Dev" (a debug build, `BuildConfig.DEBUG`), does not ask for the published
 * release but for its own newest test version, which lives in ONE fixed pre-release of the project, the tag [TAG] (`dev-latest`, title "REau Dev"): the release is the same for ever, and
 * each new test version only replaces its files and moves the tag. It reads that release ([URL], one request, no account) and takes the commit from the name of its versioned
 * file, `REau-Dev-<commit>.apk` ([commitOf]: 7 to 40 hexadecimal characters); a release without that file is a bad answer. The commit is compared with the one the installed app
 * was built from ([verdict]). "Download" opens the fixed file, `REau-Dev.apk` ([ReleaseApk.chooseApk]), in the browser: REau itself downloads and installs nothing. The published app
 * never asks this: [urlFor] gives it the latest release as always. Pure but for [parse], so the JVM tests cover [fromRelease].
 */
internal object DevRelease {
    /** The test build's release: the pre-release of the fixed tag [TAG] (not a list: a release that stays put never falls out of a page of the newest ones). */
    const val URL = "https://api.github.com/repos/Murkiriel/reau/releases/tags/dev-latest"

    /** The tag of the test build's one pre-release, which never changes. */
    const val TAG = "dev-latest"

    private val VERSIONED_APK = Regex("REau-Dev-([0-9a-f]{7,40})\\.apk")
    private const val MIN_HASH = 7

    /** The request's address: the test build's release for a test build, the latest release ([ReleaseCheck.URL]) for the published app. */
    fun urlFor(debugBuild: Boolean): String = if (debugBuild) URL else ReleaseCheck.URL

    /** The release, with the only fields that matter. */
    class Entry(
        val tagName: String,
        val htmlUrl: String,
        val prerelease: Boolean,
        val draft: Boolean = false,
        val assets: List<ReleaseApk.Asset> = emptyList(),
    )

    /** The test build's release out of GitHub's answer (a JSON object), or a bad answer. (The JSON reader is org.json, which the test JVM lacks: [fromRelease] is tested there.) */
    fun parse(json: String): ReleaseCheck.Result {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return ReleaseCheck.Result.Failed(Why.BAD_ANSWER)
        return fromRelease(
            Entry(
                root.optString("tag_name", ""), root.optString("html_url", ""), root.optBoolean("prerelease", false), root.optBoolean("draft", false),
                ReleaseApk.assetsOf(root.optJSONArray("assets")),
            ),
        )
    }

    /**
     * The answer for the [release] GitHub gave: it must have a tag (an answer without one is bad), and be the pre-release of the tag [TAG] (not a draft, not a release), else it is no test release; its commit comes from the
     * versioned file ([commitOf]); one without it, or with two files that name different commits (a publication in the middle), is a bad answer to try again later. The page is opened in the browser, so only the project's own addresses; any other falls back to the tag's page.
     */
    fun fromRelease(release: Entry): ReleaseCheck.Result {
        if (release.tagName.isBlank()) return ReleaseCheck.Result.Failed(Why.BAD_ANSWER)
        if (!release.prerelease || release.draft || release.tagName.trim() != TAG) return ReleaseCheck.Result.NoRelease
        // More than one commit in the names is a publication in the middle (or an old file not yet deleted): the fixed file may already be the new one, so no commit is told.
        val commit = release.assets.mapNotNull { commitOf(it.name) }.distinct().singleOrNull() ?: return ReleaseCheck.Result.Failed(Why.BAD_ANSWER)
        val page = release.htmlUrl.trim().takeIf { it.startsWith(ReleaseCheck.RELEASES_PREFIX) } ?: (ReleaseCheck.RELEASES_PREFIX + "releases/tag/" + TAG)
        return ReleaseCheck.Result.Latest(TAG, page, commit, ReleaseApk.chooseApk(TAG, release.assets, dev = true))
    }

    /** The commit a test build's versioned file is named for (`REau-Dev-684a19c1.apk` gives `684a19c1`): 7 to 40 characters of a hash in hexadecimal, lower case; null for any other name. */
    fun commitOf(assetName: String): String? = VERSIONED_APK.matchEntire(assetName)?.groupValues?.get(1)

    /**
     * What identifies a version in what the app keeps (the card dismissed, the version told): the tag of a release, and for the test build's fixed release, whose tag is the same
     * for every test version, the tag with the [commit]. A kept answer of the old `reau-dev-<commit>` pre-releases keeps its own tag, so what was kept before still matches.
     */
    fun keyOf(tag: String, commit: String?): String = if (commit != null && tag.trim() == TAG) "$TAG-$commit" else tag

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
