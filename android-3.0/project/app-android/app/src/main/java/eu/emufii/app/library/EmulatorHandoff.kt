package eu.emufii.app.library

import android.app.ActivityOptions
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build

internal fun Context.startEmulatorActivity(intent: Intent, displayId: Int? = EmulatorLaunchGuard.displayId()) {
    intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
    val options = if (Build.VERSION.SDK_INT >= 33) {
        ActivityOptions.makeCustomAnimation(this, 0, 0, Color.BLACK)
    } else {
        ActivityOptions.makeCustomAnimation(this, 0, 0)
    }
    displayId?.let {
        check(getSystemService(ActivityManager::class.java).isActivityStartAllowedOnDisplay(this, displayId, intent)) { "The emulator cannot start on the protected display" }
        options.launchDisplayId = displayId
    }
    val target = intent.component?.packageName ?: intent.`package` ?: intent.resolveActivity(packageManager)?.packageName
    EmulatorLaunchGuard.start(target) { startActivity(intent, options.toBundle()) }
}
