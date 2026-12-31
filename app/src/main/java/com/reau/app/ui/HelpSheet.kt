package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reau.app.R
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.REauSheet
import com.reau.app.ui.components.SheetButton
import com.reau.app.ui.components.SupportButton
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.goldWord

/**
 * The "?" in the bar of a screen: a button that opens the sheet with that screen's questions ([HelpSheet]), for the mode where the pod side is [pod] ([PodLook.podSide]). Tag `help_<screen>` (`help_home`, `help_aa`, `help_joystick`, `help_lock`,
 * `help_settings`, `help_permissions`). Put it in the [com.reau.app.ui.components.REauTopBar]'s actions.
 */
@Composable
fun HelpAction(screen: HelpScreenId, pod: Boolean = false) {
    var open by rememberSaveable { mutableStateOf(false) }
    // A screen that has no question for this mode (the settings, in the pod mode) has no "?" either.
    if (Help.of(screen, pod).isEmpty()) return
    HelpButton(screen, { open = true })
    if (open) HelpSheet(screen, pod) { open = false }
}

/** Only the button of [HelpAction], for a screen that keeps the sheet's state itself (the lock screen: its texts come and go, and the sheet must not go with them). */
@Composable
fun HelpButton(screen: HelpScreenId, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    IconButton(onClick, modifier.size(48.dp).testTag("help_${screen.tag}")) {
        MsIcon(R.drawable.ic_ms_help, 24.dp, tint, description = stringResource(R.string.help_open))
    }
}

/**
 * The sheet of a screen's help for the mode where the pod side is [pod] ([PodLook.podSide]): "Ajuda" and the screen's name, then each of its questions with its one-sentence answer and, when the FAQ has the long answer, a "Learn more" link to
 * that section of the site; [only] shows just the question with that tag (the pod's tip opens the one about the keyboard). Tags `help_sheet`, `help_q_<tag>`, `help_q_<tag>_title`, `help_q_<tag>_text`, `help_q_<tag>_more` and `help_sheet_ok`.
 */
@Composable
fun HelpSheet(screen: HelpScreenId, pod: Boolean = false, only: String? = null, onDismiss: () -> Unit) {
    REauSheet(onDismiss, "help_sheet") {
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 40.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.help_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    stringResource(screen.title), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("help_sheet_screen"),
                )
            }
            for (question in Help.of(screen, pod).filter { only == null || it.tag == only }) HelpQuestionBlock(question, pod)
            SheetButton(stringResource(R.string.action_understood), "help_sheet_ok", onDismiss)
        }
    }
}

/** A question as the sheet shows it, in the words of the mode where the pod side is [pod]: its title, then [HelpAnswer]. */
@Composable
internal fun HelpQuestionBlock(question: HelpQuestion, pod: Boolean = false) {
    Column(Modifier.testTag("help_q_${question.tag}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(question.titleFor(pod)), color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp), modifier = Modifier.testTag("help_q_${question.tag}_title"),
        )
        HelpAnswer(question, pod)
    }
}

/** The one-sentence answer of a question and, when the FAQ has the long answer, the "Learn more" link to that section of the site (in the app's language). */
@Composable
internal fun HelpAnswer(question: HelpQuestion, pod: Boolean = false) {
    val uri = LocalUriHandler.current
    val language = displayLocale().language
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(question.textFor(pod)), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp, lineHeight = 22.sp),
            modifier = Modifier.testTag("help_q_${question.tag}_text"),
        )
        question.faq?.let { anchor ->
            TextButton({ runCatching { uri.openUri(HelpLinks.faqUrl(language, anchor)) } }, Modifier.testTag("help_q_${question.tag}_more")) {
                Text(stringResource(R.string.help_learn_more), style = MaterialTheme.typography.labelLarge, color = goldWord())
            }
        }
    }
}

/**
 * The first steps as a sheet, the same content as the card of the home screen ([FirstStepsCard]) for the same side: with [pod] (the pod side, [PodLook.podSide]) the four steps
 * of the Tripper Pod mode and no button to the video, else the dash's four steps and the button. The Help page's "See the first steps" opens it. Tags `first_steps_sheet`, `first_steps_sheet_video` and `first_steps_sheet_ok`.
 */
@Composable
fun FirstStepsSheet(onDismiss: () -> Unit, pod: Boolean = false) {
    val uri = LocalUriHandler.current
    val language = displayLocale().language
    REauSheet(onDismiss, "first_steps_sheet") {
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 40.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.first_steps_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            firstStepsTexts(pod).forEachIndexed { i, step ->
                Text(
                    "${i + 1}. ${stringResource(step)}", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp, lineHeight = 22.sp),
                    modifier = Modifier.testTag("first_steps_sheet_${i + 1}"),
                )
            }
            if (firstStepsVideoShown(pod)) {
                SupportButton(
                    CardAction(stringResource(R.string.first_steps_video), "first_steps_sheet_video") {
                        runCatching { uri.openUri(HelpLinks.installUrl(language)) }
                    },
                    Modifier.padding(top = 4.dp),
                )
            }
            SheetButton(stringResource(R.string.action_understood), "first_steps_sheet_ok", onDismiss)
        }
    }
}
