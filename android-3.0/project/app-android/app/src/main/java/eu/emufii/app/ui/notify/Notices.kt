package eu.emufii.app.ui.notify

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import eu.emufii.app.library.Rom
import java.io.File

enum class NoticeKind { INFO, SUCCESS, WARNING, ERROR, PROGRESS, SOCIAL }

/** What stands at the plate's start: a person's face, or a game's cover with the person who brought it. */
sealed interface NoticeLead {
    data class Person(val name: String, val picture: File?, val discord: Boolean = false) : NoticeLead

    data class Game(val title: String, val titleId: String?, val who: Person? = null, val rom: Rom? = null) : NoticeLead
}

class NoticeAction(val label: String, val primary: Boolean = false, val enabled: Boolean = true, val run: () -> Unit)

/**
 * One notification. [actions] make it a question: it takes the pad until answered, B runs [onBack]. Without actions it
 * never takes the cursor and leaves on its own; [onTap] is what a finger on it opens. [key] replaces the one before.
 */
data class Notice(
    val text: String,
    val title: String? = null,
    val kind: NoticeKind = NoticeKind.INFO,
    val key: String? = null,
    val kicker: String? = null,
    val lead: NoticeLead? = null,
    val actions: List<NoticeAction> = emptyList(),
    val onBack: (() -> Unit)? = null,
    val onTap: (() -> Unit)? = null,
    val holdMs: Long? = null,
    val chime: Boolean = kind == NoticeKind.SOCIAL || actions.isNotEmpty(),
) {
    val asks: Boolean get() = actions.isNotEmpty()

    internal fun hold(): Long = holdMs ?: when (kind) {
        NoticeKind.ERROR, NoticeKind.WARNING -> (ERROR_BASE_MS + text.length * PER_CHAR_MS).coerceAtMost(ERROR_MAX_MS)
        NoticeKind.SOCIAL -> SOCIAL_MS
        else -> (INFO_BASE_MS + text.length * PER_CHAR_MS).coerceAtMost(INFO_MAX_MS)
    }
}

/** Every in-app notification goes through here, from any thread; [NoticeHost] draws them in one place on both screen modes. */
object Notices {
    internal class Entry(val id: Long, notice: Notice, val standing: Boolean) {
        var notice by mutableStateOf(notice)
        /** Bumped when a timed notice is replaced under its key: its clock starts again. */
        var stamp by mutableIntStateOf(0)
    }

    internal val entries = mutableStateListOf<Entry>()
    private val main = Handler(Looper.getMainLooper())
    private var counter = 0L

    fun post(notice: Notice) {
        if (notice.text.isBlank() && notice.title.isNullOrBlank()) return
        onMain {
            val same = notice.key?.let { key -> entries.firstOrNull { !it.standing && it.notice.key == key } }
            if (same != null) {
                same.notice = notice
                same.stamp++
            } else {
                entries += Entry(++counter, notice, standing = false)
            }
        }
    }

    fun info(text: String, key: String? = null) = post(Notice(text, kind = NoticeKind.INFO, key = key))

    fun success(text: String, key: String? = null) = post(Notice(text, kind = NoticeKind.SUCCESS, key = key))

    fun error(text: String, key: String? = null) = post(Notice(text, kind = NoticeKind.ERROR, key = key))

    fun dismiss(key: String) = onMain { entries.removeAll { !it.standing && it.notice.key == key } }

    internal fun remove(entry: Entry) {
        entries.remove(entry)
    }

    internal fun standing(notice: Notice): Entry = Entry(++counter, notice, standing = true)

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}

/** Shown for as long as this is composed with a non-null [notice], updated live (a join in progress, an error under it). */
@Composable
fun StandingNotice(notice: Notice?) {
    if (notice == null) return
    val entry = remember { Notices.standing(notice) }
    SideEffect { if (entry.notice != notice) entry.notice = notice }
    DisposableEffect(entry) {
        Notices.entries += entry
        onDispose { Notices.remove(entry) }
    }
}

private const val INFO_BASE_MS = 2_600L
private const val INFO_MAX_MS = 7_000L
private const val ERROR_BASE_MS = 5_000L
private const val ERROR_MAX_MS = 11_000L
private const val SOCIAL_MS = 4_500L
private const val PER_CHAR_MS = 40L
