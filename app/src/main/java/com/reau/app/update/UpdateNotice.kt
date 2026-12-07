package com.reau.app.update

/**
 * The daily notice of a newer version (P32A): the decisions of it, with no Android in them. Once a day, with the internet on, [UpdateCheckJob] asks GitHub the
 * very question of the "Check now" button ([ReleaseCheck.fetch]: one request, no account, nothing about the rider) and, if the published version is newer than this
 * build, posts one notification, once per version. REau downloads and installs nothing itself; the tap opens the APK's address (or, with none, the release page) in the browser, which downloads it.
 *
 * [decide] says what to do with an answer, [plan] what to do with the job when the switch or the app start asks, [logLine] what the ride log says. The JobScheduler
 * and the notification are [UpdateNoticeAndroid]'s.
 *
 * The test build ("REau Dev", a debug build) has the job too, since 06/12/2026: it asks for its own newest pre-release (the fixed tag `dev-latest`, [DevRelease.URL]) and compares
 * commits, and the key of each test version carries its commit, so "once per version" is once per test build.
 */
internal object UpdateNotice {
    /** The job's number in the app: one daily job. */
    const val JOB_ID = 3201

    /** The job repeats about once a day. */
    const val PERIOD_MS = 24L * 60 * 60 * 1000

    /** The notification channel of these notices, apart from the alert channel of the motorcycle ([com.reau.app.service.ProjectionNotification.ALERT_CHANNEL_ID]). */
    const val CHANNEL_ID = "reau_updates"

    /** The notification's number. */
    const val NOTIFICATION_ID = 3202

    /** What to do with an answer. Only [NOTIFY] posts a notification. */
    enum class Decision {
        /** The switch is off: nothing is asked or posted. */
        OFF,

        /** A newer version is published and has not been told yet. */
        NOTIFY,

        /** A newer version is published, and it was told before (this key is the last one told). */
        ALREADY_TOLD,

        /** This build is the published version or a later one. */
        UP_TO_DATE,

        /** A development build ("0.3.0-dev+...") of the published version: it cannot be told apart from a newer one, so nothing is said. */
        DEV_BUILD,

        /** The two version names cannot be compared. */
        UNKNOWN,

        /** GitHub published nothing, or could not be asked, or did not answer as expected. */
        NO_ANSWER,
    }

    /**
     * What to do with [result] for the build named [current], with the switch [enabled] and [lastTold], the key told last ([ReleaseCheck.Result.Latest.key]: the tag, with the commit for a test version) (null when none was). Follows
     * [ReleaseCheck.verdictFor]: only [ReleaseCheck.Verdict.NEWER] can notify, a development build and a name that cannot be compared never do. On a test build
     * ([installed]) the answer is its pre-release and the verdict is by commit; the published app is as it always was.
     */
    fun decide(
        enabled: Boolean,
        current: String,
        result: ReleaseCheck.Result,
        lastTold: String?,
        installed: ReleaseCheck.Installed = ReleaseCheck.Installed(),
    ): Decision {
        if (!enabled) return Decision.OFF
        val latest = result as? ReleaseCheck.Result.Latest ?: return Decision.NO_ANSWER
        return when (ReleaseCheck.verdictFor(current, installed, latest)) {
            ReleaseCheck.Verdict.NEWER -> if (latest.key == lastTold) Decision.ALREADY_TOLD else Decision.NOTIFY
            ReleaseCheck.Verdict.UP_TO_DATE -> Decision.UP_TO_DATE
            ReleaseCheck.Verdict.DEV_BUILD -> Decision.DEV_BUILD
            ReleaseCheck.Verdict.UNKNOWN -> Decision.UNKNOWN
        }
    }

    /** What to do with the daily job. */
    enum class Plan { SCHEDULE, KEEP, CANCEL, NOTHING }

    /**
     * Whether the daily job should exist for the switch [enabled]: on every build. The Dev app that sits beside the published one (`com.reau.app.dev`) used to have none (both would
     * have told the rider of the same published version); since 06/12/2026 it asks about its own pre-release, a different question, so it has the job too.
     */
    fun jobWanted(enabled: Boolean): Boolean = enabled

    /** The job for the switch [enabled], given whether Android already [pending] has it: scheduled once, kept, or cancelled by the switch. */
    fun plan(enabled: Boolean, pending: Boolean): Plan = when {
        enabled && !pending -> Plan.SCHEDULE
        enabled -> Plan.KEEP
        pending -> Plan.CANCEL
        else -> Plan.NOTHING
    }

    /** The version as the title says it: the tag without its `v` (`v0.3.1` is "0.3.1"). */
    fun versionLabel(tag: String): String = tag.trim().removePrefix("v").removePrefix("V")

    /**
     * The line of the ride log for a run: `update check (daily): up to date`, `newer v0.3.1`, `failed (offline)`... the tag of a published release is public; there is no
     * name of the rider, of the phone or of an app in it.
     */
    fun logLine(decision: Decision, result: ReleaseCheck.Result): String {
        val tag = (result as? ReleaseCheck.Result.Latest)?.key.orEmpty()
        val what = when (decision) {
            Decision.OFF -> "switched off, nothing asked"
            Decision.NOTIFY -> "newer $tag, told"
            Decision.ALREADY_TOLD -> "newer $tag, already told"
            Decision.UP_TO_DATE -> "up to date"
            Decision.DEV_BUILD -> "development build of the published version, nothing told"
            Decision.UNKNOWN -> "versions not comparable ($tag), nothing told"
            Decision.NO_ANSWER -> when (result) {
                ReleaseCheck.Result.NoRelease -> "no release published"
                is ReleaseCheck.Result.Failed -> "failed (${result.why.name.lowercase()})"
                is ReleaseCheck.Result.Latest -> "no answer"
            }
        }
        return "update check (daily): $what"
    }
}
