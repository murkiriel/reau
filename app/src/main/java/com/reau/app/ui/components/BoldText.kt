package com.reau.app.ui.components

import android.graphics.Typeface
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight

/**
 * A text resource whose `<b>…</b>` marks show in bold (the colour is the text's own). The string is read with `getText`, which keeps
 * the marks as spans (a plain `getString`, and so `stringResource`, drops them); each bold span becomes a [SpanStyle] of the
 * [weight] over the same characters. The resources are those of the configuration now in force, as the main screen's line does, so a
 * change of language made while the page is open shows at once.
 */
@Composable
fun boldStringResource(@StringRes id: Int, weight: FontWeight = FontWeight.SemiBold): AnnotatedString {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val resources = remember(context, configuration) { context.createConfigurationContext(configuration).resources }
    return remember(resources, id, weight) { boldSpans(resources.getText(id), weight) }
}

/** [text] as an [AnnotatedString], with a [weight] over every span that is bold (or bold italic) in it. */
fun boldSpans(text: CharSequence, weight: FontWeight = FontWeight.SemiBold): AnnotatedString = buildAnnotatedString {
    append(text.toString())
    if (text is Spanned) {
        for (span in text.getSpans(0, text.length, StyleSpan::class.java)) {
            if (span.style == Typeface.BOLD || span.style == Typeface.BOLD_ITALIC) {
                addStyle(SpanStyle(fontWeight = weight), text.getSpanStart(span), text.getSpanEnd(span))
            }
        }
    }
}
