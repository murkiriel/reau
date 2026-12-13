package com.reau.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reau.app.R
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.GroupLabel
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.SupportButton
import com.reau.app.ui.components.hairline

/**
 * "Ajuda" (it was "Dicas"), opened by the lightbulb of the main screen's bar: a short line, then every question of [Help.ALL] grouped by screen (the same ones as the "?" of each
 * screen, from the same list: a tap on a question opens its answer under it), the buttons that open the first steps and the "What's new" of this version again, and the link to the full FAQ on the site, in the
 * app's language. [pod] (the pod side, [PodLook.podSide]) gives the first steps' sheet the pod mode's steps and lists the questions of the pod mode (the common ones and the pod's, [Help.of]). Tags `help_title`, `help_list`, `help_group_<screen>`, `help_item_<tag>` (the row to tap), `help_item_<tag>_answer`, `help_first_steps`, `help_whats_new` and `help_faq`.
 */
@Composable
fun HelpScreen(onBack: () -> Unit, pod: Boolean = false) {
    val uri = LocalUriHandler.current
    val language = displayLocale().language
    var steps by rememberSaveable { mutableStateOf(false) }
    var news by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.help_title), onBack, titleTag = "help_title")
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 24.dp).testTag("help_list"),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    stringResource(R.string.help_intro), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp, lineHeight = 22.sp), modifier = Modifier.testTag("help_intro"),
                )
                for (screen in HelpScreenId.entries) {
                    // The mode's questions: the common ones and the panel's own; a screen with none in this mode (the lock screen and the settings, in the pod mode) has no group.
                    val questions = Help.of(screen, pod)
                    if (questions.isNotEmpty()) {
                        Column(Modifier.testTag("help_group_${screen.tag}"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            GroupLabel(null, stringResource(screen.title))
                            for (question in questions) {
                                HelpItem(question, pod, open == question.tag) { open = if (open == question.tag) null else question.tag }
                            }
                        }
                    }
                }
                SupportButton(
                    CardAction(stringResource(R.string.help_first_steps_button), "help_first_steps") { steps = true },
                    Modifier.fillMaxWidth(),
                )
                SupportButton(
                    CardAction(stringResource(R.string.help_whats_new_button), "help_whats_new") { news = true },
                    Modifier.fillMaxWidth(),
                )
                SupportButton(
                    CardAction(stringResource(R.string.help_faq_link), "help_faq") { runCatching { uri.openUri(HelpLinks.faqUrl(language)) } },
                    Modifier.fillMaxWidth(),
                )
            }
        }
        if (steps) FirstStepsSheet({ steps = false }, pod)
        if (news) WhatsNewSheet { news = false }
    }
}

/** A question of the page: its title in a card (the whole row taps), and under it, when open, the answer and the "Learn more" link of [HelpQuestionBlock]. */
@Composable
private fun HelpItem(question: HelpQuestion, pod: Boolean, expanded: Boolean, onTap: () -> Unit) {
    val shape = MaterialTheme.shapes.large
    Column(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).border(BorderStroke(1.dp, hairline(0.18f)), shape)
            .testTag("help_item_${question.tag}"),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onTap).padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("help_item_${question.tag}_row"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(question.titleFor(pod)), color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).testTag("help_item_${question.tag}_title"),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
            )
            MsIcon(
                if (expanded) R.drawable.ic_ms_expand_less else R.drawable.ic_ms_expand_more, 24.dp, MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (expanded) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).testTag("help_item_${question.tag}_answer")) {
                // The title is on the row above; the block gives the answer and the link (its own title tag is not on screen twice).
                HelpAnswer(question, pod)
            }
        }
    }
}
