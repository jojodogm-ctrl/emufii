package eu.emufii.app.dolphin

import eu.emufii.app.library.startEmulatorActivity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import eu.emufii.app.azahar.LaunchResult
import eu.emufii.app.azahar.NetplayAutomation
import eu.emufii.app.azahar.NetplayPlan
import eu.emufii.app.azahar.PlanStore
import eu.emufii.app.library.Console
import eu.emufii.app.library.EmulatorPick

class DolphinLauncher(private val context: Context) {

    // All Dolphin builds share one package, so the GameCube pick covers the Wii.
    fun installedPackage(): String? = EmulatorPick.packageFor(context, Console.GAMECUBE)

    fun isInstalled(): Boolean = installedPackage() != null

    /** Arm before launch; automation off clears the plan so it can't fight the player. */
    fun openForNetplay(plan: NetplayPlan, automationOn: Boolean = true): LaunchResult {
        val store = PlanStore(context)
        if (NetplayAutomation.plan.value?.dolphinAttempt != null) NetplayAutomation.clear(store)
        val pkg = installedPackage() ?: return LaunchResult.NotInstalled
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return LaunchResult.Error("No launch intent for $pkg")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val attempt = plan.copy(
            targetPackage = pkg,
            dolphinAttempt = DolphinAttempt(SystemClock.uptimeMillis(), SystemClock.elapsedRealtime()),
        )
        return runCatching {
            if (automationOn) {
                store.clear()
                NetplayAutomation.arm(attempt)
            } else NetplayAutomation.clear(store)
            context.startEmulatorActivity(intent)
            LaunchResult.Success
        }.getOrElse {
            if (NetplayAutomation.plan.value === attempt) NetplayAutomation.clear(store)
            LaunchResult.Error(it.message ?: "Unknown launch error")
        }
    }

    /** A game alone: Dolphin's MainActivity boots what `AutoStartFile` names, its EmulationActivity is not exported. */
    fun launchGame(romUri: Uri): LaunchResult {
        val pkg = installedPackage() ?: return LaunchResult.NotInstalled
        val intent = Intent(Intent.ACTION_VIEW).apply {
            component = ComponentName(pkg, "$pkg.ui.main.MainActivity")
            putExtra("AutoStartFile", romUri.toString())
            data = romUri
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            NetplayAutomation.clear(PlanStore(context))
            context.startEmulatorActivity(intent)
            LaunchResult.Success
        }.getOrElse { LaunchResult.Error(it.message ?: "Unknown launch error") }
    }

    fun launch(): LaunchResult {
        val pkg = installedPackage() ?: return LaunchResult.NotInstalled
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return LaunchResult.Error("No launch intent for $pkg")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startEmulatorActivity(intent)
            LaunchResult.Success
        }.getOrElse { LaunchResult.Error(it.message ?: "Unknown launch error") }
    }
}
