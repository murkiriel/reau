package com.reau.app.update

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The last good answer of the check for updates (R88, 06/12/2026), kept by [com.reau.app.settings.HomeCardsStore] so that it outlives the screen: the [tag] of the release (`v0.5.0`, or
 * `dev-build` for the test build's pre-release; the older ones were `dev-latest` and, before it, `reau-dev-684a19c1`), the address of its [pageUrl], the [commit] of a test version (null for a release) and [atMs], the wall clock when it was
 * asked, the [apkUrl] of its APK (R88 of 07/12/2026; null when the release had none that may be opened) and [askedWith], the commit that was installed when it was asked
 * (`BuildConfig.GIT_COMMIT`; null in an answer kept by the version before), which tells the test build that the answer is stale once the app was updated ([isStale]). The instant the test pre-release's file was published at is kept too, [publishedAtMs] (16/12/2026: [ReleaseCheck.Result.Latest.publishedAtMs]; [NOT_GIVEN] when the check was asked and the answer gave no date; null in an answer kept by a version before
 * this one, which cannot tell a Dev older than the installed one from a newer one, so the test build leaves it out: [isStale]). The instant of the published COMMIT is kept too, [commitAtMs] (18/12/2026: [ReleaseCheck.Result.Latest.commitAtMs], from the line in the pre-release's text; null when there was none, and in any answer kept before: it is then compared by [publishedAtMs], as always). "Check now" and the daily job write the same one. Only an answer that names a release is kept ([of]); a failure or "nothing published" leaves the last good one in place.
 */
data class UpdateAnswer(
    val tag: String,
    val pageUrl: String,
    val commit: String?,
    val atMs: Long,
    val apkUrl: String? = null,
    val askedWith: String? = null,
    val publishedAtMs: Long? = null,
    val commitAtMs: Long? = null,
) {
    /**
     * Whether this answer of a TEST build is old news, and to be left out until the next check. Two cases, both only for the test build (the one that compares commits) and only for an answer that names a commit
     * (the published app compares numbers, which an update settles by itself):
     * 1. it is of a release that is not the test build's today ([DevRelease.TAG]): a `dev-latest` or `reau-dev-<commit>` answer kept by a version before 08/12/2026, whose releases were left frozen, so their
     *    "newest" file is no newer than the app that is running and their commit would be called new for nothing, and the address in them (the frozen file) is not to be offered;
     * 2. it was asked when another commit was installed ([askedWith], 07/12/2026), so the app was updated since (the fixed file the "Download" opens is always the newest, so the rider installs the Dev the
     *    answer is about, or a newer one) and the answer's "different commit" would call the commit now installed new again, for up to a day. A stored answer with no [askedWith] or a commit that is not
     *    known ("?") cannot be told stale this way;
     * 3. (16/12/2026) the test build knows the instant of its commit ([ReleaseCheck.Installed.commitTimeMs]) and the answer has no [publishedAtMs] at all (null: kept by the version before), so its "different commit"
     *    may be a Dev OLDER than the installed one, called new for nothing; the next check writes the instant (or [NOT_GIVEN], and then it is compared as it always was).
     *    (18/12/2026) An answer that has the instant of the published commit ([commitAtMs]) can be told without the publication's instant, so it is not stale for lacking it.
     * The card and the Settings' line leave such an answer out until the next check, which writes an answer of the right tag.
     */
    internal fun isStale(installed: ReleaseCheck.Installed): Boolean =
        installed.debugBuild && commit != null &&
            ((tag != DevRelease.TAG || (askedWith != null && DevRelease.verdict(installed.commit, askedWith) == ReleaseCheck.Verdict.NEWER)) ||
                (publishedAtMs == null && commitAtMs == null && installed.commitTimeMs > 0L))

    /** What identifies the version in the card dismissed and the version told ([DevRelease.keyOf]): the tag, with the commit for the test build's fixed release. */
    val key: String get() = DevRelease.keyOf(tag, commit)

    /** The answer as the check gives it, to be compared with the installed app again; the kept APK address is checked again for this tag ([ReleaseApk.apkUrlOf]), as anything stored. */
    internal fun asLatest() =
        ReleaseCheck.Result.Latest(
            tag, pageUrl, commit, apkUrl?.let { ReleaseApk.apkUrlOf(tag, it) }, publishedAtMs?.takeIf { it > 0L }, commitAtMs?.takeIf { it > 0L },
        )

    internal companion object {
        /** The answer to keep for [result] at [atMs] by the app that has [installedCommit] (`BuildConfig.GIT_COMMIT`), or null when [result] names no release. */
        fun of(result: ReleaseCheck.Result, atMs: Long, installedCommit: String? = null): UpdateAnswer? =
            (result as? ReleaseCheck.Result.Latest)?.let {
                UpdateAnswer(it.tag, it.pageUrl, it.commit, atMs, it.apkUrl, installedCommit, it.publishedAtMs ?: NOT_GIVEN, it.commitAtMs)
            }

        /** The [publishedAtMs] of an answer that was asked now and whose release gave no date: not null (it is not one kept by a version before), and not an instant. */
        const val NOT_GIVEN = 0L
    }
}

/**
 * What the "New version" card of the home screen shows: the [tag] it is about, the [pageUrl] of the release, the [apkUrl] its "Download" button opens (null: the button is "See" and
 * opens the page) and whether it is the test build's [dev] pre-release. The [key] is what the card is dismissed for: the [tag], with the commit for the test build's fixed release.
 */
data class UpdateCardInfo(val tag: String, val pageUrl: String, val dev: Boolean, val apkUrl: String? = null, val key: String = tag)

/**
 * The decisions of the card of the home screen and of the line of the Settings, with no Android in them: whether the card shows ([shown]: the kept answer is newer than the
 * installed app and was not dismissed for that version), what its buttons may open ([safePage], [safeApk]) and which line the kept answer gives ([line], [stamp]). Nothing here asks the
 * internet or notifies: the notice's rule of one notification per version is [UpdateNotice]'s, and keeps its own record.
 */
internal object UpdateCard {
    /**
     * The card for the kept [answer], or null: only while the answer is NEWER than the installed app ([ReleaseCheck.verdictFor]: by number for the published app, by commit for the
     * test build), so it goes by itself when the app is updated (the same answer then compares as up to date), and not for the version the rider dismissed ([dismissedTag] is the
     * key it was dismissed for, [UpdateAnswer.key]: a newer version has another one and shows again).
     */
    fun shown(answer: UpdateAnswer?, current: String, installed: ReleaseCheck.Installed, dismissedTag: String?): UpdateCardInfo? {
        answer ?: return null
        if (answer.key == dismissedTag) return null
        if (answer.isStale(installed)) return null
        val newer = ReleaseCheck.verdictFor(current, installed, answer.asLatest()) == ReleaseCheck.Verdict.NEWER
        val dev = installed.debugBuild && answer.commit != null
        return if (newer) UpdateCardInfo(answer.tag, answer.pageUrl, dev = dev, apkUrl = answer.asLatest().apkUrl, key = answer.key) else null
    }

    /** The page a button may open: the project's own address, else the project's releases (a kept address is checked again when it is used). */
    fun safePage(url: String): String = if (ReleaseApk.isOwn(url)) url else ReleaseCheck.RELEASES_PREFIX + "releases"

    /** The APK a button may open: the one of this release's tag in the project's own repository ([ReleaseApk.apkUrlOf]), else null (the page is opened instead). */
    fun safeApk(tag: String, url: String?): String? = url?.let { ReleaseApk.apkUrlOf(tag, it) }

    /** What the line of the kept answer says. */
    enum class Line { NONE, NEWER, UP_TO_DATE, DEV_NEWER, DEV_UP_TO_DATE }

    /** The line of the kept [answer] for the installed app: none while there is no answer or it cannot be compared. */
    fun line(answer: UpdateAnswer?, current: String, installed: ReleaseCheck.Installed): Line {
        answer ?: return Line.NONE
        if (answer.isStale(installed)) return Line.NONE
        val dev = installed.debugBuild && answer.commit != null
        return when (ReleaseCheck.verdictFor(current, installed, answer.asLatest())) {
            ReleaseCheck.Verdict.NEWER -> if (dev) Line.DEV_NEWER else Line.NEWER
            ReleaseCheck.Verdict.UP_TO_DATE -> if (dev) Line.DEV_UP_TO_DATE else Line.UP_TO_DATE
            ReleaseCheck.Verdict.DEV_BUILD, ReleaseCheck.Verdict.UNKNOWN -> Line.NONE
        }
    }

    /** When the answer was got, as the line says it: the hour and minute on the day it was asked, [onOtherDay] (the day and the time) on any other. */
    fun stamp(atMs: Long, nowMs: Long, zone: ZoneId, onOtherDay: (Long) -> String): Stamp {
        val at = Instant.ofEpochMilli(atMs).atZone(zone)
        val sameDay = at.toLocalDate() == Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return Stamp(if (sameDay) HOUR_MINUTE.format(at) else onOtherDay(atMs), sameDay)
    }

    private val HOUR_MINUTE: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** The [text] of a time and whether it is of the [sameDay] (the line then says "at 14:32", else "on 05/12 14:32"). */
    class Stamp(val text: String, val sameDay: Boolean)
}
