package eu.emufii.app.azahar

import android.content.ComponentName
import eu.emufii.app.library.startEmulatorActivity
import android.content.Context
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.TextUtils
import eu.emufii.app.R
import eu.emufii.app.handoff.LaunchMaskBridge
import eu.emufii.app.handoff.LaunchServiceState
import eu.emufii.app.netplay.NetplayUiSupport
import eu.emufii.app.library.Console
import eu.emufii.app.library.EmulatorPick

sealed class LaunchResult {
    data object Success : LaunchResult()
    data object NotInstalled : LaunchResult()

    data class NoNetplayUi(val versionName: String?) : LaunchResult()

    data class Error(val message: String) : LaunchResult()
}

class AzaharLauncher(private val context: Context) {

    fun installedPackage(): String? = EmulatorPick.packageFor(context, Console.THREE_DS)

    fun installedVersionName(pkg: String): String? = runCatching {
        context.packageManager.getPackageInfo(pkg, 0).versionName
    }.getOrNull()

    fun launch(): LaunchResult {
        val pkg = installedPackage() ?: return LaunchResult.NotInstalled
        return launchHome(pkg)
    }

    private fun launchHome(pkg: String, plan: NetplayPlan? = null): LaunchResult {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return LaunchResult.Error("No launch intent for $pkg")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (plan?.azaharCartridge != null) intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        val store = plan?.let { PlanStore(context) }
        return runCatching {
            if (plan != null) NetplayAutomation.arm(plan, store)
            context.startEmulatorActivity(intent)
            LaunchResult.Success
        }.getOrElse {
            if (store != null) NetplayAutomation.clear(store)
            LaunchResult.Error(it.message ?: "Unknown launch error")
        }
    }

    /** Arm the plan only while the service runs, or it fires on a later launch. */
    fun launchGame(romUri: Uri, plan: NetplayPlan? = null, pkg: String? = installedPackage()): LaunchResult {
        pkg ?: return LaunchResult.NotInstalled
        if (plan != null && !NetplayUiSupport.isPresent(context, pkg)) {
            return LaunchResult.NoNetplayUi(installedVersionName(pkg))
        }
        return runCatching {
            val store = PlanStore(context)
            if (plan != null && isNetplayAutomationEnabled()) {
                NetplayAutomation.arm(plan, store)
            } else {
                NetplayAutomation.clear(store)
            }
            context.startEmulatorActivity(gameIntent(pkg, romUri))
            LaunchResult.Success
        }.getOrElse { LaunchResult.Error(it.message ?: "Unknown launch error") }
    }

    private fun gameIntent(pkg: String, uri: Uri) = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/octet-stream")
        component = ComponentName(pkg, "org.citra.citra_emu.activities.EmulationActivity")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    internal fun launchJoinedGame(pkg: String, game: AzaharLaunch) {
        context.startEmulatorActivity(gameIntent(pkg, game.uri), game.displayId)
    }

    /** Azahar joins the room from its main menu, before the game boots. */
    fun openForNetplay(plan: NetplayPlan, cartridge: AzaharCartridge? = null): LaunchResult {
        val pkg = installedPackage() ?: return LaunchResult.NotInstalled
        if (!NetplayUiSupport.isPresent(context, pkg)) {
            return LaunchResult.NoNetplayUi(installedVersionName(pkg))
        }
        if (cartridge != null && !AzaharCartridgeSetup.isSupported(context, pkg)) {
            return LaunchResult.Error(context.getString(R.string.azahar_cartridge_unsupported))
        }
        return launchHome(pkg, plan.copy(targetPackage = pkg, azaharCartridge = cartridge))
    }

    fun isNetplayAutomationEnabled(): Boolean = launchServiceState().ready

    internal fun launchServiceState() = LaunchServiceState(
        enabled = runCatching { serviceEnabled() }.getOrDefault(false),
        connected = LaunchMaskBridge.controller != null,
    )

    /** Compare ComponentNames: Android stores this setting in long or short form. */
    private fun serviceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val us = ComponentName(context, AzaharNetplayService::class.java)
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        return splitter.any { ComponentName.unflattenFromString(it) == us }
    }

    /** No FLAG_ACTIVITY_NEW_TASK, or Back lands in another app. */
    fun openAccessibilitySettings(): LaunchResult = runCatching {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        LaunchResult.Success
    }.getOrElse { LaunchResult.Error(it.message ?: "Unknown launch error") }

    /** Where Android hides "Allow restricted settings", in the page's ⋮ menu, for an app it did not install itself. */
    fun openAppInfo(): LaunchResult = runCatching {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        LaunchResult.Success
    }.getOrElse { LaunchResult.Error(it.message ?: "Unknown launch error") }
}
