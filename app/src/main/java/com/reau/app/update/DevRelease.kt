package com.reau.app.update

import com.reau.app.update.ReleaseCheck.Verdict
import com.reau.app.update.ReleaseCheck.Why
import org.json.JSONObject
import java.time.Instant

/**
 * The test build's own question (R87, 06/12/2026; the fixed release, 07/12/2026; one file with the commit in its label, 08/12/2026; the label written like the file's name, 09/12/2026). The test build, "REau Dev" (a debug build, `BuildConfig.DEBUG`), does not ask for the published
 * release but for its own newest test version, which lives in ONE fixed pre-release of the project, the tag [TAG] (`dev-build`, title "REau Dev"): the release is the same for ever, and
 * each new test version only replaces its one file and moves the tag. It reads that release ([URL], one request, no account), finds its one file, `REau-Dev.apk` ([ReleaseApk.DEV_FIXED_APK]),
 * and takes the commit from the LABEL of that file, `REau-Dev.apk (<commit>)` ([commitOf]: 7 to 40 hexadecimal characters, which GitHub gives back as the asset's `label`); a release without
 * that file, or whose label is missing or of another form, is a bad answer. The commit is compared with the one the installed app was built from ([verdict]). "Download" opens
 * that same file's address ([ReleaseApk.chooseApk]) in the browser: REau itself downloads and installs nothing. The published app never asks this: [urlFor] gives it the latest release as
 * always. The earlier fixed tag, `dev-latest`, was left frozen (immutable releases) and is not read any more. Pure but for [parse], so the JVM tests cover [fromRelease].
 */
internal object DevRelease {
    /** The test build's release: the pre-release of the fixed tag [TAG] (not a list: a release that stays put never falls out of a page of the newest ones). */
    const val URL = "https://api.github.com/repos/Murkiriel/reau/releases/tags/dev-build"

    /** The tag of the test build's one pre-release, which never changes. */
    const val TAG = "dev-build"

    private val LABEL = Regex("REau-Dev\\.apk \\(([0-9a-f]{7,40})\\)")

    /** The line `scripts/dev/publicar_dev.sh` adds to the release's text (an HTML comment, invisible on the page): `<!-- reau-dev-commit: <the 40 characters of the commit> <its time, milliseconds since 1970> -->`. */
    private val COMMIT_LINE = Regex("(?m)^<!-- reau-dev-commit: ([0-9a-f]{40}) ([0-9]{1,15}) -->[ \\t\\r]*$")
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
        val body: String? = null,
    )

    /** The test build's release out of GitHub's answer (a JSON object), or a bad answer. (The JSON reader is org.json, which the test JVM lacks: [fromRelease] is tested there.) */
    fun parse(json: String): ReleaseCheck.Result {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return ReleaseCheck.Result.Failed(Why.BAD_ANSWER)
        return fromRelease(
            Entry(
                root.optString("tag_name", ""), root.optString("html_url", ""), root.optBoolean("prerelease", false), root.optBoolean("draft", false),
                ReleaseApk.assetsOf(root.optJSONArray("assets")), if (root.isNull("body")) null else root.optString("body", ""),
            ),
        )
    }

    /**
     * The answer for the [release] GitHub gave: it must have a tag (an answer without one is bad), and be the pre-release of the tag [TAG] (not a draft, not a release), else it is no test release; its commit comes from the
     * label of its file `REau-Dev.apk` ([commitOf]); a release without that file, or whose label is null or not `REau-Dev.apk (<commit>)`, is a bad answer to try again later. The page is opened in the browser, so only the project's own addresses; any other falls back to the tag's page.
     */
    fun fromRelease(release: Entry): ReleaseCheck.Result {
        if (release.tagName.isBlank()) return ReleaseCheck.Result.Failed(Why.BAD_ANSWER)
        if (!release.prerelease || release.draft || release.tagName.trim() != TAG) return ReleaseCheck.Result.NoRelease
        val file = release.assets.firstOrNull { it.name == ReleaseApk.DEV_FIXED_APK } ?: return ReleaseCheck.Result.Failed(Why.BAD_ANSWER)
        val commit = commitOf(file.label) ?: return ReleaseCheck.Result.Failed(Why.BAD_ANSWER)
        val page = release.htmlUrl.trim().takeIf { ReleaseApk.isOwn(it) } ?: (ReleaseCheck.RELEASES_PREFIX + "releases/tag/" + TAG)
        val apkUrl = ReleaseApk.chooseApk(TAG, release.assets, dev = true)
        return ReleaseCheck.Result.Latest(TAG, page, commit, apkUrl, instantOf(file.updatedAt), commitTimeOf(release.body, commit))
    }

    /**
     * The instant of the commit the pre-release was built from (milliseconds since 1970), told by the line of its text ([COMMIT_LINE], 18/12/2026) and only when the commit of that line is the one
     * of the file's label, [commit] (one is the start of the other); null when the text has no such line, it is of another commit, it is badly made or its time is not an instant (before 1970 or
     * zero). The label itself never changes (the Dev builds already installed read it whole), so the time rides in the text. The first line that is of [commit] counts.
     */
    fun commitTimeOf(body: String?, commit: String): Long? {
        val want = commit.trim().lowercase()
        if (body == null || want.length < MIN_HASH) return null
        return COMMIT_LINE.findAll(body).firstNotNullOfOrNull { line ->
            line.groupValues[2].toLongOrNull()?.takeIf { it > 0L && line.groupValues[1].startsWith(want) }
        }
    }

    /** The instant of a GitHub date (`2026-12-16T03:04:05Z`, the `updated_at` of the file) in milliseconds since 1970; null when there is none or it is not a date, or is before 1970 (a date that cannot be right). */
    fun instantOf(text: String?): Long? =
        text?.let { runCatching { Instant.parse(it.trim()).toEpochMilli() }.getOrNull() }?.takeIf { it > 0L }

    /** The commit a test build's file is labelled with (`REau-Dev.apk (684a19c1)` gives `684a19c1`): 7 to 40 characters of a hash in hexadecimal, lower case, and nothing else in the label; null for any other label, or none. */
    fun commitOf(label: String?): String? = label?.let { LABEL.matchEntire(it)?.groupValues?.get(1) }

    /**
     * What identifies a version in what the app keeps (the card dismissed, the version told): the tag of a release, and for the test build's fixed release, whose tag is the same
     * for every test version, the tag with the [commit]. A kept answer of the older pre-releases (`dev-latest`, `reau-dev-<commit>`) keeps its own tag as its key.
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

    /**
     * [verdict] with the instants (16/12/2026): a different commit is "new" only when the pre-release was published AFTER the instant of the commit the installed test build was built from
     * ([installedAtMs], `BuildConfig.GIT_COMMIT_TIME_MS`); one published at that instant or before it is older than the installed build (a build made at the desk, or newer than the pre-release), and
     * nothing is offered: it is told as up to date. With either instant not known (0 or null: a build outside a git checkout, an answer with no date) it is as [verdict] always was: a different commit is new
     * (an installed instant that is 0 is before any publication, so it needs no word of its own).
     *
     * (18/12/2026) The publication's instant says when the FILE was put up, not how new its commit is: a Dev built at the desk from a later commit than the one published afterwards is not older for being put up
     * earlier, and the published older commit, put up later, would be called new. So when the answer tells the instant of the published COMMIT too ([publishedCommitAtMs], [commitTimeOf]), the two commits
     * are compared, commit with commit: the published one is new only when its commit is later than the installed one's ([installedAtMs]); the same instant is up to date. Without it (a pre-release put up
     * before the line existed, or a line that is not of that commit: null, 0 or negative) the publication's instant decides, as before.
     */
    fun verdictAt(installed: String, published: String, installedAtMs: Long, publishedAtMs: Long?, publishedCommitAtMs: Long? = null): Verdict {
        val byCommit = verdict(installed, published)
        val instant = publishedCommitAtMs?.takeIf { it > 0L } ?: publishedAtMs?.takeIf { it > 0L }
        return when {
            byCommit != Verdict.NEWER || instant == null -> byCommit
            instant > installedAtMs -> Verdict.NEWER
            else -> Verdict.UP_TO_DATE
        }
    }
}
