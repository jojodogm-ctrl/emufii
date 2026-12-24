package eu.emufii.app.meet

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import eu.emufii.app.R
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.notify.Notifications
import eu.emufii.app.profile.ProfileStore
import eu.emufii.app.settings.EmufiiOnline
import eu.emufii.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

class MeetWatchJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val work = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        if (!allowed(this) || AppForeground.launcherVisible.value) return false
        work[params.jobId] = scope.launch {
            try {
                val profile = ProfileStore(applicationContext).profile.value
                CoordinatorClient().meet(profile.id, profile.name, "alerts").onSuccess {
                    if (isActive) post(applicationContext, profile.id, it)
                }
            } finally {
                if (isActive) {
                    work.remove(params.jobId)
                    jobFinished(params, false)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work.remove(params.jobId)?.cancel()
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val PERIODIC = 7310
        private const val REMINDER = 7311
        private const val CHANNEL = "emufii_meet"

        private fun allowed(context: Context) = Meet.offered.value && EmufiiOnline.enabled.value && Notifications.allowed(context) &&
            context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL)?.importance !=
                NotificationManager.IMPORTANCE_NONE

        fun schedule(context: Context, data: JSONObject? = null) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            val service = ComponentName(context, MeetWatchJob::class.java)
            runCatching {
                if (!allowed(context)) {
                    scheduler.cancel(PERIODIC)
                    scheduler.cancel(REMINDER)
                    return
                }
                if (scheduler.getPendingJob(PERIODIC) == null) {
                    scheduler.schedule(JobInfo.Builder(PERIODIC, service).setPersisted(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(900_000L).build())
                }
                if (data == null) return
                val next = nextReminder(data)
                val prefs = context.getSharedPreferences(PREFS, MODE_PRIVATE)
                if (next == null) scheduler.cancel(REMINDER)
                else if (scheduler.getPendingJob(REMINDER) == null || prefs.getLong("next", 0) != next) {
                    val delay = next - data.getLong("now")
                    scheduler.schedule(JobInfo.Builder(REMINDER, service).setPersisted(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setMinimumLatency(delay)
                        .setOverrideDeadline(delay + 60_000L).build())
                    prefs.edit().putLong("next", next).apply()
                }
            }
        }

        @SuppressLint("MissingPermission")
        @Synchronized
        fun post(context: Context, id: String, data: JSONObject) {
            if (!allowed(context) || ProfileStore(context).profile.value.id != id) return
            val service = context.getSystemService(NotificationManager::class.java) ?: return
            val local = SettingsStore.legacyLocaleContext(context)
            val prefs = context.getSharedPreferences(PREFS, MODE_PRIVATE)
            val seen = prefs.getStringSet(id, emptySet()).orEmpty().toMutableSet()
            val notices = data.rows("notices")
            val active = notices.map { it.getString("key") }.toSet()
            for (key in seen - active) service.cancel(id, key.hashCode())
            seen.retainAll(active)
            for (item in pendingNotices(notices, seen)) {
                val key = item.getString("key")
                val label = when (item.text("kind")) {
                    "planned" -> R.string.meet_planned
                    "live" -> R.string.meet_live
                    "reminder" -> R.string.meet_reminder
                    "overlap" -> R.string.meet_overlap
                    "proposal" -> R.string.meet_proposal
                    "ping" -> R.string.meet_pinged
                    "cancelled" -> R.string.meet_cancelled
                    "replaced" -> R.string.meet_replaced
                    "match" -> R.string.meet_match
                    else -> continue
                }
                val path = noticePath(item)
                val intent = Intent(context, MeetLinkActivity::class.java)
                    .setData(Uri.parse("emufii://meet/$path")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val open = PendingIntent.getActivity(context, key.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE)
                val whenText = if (item.has("time")) " · " + local.meetTime(item.getLong("time")) else ""
                runCatching {
                    service.createNotificationChannel(NotificationChannel(CHANNEL, "Emufii Meet", NotificationManager.IMPORTANCE_DEFAULT))
                    val notification = android.app.Notification.Builder(context, CHANNEL)
                        .setSmallIcon(R.drawable.ic_notify_friend)
                        .setContentTitle(item.getJSONObject("game").getString("title"))
                        .setContentText(local.getString(label) + whenText)
                        .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true)
                        .setTimeoutAfter((item.getLong("expires") - System.currentTimeMillis()).coerceAtLeast(1000L))
                        .build()
                    service.notify(id, key.hashCode(), notification)
                    seen.add(key)
                }
            }
            prefs.edit().putStringSet(id, seen).apply()
        }
    }
}
