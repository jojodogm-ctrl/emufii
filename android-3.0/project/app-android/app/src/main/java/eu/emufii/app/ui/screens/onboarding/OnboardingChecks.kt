package eu.emufii.app.ui.screens.onboarding

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.VpnService
import android.provider.Settings
import androidx.core.content.ContextCompat
import eu.emufii.app.azahar.AzaharLauncher
import eu.emufii.app.handoff.LaunchMaskBridge
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.notify.Notifications
import eu.emufii.app.notify.SystemNotes
import eu.emufii.app.ps2.Ps2NetworkProfile
import eu.emufii.app.psp.PpssppConfigStore
import eu.emufii.app.settings.BatteryAsk
import eu.emufii.app.settings.HomeRole

/** Every grant the onboarding shows, read from Android each time: nothing here is remembered by the app. */
data class Grants(
    val folder: Boolean = false,
    val ppsspp: Boolean = false,
    val ps2: Boolean = false,
    val launchService: Boolean = false,
    /** Listed as enabled and actually running: after a reinstall Android lists it and never binds it. */
    val launchBound: Boolean = false,
    val notifications: Boolean = false,
    val listener: Boolean = false,
    val vpn: Boolean = false,
    val battery: Boolean = false,
    val overlay: Boolean = false,
    val writeSettings: Boolean = false,
    val home: Boolean = false,
    val mic: Boolean = false,
)

object OnboardingChecks {
    fun launch(context: Context): Pair<Boolean, Boolean> {
        val service = runCatching { AzaharLauncher(context).isNetplayAutomationEnabled() }.getOrDefault(false)
        return service to (service && LaunchMaskBridge.controller != null)
    }

    fun read(context: Context): Grants {
        val service = runCatching { AzaharLauncher(context).isNetplayAutomationEnabled() }.getOrDefault(false)
        return Grants(
            folder = RomsRepository.get(context).savedFolderUri() != null,
            ppsspp = runCatching { PpssppConfigStore(context).isReady() }.getOrDefault(false),
            ps2 = Ps2NetworkProfile.isReadyQuick(context),
            launchService = service,
            launchBound = service && LaunchMaskBridge.controller != null,
            notifications = Notifications.allowed(context),
            listener = SystemNotes.allowed(context),
            vpn = runCatching { VpnService.prepare(context) == null }.getOrDefault(false),
            battery = BatteryAsk.exempt(context),
            overlay = Settings.canDrawOverlays(context),
            writeSettings = Settings.System.canWrite(context),
            home = HomeRole.held(context),
            mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        )
    }
}
