package eu.emufii.app.ui.notify

/** A question at the head, then the newest passive ones, [max] in all. */
internal fun <T> shownNotices(entries: List<T>, asks: (T) -> Boolean, max: Int): List<T> =
    (listOfNotNull(entries.firstOrNull(asks)) + entries.filterNot(asks).asReversed()).take(max)

/** Where each plate rests from the corner; one that has left its place holds none, the next takes it. */
internal fun stackOffsets(heights: List<Int>, takesRoom: List<Boolean>, gap: Int): List<Int> {
    var at = 0
    return heights.mapIndexed { i, height ->
        at.also { if (takesRoom[i]) at += height + gap }
    }
}

internal enum class NoticeSource { FRIENDS, ERROR, WARNING, DONE, PROGRESS, EMUFII }

internal fun NoticeKind.source(): NoticeSource = when (this) {
    NoticeKind.SOCIAL -> NoticeSource.FRIENDS
    NoticeKind.ERROR -> NoticeSource.ERROR
    NoticeKind.WARNING -> NoticeSource.WARNING
    NoticeKind.SUCCESS -> NoticeSource.DONE
    NoticeKind.PROGRESS -> NoticeSource.PROGRESS
    NoticeKind.INFO -> NoticeSource.EMUFII
}

/** What a notice shows above its buttons: two notices with the same face differ only by what they run. */
internal data class NoticeFace(val kind: NoticeKind, val kicker: String?, val title: String?, val text: String, val lead: NoticeLead?)

internal fun Notice.face(): NoticeFace = NoticeFace(kind, kicker, title, text, lead)
