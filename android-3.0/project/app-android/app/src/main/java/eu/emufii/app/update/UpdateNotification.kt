package eu.emufii.app.update

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import eu.emufii.app.MainActivity
import eu.emufii.app.R
import eu.emufii.app.notify.Notifications
import eu.emufii.app.settings.EmufiiOnline
import eu.emufii.app.settings.SettingsStore

internal object UpdateNotification {
    private const val CHANNEL = "emufii_updates"
    private const val ID = 7303

    fun allowed(context: Context): Boolean {
        if (context.packageName != AndroidUpdateChannel.Release.packageName) return false
        if (!EmufiiOnline.enabled.value || !Notifications.allowed(context)) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    @SuppressLint("MissingPermission")
    fun post(context: Context, release: AndroidRelease): Boolean = runCatching {
        if (!allowed(context)) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val localized = SettingsStore.legacyLocaleContext(context)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, localized.getString(R.string.self_update_channel), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            context, ID, Intent(context, UpdateNotificationActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_update)
            .setContentTitle(localized.getString(R.string.self_update_available, release.versionName))
            .setContentText(localized.getString(R.string.self_update_notification))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()
        manager.notify(ID, notification)
        true
    }.getOrDefault(false)

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(ID)
    }
}

class UpdateNotificationActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Starting the singleTask launcher again would remove the game above it.
        val task = getSystemService(ActivityManager::class.java)?.appTasks?.firstOrNull {
            it.taskInfo?.baseActivity?.className == MainActivity::class.java.name
        }
        if (task == null || runCatching { task.moveToFront() }.isFailure) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }
}
