package eu.emufii.app.retro

import android.content.Context
import android.content.Intent
import eu.emufii.app.azahar.LaunchResult
import eu.emufii.app.library.EmulatorLaunchGuard

object RetroLaunch {
    fun start(context: Context, intent: Intent): LaunchResult = runCatching {
        // Its own task: as the home screen Emufii is relaunched singleTask on HOME, which would clear a core stacked on it.
        EmulatorLaunchGuard.start(context.packageName) {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }
        LaunchResult.Success
    }.getOrElse { LaunchResult.Error(it.message ?: it.javaClass.simpleName) }
}
