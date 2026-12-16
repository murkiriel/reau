package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.reau.app.BuildConfig
import com.reau.app.R
import com.reau.app.settings.HomeCardsStore
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.SupportButton
import com.reau.app.ui.components.SwitchRow
import com.reau.app.update.ReleaseCheck
import com.reau.app.update.UpdateAnswer
import com.reau.app.update.UpdateCard
import com.reau.app.update.UpdateNoticeAndroid
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The last group of the settings: "Check for updates" (the version, the "Check now" button, "Download" and "Notes" for a newer version, and what GitHub answered) and the switch
 * of the daily notice. REau downloads and installs nothing itself: "Download" opens the APK's address in the browser. The check asks when the rider taps and, with the switch on,
 * once a day by itself ([com.reau.app.update.UpdateNotice]).
 */
@Composable
internal fun UpdateGroup(settings: REauSettings, change: (REauSettings) -> Unit) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
    // The last good answer, kept apart from the screen: the line shows it until the next check, and the card of the home screen reads it too.
    val cards = remember { HomeCardsStore.open(context) }
    var stored by remember { mutableStateOf(cards.updateAnswer()) }
    val check = {
        if (state != UpdateState.Checking) {
            state = UpdateState.Checking
            scope.launch {
                val result = withContext(Dispatchers.IO) { ReleaseCheck.fetch("REau/${BuildConfig.VERSION_NAME}", BuildConfig.DEBUG) }
                UpdateAnswer.of(result, System.currentTimeMillis(), BuildConfig.GIT_COMMIT)?.let {
                    cards.saveUpdateAnswer(it)
                    stored = it
                }
                state = UpdateState.Done(result)
            }
        }
    }
    SettingsGroup(
        R.drawable.ic_ms_sync, stringResource(R.string.group_update),
        listOf(
            {
                UpdateRow(
                    state, check, stored = stored,
                    onDownload = { tag, url -> UpdateCard.safeApk(tag, url)?.let { apk -> runCatching { uri.openUri(apk) } } },
                ) { url -> runCatching { uri.openUri(UpdateCard.safePage(url)) } }
            },
            {
                SwitchRow(
                    stringResource(R.string.update_notice_title), settings.updateNotice,
                    {
                        change(settings.copy(updateNotice = it))
                        // The daily job follows the switch at once: scheduled when on, cancelled when off.
                        UpdateNoticeAndroid.sync(context, it)
                    },
                    "update_notice", sub = stringResource(R.string.update_notice_sub),
                )
            },
        ),
        tag = "group_update",
    )
}

@Composable
internal fun UpdateRow(
    state: UpdateState,
    onCheck: () -> Unit,
    stored: UpdateAnswer? = null,
    onDownload: (tag: String, apkUrl: String) -> Unit = { _, _ -> },
    onOpen: (String) -> Unit,
) {
    val current = BuildConfig.VERSION_NAME
    val installed = ReleaseCheck.Installed(BuildConfig.DEBUG, BuildConfig.GIT_COMMIT, BuildConfig.GIT_COMMIT_TIME_MS)
    // Until the next check the line and the button are the kept answer's (unless the test build was updated since it was asked: [UpdateAnswer.isStale]).
    val latest = ((state as? UpdateState.Done)?.result as? ReleaseCheck.Result.Latest)
        ?: stored?.takeIf { state == UpdateState.Idle && !it.isStale(installed) }?.asLatest()
    val verdict = latest?.let { ReleaseCheck.verdictFor(current, installed, it) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.update_check_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(
            updateMessage(state, current, verdict, stored),
            Modifier.testTag("update_status"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // The buttons sit in the middle of the card (28/10/2026), not at its left.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
            SupportButton(CardAction(stringResource(R.string.update_button_check), "update_check", onCheck))
            if (latest != null && verdict == ReleaseCheck.Verdict.NEWER) {
                val apk = UpdateCard.safeApk(latest.tag, latest.apkUrl)
                // With an APK to open: "Download" opens it, "Notes" is the release's page; without one the page is the only button, as it was.
                if (apk != null) SupportButton(CardAction(stringResource(R.string.update_button_download), "update_download") { onDownload(latest.tag, apk) })
                val notes = stringResource(if (apk != null) R.string.update_button_notes else R.string.update_button_open)
                SupportButton(CardAction(notes, "update_open") { onOpen(latest.pageUrl) })
            }
        }
    }
}

@Composable
private fun updateMessage(state: UpdateState, current: String, verdict: ReleaseCheck.Verdict?, stored: UpdateAnswer?): String =
    when (state) {
        UpdateState.Idle -> storedMessage(stored, current) ?: stringResource(R.string.update_sub_idle, current)
        UpdateState.Checking -> stringResource(R.string.update_checking)
        is UpdateState.Done -> when (val result = state.result) {
            is ReleaseCheck.Result.Latest -> latestMessage(current, result, verdict ?: ReleaseCheck.Verdict.UNKNOWN)
            ReleaseCheck.Result.NoRelease -> stringResource(R.string.update_none)
            is ReleaseCheck.Result.Failed -> stringResource(
                when (result.why) {
                    ReleaseCheck.Why.OFFLINE -> R.string.update_offline
                    ReleaseCheck.Why.LIMITED -> R.string.update_limited
                    ReleaseCheck.Why.SERVER, ReleaseCheck.Why.BAD_ANSWER -> R.string.update_failed
                },
            )
        }
    }

/** What a [latest] answer says for the build named [current]: the test build's pre-release (it carries its commit) is said by the commits, a release by its number. */
@Composable
private fun latestMessage(current: String, latest: ReleaseCheck.Result.Latest, verdict: ReleaseCheck.Verdict): String {
    val dev = latest.commit?.takeIf { BuildConfig.DEBUG }
    return when (verdict) {
        ReleaseCheck.Verdict.UP_TO_DATE -> if (dev != null) {
            stringResource(R.string.update_dev_up_to_date, shortCommit(BuildConfig.GIT_COMMIT))
        } else {
            stringResource(R.string.update_up_to_date, current)
        }
        ReleaseCheck.Verdict.NEWER -> if (dev != null) {
            stringResource(R.string.update_dev_newer, shortCommit(dev), shortCommit(BuildConfig.GIT_COMMIT))
        } else {
            stringResource(R.string.update_newer, latest.tag, current)
        }
        ReleaseCheck.Verdict.DEV_BUILD -> stringResource(R.string.update_dev, current, latest.tag)
        ReleaseCheck.Verdict.UNKNOWN -> stringResource(R.string.update_unknown, current, latest.tag)
    }
}

/**
 * The line of the kept answer ("Checked at 14:32: v0.5.0 is available." / "...you are up to date."), or null when there is none or it cannot be compared with this app;
 * the time is the hour and minute on the day it was asked, the day and the time on another ([UpdateCard.stamp]).
 */
@Composable
private fun storedMessage(stored: UpdateAnswer?, current: String): String? {
    val installed = ReleaseCheck.Installed(BuildConfig.DEBUG, BuildConfig.GIT_COMMIT, BuildConfig.GIT_COMMIT_TIME_MS)
    val line = UpdateCard.line(stored, current, installed).takeIf { it != UpdateCard.Line.NONE } ?: return null
    val locale = displayLocale()
    val at = UpdateCard.stamp(checkNotNull(stored).atMs, System.currentTimeMillis(), ZoneId.systemDefault()) { dayAndTime(it, locale) }
    val prefix = stringResource(if (at.sameDay) R.string.update_checked_at else R.string.update_checked_on, at.text)
    val body = when (line) {
        UpdateCard.Line.NEWER -> stringResource(R.string.update_stored_newer, stored.tag)
        UpdateCard.Line.UP_TO_DATE -> stringResource(R.string.update_stored_up_to_date)
        UpdateCard.Line.DEV_NEWER -> stringResource(R.string.update_stored_dev_newer, shortCommit(stored.commit.orEmpty()))
        UpdateCard.Line.DEV_UP_TO_DATE -> stringResource(R.string.update_stored_dev_up_to_date)
        UpdateCard.Line.NONE -> ""
    }
    return "$prefix $body"
}

/** A commit as the screens say it: its first 8 characters, the length of the tag of a test version. */
internal fun shortCommit(commit: String): String = commit.take(SHORT_COMMIT)

private const val SHORT_COMMIT = 8
