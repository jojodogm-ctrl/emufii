package eu.emufii.app.crashlogger

import android.content.Context
import eu.emufii.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

internal object CrashReporting {
    private const val DSN = BuildConfig.GLITCHTIP_DSN
    val available get() = DSN.isNotEmpty()

    @Volatile
    var enabled = false
        private set

    private fun preferences(context: Context) =
        context.getSharedPreferences("crash_reporting", Context.MODE_PRIVATE)

    fun pending(context: Context) =
        PendingReport(File(context.noBackupFilesDir, "pending-crash.json"), DSN)

    fun initialize(context: Context) {
        if (!available) return
        enabled = preferences(context).getString("destination", null) == DSN
        if (!enabled) return
        CoroutineScope(Dispatchers.IO).launch {
            val pending = pending(context)
            val report = pending.forDelivery(automatic = true) ?: return@launch
            if (enabled && sendReport(report.getJSONObject("event"))) {
                pending.discard(report.getString("log"))
            }
        }
    }

    fun setEnabled(context: Context, value: Boolean) {
        if (!available || value == enabled) return
        val destination = if (value) DSN else null
        if (preferences(context).edit().putString("destination", destination).commit()) {
            enabled = value
            pending(context).discard()
        }
    }
}
