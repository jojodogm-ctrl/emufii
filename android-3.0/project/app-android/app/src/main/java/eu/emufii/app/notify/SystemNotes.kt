package eu.emufii.app.notify

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One of Android's notifications as the notch shows it. */
data class SystemNote(
    val key: String,
    val pkg: String,
    val app: String,
    val title: String,
    val text: String,
    val time: Long,
    val icon: Bitmap?,
    val clearable: Boolean,
    val intent: PendingIntent?,
    val autoCancel: Boolean,
)

/**
 * Android's latest notifications, read through [NotesListener] once the player allowed it in Android's settings.
 * Ongoing ones (a download, the USB line, the tunnel) stay in Android's shade: the notch keeps what can be read and
 * put away.
 */
object SystemNotes {
    private val _notes = MutableStateFlow<List<SystemNote>>(emptyList())
    val notes: StateFlow<List<SystemNote>> = _notes.asStateFlow()

    internal var listener: NotesListener? = null
    private val icons = HashMap<String, Bitmap?>()

    fun allowed(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun allowIntent(context: Context): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, NotesListener::class.java).flattenToString())

    fun dismiss(note: SystemNote) {
        _notes.value = _notes.value.filterNot { it.key == note.key }
        runCatching { listener?.cancelNotification(note.key) }
    }

    fun clearAll() {
        _notes.value = _notes.value.filterNot { it.clearable }
        runCatching { listener?.cancelAllNotifications() }
    }

    /** What a tap in Android's shade does: the notification's own page, else its app. */
    fun open(context: Context, note: SystemNote) {
        val sent = note.intent != null && runCatching { note.intent.send() }.isSuccess
        if (!sent) context.packageManager.getLaunchIntentForPackage(note.pkg)?.let { launch ->
            runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        if (note.autoCancel) dismiss(note)
    }

    internal fun refresh(service: NotificationListenerService) {
        val active = runCatching { service.activeNotifications }.getOrNull() ?: return
        val notes = active
            .filter { !it.isOngoing && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
            .mapNotNull { note(service, it) }
            .sortedByDescending { it.time }
            .take(MAX_NOTES)
        _notes.value = notes
    }

    internal fun detach() {
        listener = null
        _notes.value = emptyList()
    }

    private fun note(context: Context, sbn: StatusBarNotification): SystemNote? {
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty().trim()
        if (title.isEmpty() && text.isEmpty()) return null
        val pm = context.packageManager
        val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
        val icon = icons.getOrPut(sbn.packageName) {
            runCatching { pm.getApplicationIcon(sbn.packageName).toBitmap(ICON_PX, ICON_PX) }.getOrNull()
        }
        return SystemNote(
            key = sbn.key,
            pkg = sbn.packageName,
            app = app,
            title = title,
            text = text,
            time = sbn.notification.`when`.takeIf { it > 0 } ?: sbn.postTime,
            icon = icon,
            clearable = sbn.isClearable,
            intent = sbn.notification.contentIntent,
            autoCancel = sbn.notification.flags and Notification.FLAG_AUTO_CANCEL != 0,
        )
    }

    private const val MAX_NOTES = 30
    private const val ICON_PX = 96
}

class NotesListener : NotificationListenerService() {
    override fun onListenerConnected() {
        SystemNotes.listener = this
        SystemNotes.refresh(this)
    }

    override fun onListenerDisconnected() {
        if (SystemNotes.listener === this) SystemNotes.detach()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = SystemNotes.refresh(this)

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = SystemNotes.refresh(this)
}
