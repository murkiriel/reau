package com.reau.app.update

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * Asks GitHub which release of REau is the latest, when the rider taps "Check now" and, once a day by itself while the switch "Notify when there is an update" is on ([UpdateNotice]): one `GET` of
 * [URL], with no account, no key and nothing about the rider in it (GitHub sees the phone's address, as any site does). It only
 * says whether a newer version is published, and where its APK is. REau itself downloads and installs nothing: "Download" opens the APK's address in the browser (Android
 * downloads it; the rider installs it) and "Notes" opens the page of the release. The address is read from the answer's `assets` and kept only when it is exactly the project's own
 * ([ReleaseApk]); with no such APK the page of the release opens, as before.
 * Pure but for [fetch], so the JVM tests cover the reading of the answer and the comparison of the versions.
 *
 * The test build, "REau Dev" (a debug build, `BuildConfig.DEBUG`), asks another question, [DevRelease]'s: [DevRelease.urlFor] gives it the fixed pre-release and [fetch] reads its answer
 * as [DevRelease.parse]; the published app gets [URL] and reads its answer as before.
 */
internal object ReleaseCheck {
    const val URL = "https://api.github.com/repos/Murkiriel/reau/releases/latest"

    /** The release pages that may be opened: the project's own. */
    const val RELEASES_PREFIX = "https://github.com/Murkiriel/reau/"

    private const val TIMEOUT_MS = 10_000
    private const val MAX_BODY_BYTES = 1_000_000

    /** Why the check gave no answer. */
    enum class Why { OFFLINE, LIMITED, SERVER, BAD_ANSWER }

    sealed interface Result {
        /**
         * The latest release: its tag (`v0.1.0`) and the address of its page. For the test build's pre-release, [commit] is the hash its tag ends with (`684a19c1`); null for a release.
         * [apkUrl] is the address of its APK, already checked ([ReleaseApk.apkUrlOf]); null when the release has none that may be opened (the page is opened then).
         * [publishedAtMs] is, for the test build's pre-release, the instant its file was published at (milliseconds since 1970, [DevRelease.instantOf]); null for a release, or when the answer gave none.
         * [commitAtMs] is the instant of the COMMIT the pre-release was built from, told by the line the publishing script adds to the release's text ([DevRelease.commitTimeOf]); null for a release, for a
         * pre-release put up before that line existed, or when the line is not of that commit: the test build then compares by [publishedAtMs], as before.
         */
        data class Latest(
            val tag: String,
            val pageUrl: String,
            val commit: String? = null,
            val apkUrl: String? = null,
            val publishedAtMs: Long? = null,
            val commitAtMs: Long? = null,
        ) : Result {
            /** What identifies this version in what the app keeps ([DevRelease.keyOf]): the tag, with the commit for the test build's fixed release. */
            val key: String get() = DevRelease.keyOf(tag, commit)
        }

        /** GitHub knows the project and has published nothing. */
        data object NoRelease : Result
        data class Failed(val why: Why) : Result
    }

    /** What the rider is told. */
    enum class Verdict { UP_TO_DATE, NEWER, DEV_BUILD, UNKNOWN }

    /** The latest release out of GitHub's answer, or a bad answer. (The JSON reader is org.json, which the test JVM lacks: [fromFields] is tested there.) */
    fun parse(json: String): Result {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return Result.Failed(Why.BAD_ANSWER)
        return fromFields(root.optString("tag_name", ""), root.optString("html_url", ""), ReleaseApk.assetsOf(root.optJSONArray("assets")))
    }

    /** The release out of the fields of the answer that matter: its [tagName], the address of its page, [htmlUrl], and its files, [assets] (the published app takes [ReleaseApk.FIXED_APK] or `REau-<version>.apk`). */
    fun fromFields(tagName: String, htmlUrl: String, assets: List<ReleaseApk.Asset> = emptyList()): Result {
        val tag = tagName.trim()
        val page = htmlUrl.trim()
        if (tag.isEmpty() || coreOf(tag) == null) return Result.Failed(Why.BAD_ANSWER)
        // The page is opened in the browser: only the project's own addresses; anything else falls back to the project's releases.
        val safePage = if (ReleaseApk.isOwn(page)) page else RELEASES_PREFIX + "releases"
        return Result.Latest(tag, safePage, apkUrl = ReleaseApk.chooseApk(tag, assets, dev = false))
    }

    /**
     * What the app that asks is: a test build or the published one, the commit it was built from (the 12 characters of `BuildConfig.GIT_COMMIT`, `?` when unknown) and the instant of that commit
     * ([commitTimeMs], `BuildConfig.GIT_COMMIT_TIME_MS`, milliseconds since 1970; 0 when unknown, outside a git checkout).
     */
    data class Installed(val debugBuild: Boolean = false, val commit: String = "?", val commitTimeMs: Long = 0L)

    /**
     * What to tell about a [latest] answer for the build named [current] that is [installed]: by number for the published app ([verdict], exactly as before) and by commit for
     * the test build ([DevRelease.verdict]), whose answer carries the pre-release's commit (an answer with none is read by number, as the published app's). The published app
     * never looks at the commit.
     */
    fun verdictFor(current: String, installed: Installed, latest: Result.Latest): Verdict {
        val commit = latest.commit.takeIf { installed.debugBuild } ?: return verdict(current, latest.tag)
        return DevRelease.verdictAt(installed.commit, commit, installed.commitTimeMs, latest.publishedAtMs, latest.commitAtMs)
    }

    /** What an HTTP status means before the body is read: null means "read the body". */
    fun failureOf(status: Int): Result? = when {
        status == HttpURLConnection.HTTP_OK -> null
        status == HttpURLConnection.HTTP_NOT_FOUND -> Result.NoRelease
        status == HttpURLConnection.HTTP_FORBIDDEN || status == TOO_MANY_REQUESTS -> Result.Failed(Why.LIMITED)
        status >= HttpURLConnection.HTTP_INTERNAL_ERROR -> Result.Failed(Why.SERVER)
        else -> Result.Failed(Why.BAD_ANSWER)
    }

    private const val TOO_MANY_REQUESTS = 429

    /** The numbers of a version, `v0.1.0` or `0.1.0-dev+26.10.21-07.53` giving (0, 1, 0); null when it is not a version. */
    fun coreOf(version: String): List<Int>? {
        val core = version.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
        val parts = core.split('.')
        if (parts.size !in 2..3 || !parts.all(::isSmallNumber)) return null
        return (parts.map { it.toInt() } + listOf(0, 0, 0)).take(3)
    }

    private fun isSmallNumber(text: String) = text.isNotEmpty() && text.length <= MAX_DIGITS && text.all(Char::isDigit)

    private const val MAX_DIGITS = 6

    /** What to tell about [current] (this build's name) given [latestTag]. */
    fun verdict(current: String, latestTag: String): Verdict {
        val have = coreOf(current)
        val latest = coreOf(latestTag)
        if (have == null || latest == null) return Verdict.UNKNOWN
        val newer = (0 until 3).map { latest[it].compareTo(have[it]) }.firstOrNull { it != 0 } ?: 0
        return when {
            newer > 0 -> Verdict.NEWER
            "-dev" in current -> Verdict.DEV_BUILD
            else -> Verdict.UP_TO_DATE
        }
    }

    /** At most [MAX_BODY_BYTES] of the answer: a longer one is cut, and what is cut is no valid release, so it is a bad answer. */
    private fun readCapped(input: java.io.InputStream): String =
        String(com.reau.app.util.CappedRead.read(input, MAX_BODY_BYTES).bytes, Charsets.UTF_8)

    private fun read(connection: HttpsURLConnection, debugBuild: Boolean): Result =
        connection.inputStream.use(::readCapped).let { if (debugBuild) DevRelease.parse(it) else parse(it) }

    /** The one request: the latest release, or with [debugBuild] the test build's pre-release. Blocking: call it off the main thread. Never throws. */
    fun fetch(userAgent: String, debugBuild: Boolean = false): Result = try {
        val connection = URL(DevRelease.urlFor(debugBuild)).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            failureOf(connection.responseCode) ?: read(connection, debugBuild)
        } finally {
            connection.disconnect()
        }
    } catch (@Suppress("SwallowedException") e: IOException) { // no network, a timeout, a certificate: all "could not reach GitHub"
        Result.Failed(Why.OFFLINE)
    } catch (@Suppress("SwallowedException") e: SecurityException) {
        Result.Failed(Why.OFFLINE)
    }
}
