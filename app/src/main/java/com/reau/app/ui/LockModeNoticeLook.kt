package com.reau.app.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.data.LockModeNotice.Kind
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.goldWord
import com.reau.app.ui.theme.LocalREauNight
import com.reau.app.ui.theme.REauSpace
import com.reau.app.ui.theme.REauTheme

/**
 * The one notice of REau's lock mode ([com.reau.app.data.LockModeNotice]), as a dialog over whatever screen is open. Every kind says how the mode works (the same
 * words, but for "how it works" on a phone of the makers' list, which says the dash is connected and what the maker's phones do); on a phone of the list it also points
 * to the maker's steps the app already has ([onSteps] opens that page). What each kind adds and asks ([texts], [buttons]) is plain data, so it is tested without a screen.
 */
internal object LockModeNoticeLook {
    /** The title and the paragraphs of [kind], in order; [listed]: the phone is of the makers' list, so the line of the maker's steps is there. */
    fun texts(kind: Kind, listed: Boolean): Pair<Int, List<Int>> = when (kind) {
        // On a phone of the makers' list the notice is shown with the dash connected, and says so; the others are told when they turn the mode on.
        Kind.HOW -> R.string.lock_notice_title to
            if (listed) listOf(R.string.lock_notice_how_listed, R.string.lock_notice_brand) else listOf(R.string.lock_notice_how)
        Kind.SUGGEST -> R.string.lock_notice_suggest_title to
            listOfNotNull(R.string.lock_notice_suggest, R.string.lock_notice_how, R.string.lock_notice_brand.takeIf { listed })
        Kind.AUTO_ON -> R.string.lock_notice_auto_title to
            listOfNotNull(R.string.lock_notice_auto, R.string.lock_notice_how, R.string.lock_notice_auto_off, R.string.lock_notice_brand.takeIf { listed })
        // The rider's clearing of the recent apps ended REau: what happened, and the padlock in the recent apps (the words of the page's own step), on any phone.
        Kind.CLEANED -> R.string.lock_notice_cleaned_title to listOf(R.string.lock_notice_cleaned)
    }

    /** What a button of the notice does. */
    enum class Action { OK, TURN_ON, NOT_NOW, STEPS }

    /** The buttons of [kind]: the one that confirms first, then the other; the maker's steps only on a phone of the list, and not beside "Turn on now". */
    fun buttons(kind: Kind, listed: Boolean): List<Action> = when (kind) {
        Kind.SUGGEST -> listOf(Action.TURN_ON, Action.NOT_NOW)
        Kind.HOW, Kind.AUTO_ON -> listOfNotNull(Action.OK, Action.STEPS.takeIf { listed })
        // The steps are the point of this one, on any phone (the page has the padlock for every maker); "Got it" is the quiet answer.
        Kind.CLEANED -> listOf(Action.STEPS, Action.OK)
    }

    fun label(action: Action): Int = when (action) {
        Action.OK -> R.string.lock_notice_ok
        Action.TURN_ON -> R.string.lock_notice_turn_on
        Action.NOT_NOW -> R.string.lock_notice_not_now
        Action.STEPS -> R.string.lock_notice_steps
    }
}

/**
 * REau's theme, dark or light as the rider's "Tema" says, for the notice: it is drawn over the screens and not inside one, so no screen's [AppTheme] reaches it
 * and it would take Material's factory colours and type. The theme alone, without [AppTheme]'s full-screen surface, which would cover the screen under the dialog.
 */
@Composable
internal fun LockModeNoticeTheme(content: @Composable () -> Unit) = REauTheme(dark = LocalREauNight.current, content = content)

@Composable
internal fun LockModeNoticeDialog(kind: Kind, listed: Boolean, onAction: (LockModeNoticeLook.Action) -> Unit) = LockModeNoticeTheme {
    val colors = MaterialTheme.colorScheme
    val (title, paragraphs) = LockModeNoticeLook.texts(kind, listed)
    val buttons = LockModeNoticeLook.buttons(kind, listed)
    val text = paragraphs.map { stringResource(it) }.joinToString("\n\n")
    AlertDialog(
        // A tap outside is the quiet answer: "understood", or "not now" for the suggestion.
        onDismissRequest = { onAction(buttons.last().takeIf { it == LockModeNoticeLook.Action.NOT_NOW } ?: LockModeNoticeLook.Action.OK) },
        // A touch here restarts the idle count of REau's lock mode (a dialog is a window of its own, which the activity does not hear).
        modifier = Modifier.countsAsTouch().testTag("lock_notice_${kind.name.lowercase()}"),
        icon = { MsIcon(R.drawable.ic_ms_smartphone, 28.dp, colors.primary) },
        title = { Text(stringResource(title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("lock_notice_title")) },
        text = { Text(text, modifier = Modifier.testTag("lock_notice_text")) },
        confirmButton = {
            val first = buttons.first()
            TextButton({ onAction(first) }, Modifier.heightIn(min = REauSpace.touch).testTag("lock_notice_${first.name.lowercase()}")) {
                Text(stringResource(LockModeNoticeLook.label(first)), color = goldWord())
            }
        },
        dismissButton = buttons.getOrNull(1)?.let { second ->
            {
                TextButton({ onAction(second) }, Modifier.heightIn(min = REauSpace.touch).testTag("lock_notice_${second.name.lowercase()}")) {
                    Text(stringResource(LockModeNoticeLook.label(second)), color = colors.onSurfaceVariant)
                }
            }
        },
        containerColor = colors.surfaceContainer,
        shape = RoundedCornerShape(24.dp),
    )
}
