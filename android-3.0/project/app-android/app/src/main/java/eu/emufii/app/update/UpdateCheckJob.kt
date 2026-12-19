package eu.emufii.app.update

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import eu.emufii.app.notify.AppForeground
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class UpdateCheckJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!UpdateNotification.allowed(this) || AppForeground.launcherVisible.value) return false
        val updates = AppUpdates.get(this) ?: return false
        work = scope.launch {
            try {
                updates.checkInBackground()
            } finally {
                if (isActive) jobFinished(params, false)
            }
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
        private const val JOB_ID = 7303

        fun sync(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            try {
                if (!UpdateNotification.allowed(context)) {
                    scheduler.cancel(JOB_ID)
                    UpdateNotification.cancel(context)
                } else if (scheduler.getPendingJob(JOB_ID) == null) {
                    scheduler.schedule(
                        JobInfo.Builder(JOB_ID, ComponentName(context, UpdateCheckJob::class.java))
                            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                            .setPeriodic(UPDATE_INTERVAL)
                            .setPersisted(true)
                            .build()
                    )
                }
            } catch (e: RuntimeException) {
                Log.w("UpdateCheckJob", "Could not schedule update checks", e)
            }
        }
    }
}
