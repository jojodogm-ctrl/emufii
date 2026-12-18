package eu.emufii.app.ui.sky.friends

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.profile.FriendCode
import eu.emufii.app.ui.screens.library.NameEntry
import eu.emufii.app.ui.screens.library.NameFace
import eu.emufii.app.ui.screens.library.PopupHint
import eu.emufii.app.ui.screens.library.errorTone

/** What the typing face shows: adding by code (your own code to give above), or the search narrowing the list. */
internal data class TypingArgs(
    val search: Boolean,
    val myCode: String,
    val error: String?,
    val sending: Boolean,
    val matchCount: Int?,
)

/** Both typing faces as one plate: the code line comes and goes, the keyboard under it stays where it is. */
@Composable
internal fun TypingFace(args: TypingArgs, entry: NameEntry, live: Boolean, onCopy: () -> Unit, onDone: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (!args.search) CodeField(args.myCode, live, onCopy)
        NameFace(
            entry = entry,
            enabled = live && !args.sending,
            onDone = onDone,
            title = stringResource(if (args.search) R.string.social_search_friends else R.string.social_their_code),
            hint = when {
                args.error != null -> args.error
                args.matchCount == 0 -> stringResource(R.string.social_nobody_matches, entry.text.trim())
                args.matchCount != null -> pluralStringResource(R.plurals.friends_count, args.matchCount, args.matchCount)
                else -> stringResource(if (args.search) R.string.fp_search_hint else R.string.friends_add_note)
            },
            hintInk = if (args.error != null) errorTone() else MaterialTheme.colorScheme.onSurfaceVariant,
            footer = false,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TypingFooter() {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        PopupHint("B", stringResource(R.string.card_key_erase), ink)
        PopupHint("Y", stringResource(R.string.card_key_shift), ink)
        PopupHint("X", stringResource(R.string.card_key_cancel), ink)
        PopupHint("Start", "OK", ink)
    }
}

/** What was typed, or why it cannot be sent; null when it can. */
internal fun codeError(input: String, me: String, known: Set<String>, invalid: String, self: String, duplicate: String): String? {
    val code = FriendCode.normalize(input) ?: return invalid
    return when {
        code == me -> self
        code in known -> duplicate
        else -> null
    }
}
