package eu.emufii.app.retroachievements

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import eu.emufii.app.R
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.notify.Notifications
import eu.emufii.app.settings.EmufiiOnline
import eu.emufii.app.ui.notify.Notice
import eu.emufii.app.ui.notify.NoticeKind
import eu.emufii.app.ui.notify.Notices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** The launcher reads the emulator's recent unlocks on resume and in the background. */
class UnlockWatchJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = scope.launch {
            if (Notifications.allowed(applicationContext)) sweep(applicationContext)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_ID = 7302
        private const val PERIOD_MS = 15 * 60 * 1000L
        private const val MAX_NOTIFICATIONS = 5

        internal fun sync(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (!EmufiiOnline.enabled.value || !RetroAchievements.get(context).account.value.ready ||
                !Notifications.allowed(context)
            ) {
                scheduler.cancel(JOB_ID)
                return
            }
            try {
                if (scheduler.getPendingJob(JOB_ID) != null) return
                scheduler.schedule(
                    JobInfo.Builder(JOB_ID, ComponentName(context, UnlockWatchJob::class.java))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPeriodic(PERIOD_MS)
                        .setPersisted(true)
                        .build()
                )
            } catch (e: RuntimeException) {
                Log.w("UnlockWatchJob", "schedule refused", e)
            }
        }

        internal suspend fun sweep(context: Context) {
            try {
                RetroAchievements.get(context).sweepUnlocks { fresh ->
                    if (AppForeground.launcherVisible.value) {
                        fresh.forEach { unlock ->
                            Notices.post(Notice(
                                text = context.getString(R.string.ra_notify_text, unlock.game, unlock.description),
                                title = context.getString(R.string.ra_notify_title, unlock.title, unlock.points),
                                kind = NoticeKind.SUCCESS,
                                key = "ra:" + unlock.key,
                                kicker = context.getString(R.string.ra_brand),
                            ))
                        }
                    } else {
                        if (!Notifications.allowed(context)) return@sweepUnlocks false
                        fresh.takeLast(MAX_NOTIFICATIONS).forEach { Notifications.achievementUnlocked(context, it) }
                    }
                    true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Log.d("UnlockWatchJob", "recent unlocks unavailable")
            }
        }
    }
}
