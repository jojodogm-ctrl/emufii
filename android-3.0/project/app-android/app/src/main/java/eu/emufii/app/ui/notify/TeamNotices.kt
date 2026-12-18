package eu.emufii.app.ui.notify

import android.content.Context
import eu.emufii.app.R
import eu.emufii.app.notify.Closure
import eu.emufii.app.notify.TeamBulletin
import eu.emufii.app.notify.TeamNotice

/** Rounded up: "back in 0 min" would read as a broken promise. */
fun closureSpan(context: Context, seconds: Long): String {
    val minutes = ((seconds + 59) / 60).coerceAtLeast(1)
    return when {
        minutes < 90 -> context.getString(R.string.duration_minutes, minutes.toInt())
        minutes % 60 < 5 -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${"%02d".format(minutes % 60)}"
    }
}

/** The team's words, or [fallback], then the time left when the closure has an end. */
fun closureMessage(context: Context, closure: Closure, fallback: Int, now: Long = TeamBulletin.now()): String =
    listOfNotNull(
        closure.message.ifBlank { context.getString(fallback) },
        closure.until?.let { context.getString(R.string.maintenance_back_in, closureSpan(context, it - now)) },
    ).joinToString("\n")

fun teamNotice(context: Context, notice: TeamNotice): Notice {
    val key = "team:${notice.id}"
    val closure = notice.closure
    val now = TeamBulletin.now()
    val text = when {
        closure == null -> notice.text
        closure.started(now) -> closureMessage(context, closure, R.string.maintenance_sessions, now)
        else -> listOf(context.getString(R.string.maintenance_planned, closureSpan(context, closure.from - now)), closure.message)
            .filter { it.isNotBlank() }.joinToString("\n")
    }
    return Notice(
        text = text,
        title = if (closure != null) context.getString(R.string.maintenance_title) else notice.title,
        kind = when (notice.kind) {
            "warning" -> NoticeKind.WARNING
            "success" -> NoticeKind.SUCCESS
            else -> NoticeKind.INFO
        },
        key = key,
        kicker = "Emufii",
        actions = if (notice.ack) listOf(NoticeAction(context.getString(R.string.flow_failed_ok), primary = true) { Notices.dismiss(key) }) else emptyList(),
        onBack = if (notice.ack) ({ Notices.dismiss(key) }) else null,
        holdMs = (TEAM_BASE_MS + text.length * TEAM_PER_CHAR_MS).coerceAtMost(TEAM_MAX_MS),
        chime = true,
    )
}

// Up to four lines nobody was waiting for: a toast's hold cuts them mid-read.
private const val TEAM_BASE_MS = 6_000L
private const val TEAM_PER_CHAR_MS = 50L
private const val TEAM_MAX_MS = 16_000L
