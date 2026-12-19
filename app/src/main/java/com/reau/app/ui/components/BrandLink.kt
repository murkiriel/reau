package com.reau.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.reau.app.R

/**
 * Makes what it holds (the logo, the "REau" written as the brand) a button that hands [BrandLinks.INSTAGRAM_URL] to Android with the tap, the way the Help and Ko-fi links are
 * handed (`LocalUriHandler`): Android opens the Instagram app when it is installed and the browser when it is not, and when nothing can open it the rider is told so in a short
 * notice. [enabled] false (the lock mode's screen, the terms before they are accepted: nowhere a stray touch may take the rider out of the app) leaves [content] as it is, with
 * no touch and no semantics of its own. Accessibility: one button, "REau on Instagram (@reau.app)", whose merged node carries the wrapper's own [tag] (a child's tag is not
 * kept by the merge, so the main bar gives the wrapper the name's "title"). The touch area is the 48 dp that Compose gives every touch target without growing the layout, so the look does not
 * change; the ripple is Material's own, as the app's other taps have.
 */
@Composable
fun BrandLink(enabled: Boolean, modifier: Modifier = Modifier, tag: String? = null, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val description = stringResource(R.string.brand_instagram)
    val none = stringResource(R.string.brand_instagram_none)
    val open = {
        // Only the rider's tap gets here. An address nobody can open is a notice, not a crash (Android throws when no app answers).
        runCatching { uri.openUri(BrandLinks.INSTAGRAM_URL) }.onFailure { Toast.makeText(context, none, Toast.LENGTH_LONG).show() }
        Unit
    }
    Box(
        modifier.then(if (tag != null) Modifier.testTag(tag) else Modifier).clickable(role = Role.Button, onClick = open)
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) { content() }
}
