package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.WarningCard
import com.reau.app.update.UpdateCard
import com.reau.app.update.UpdateCardInfo

/**
 * The card of the home screen that says a newer version is out ([UpdateCard.shown] says when): "New version available: v0.5.0" with "See" (the release's page, in the browser,
 * only under the project's own address) and "Dismiss" (for that version: the next one shows it again); on the test build, "New REau Dev". Nothing is downloaded or installed.
 * Tags `update_card`, `update_card_see` and `update_card_dismiss`.
 */
@Composable
internal fun UpdateAvailableCard(info: UpdateCardInfo, onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    val title = if (info.dev) stringResource(R.string.update_card_title_dev) else stringResource(R.string.update_card_title, info.tag)
    WarningCard(
        StatusKind.IDLE, R.drawable.ic_ms_sync, title, stringResource(R.string.update_card_text),
        CardAction(stringResource(R.string.update_card_see), "update_card_see") { runCatching { uri.openUri(UpdateCard.safePage(info.pageUrl)) } },
        CardAction(stringResource(R.string.update_card_dismiss), "update_card_dismiss", onDismiss),
        tag = "update_card",
    )
}
