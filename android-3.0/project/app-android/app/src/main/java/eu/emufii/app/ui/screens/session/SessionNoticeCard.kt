package eu.emufii.app.ui.screens.session

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import eu.emufii.app.ui.notify.Notice
import eu.emufii.app.ui.notify.NoticeKind
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.notify.StandingNotice

/**
 * The session's last word, through the app's notices: a progress or a lasting state (offline) stands while it holds,
 * anything else is posted once and the session's status cleared, so the same word said again shows again.
 */
@Composable
internal fun SessionNoticeCard(
    notice: SessionNotice?,
    onGone: () -> Unit,
    @Suppress("UNUSED_PARAMETER") modifier: Modifier = Modifier,
    closable: Boolean = true,
) {
    val standing = notice?.takeIf { it.kind == SessionNotice.Kind.PROGRESS || !closable }
    StandingNotice(standing?.let { Notice(it.text, kind = kindOf(it.kind), key = "session-status") })
    LaunchedEffect(notice) {
        val said = notice?.takeIf { it !== standing } ?: return@LaunchedEffect
        Notices.post(Notice(said.text, kind = kindOf(said.kind), key = "session", holdMs = if (said.kind == SessionNotice.Kind.INFO) INFO_HOLD_MS else null))
        onGone()
    }
}

private fun kindOf(kind: SessionNotice.Kind): NoticeKind = when (kind) {
    SessionNotice.Kind.INFO -> NoticeKind.SUCCESS
    SessionNotice.Kind.PROGRESS -> NoticeKind.PROGRESS
    SessionNotice.Kind.WARNING -> NoticeKind.WARNING
    SessionNotice.Kind.ERROR -> NoticeKind.ERROR
}

private const val INFO_HOLD_MS = 4_000L
