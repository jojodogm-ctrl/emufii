package eu.emufii.app.ui.components

import android.widget.Toast
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import eu.emufii.app.R
import eu.emufii.app.meta.WikipediaCredit
import java.util.Locale

@Composable
internal fun SummaryCreditLine(credit: WikipediaCredit, modifier: Modifier = Modifier) {
    val label = stringResource(
        if (credit.shortened) R.string.credit_summary_shortened else R.string.credit_summary_excerpt,
        credit.language.uppercase(Locale.ROOT),
    )
    val current = stringResource(R.string.credit_summary_current)
    val context = LocalContext.current
    val browser = LocalUriHandler.current
    val styles = TextLinkStyles(
        SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
    )
    fun link(url: String) = LinkAnnotation.Url(url, styles) {
        runCatching { browser.openUri(url) }.onFailure {
            Toast.makeText(context, context.getString(R.string.credit_link_unavailable, url), Toast.LENGTH_LONG).show()
        }
    }

    Text(
        buildAnnotatedString {
            val article = credit.articleUrl
            when {
                article == null -> append(label)
                credit.current -> {
                    append(label)
                    append(" · ")
                    withLink(link(article)) { append(current) }
                }
                else -> withLink(link(article)) { append(label) }
            }
            append(" · ")
            withLink(link("https://creativecommons.org/licenses/by-sa/4.0/")) { append("CC BY-SA 4.0") }
        },
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
