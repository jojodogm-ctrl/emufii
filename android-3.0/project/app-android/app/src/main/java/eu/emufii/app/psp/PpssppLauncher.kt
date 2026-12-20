package eu.emufii.app.psp

import eu.emufii.app.library.startEmulatorActivity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import eu.emufii.app.R
import eu.emufii.app.azahar.LaunchResult
import eu.emufii.app.library.Rom
import eu.emufii.app.session.RomRef
import eu.emufii.app.library.Console
import eu.emufii.app.library.EmulatorPick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The relay DNATs this to the session host. Must match relay/firewall.js and the coordinator. */
const val HOST_SENTINEL = "10.66.1.1"

/** PPSSPP can't be driven by accessibility; we write its per-game INI via SAF, read at boot. */
class PpssppLauncher(private val context: Context) {

    private val config = PpssppConfigStore(context)

    fun installedPackage(): String? = EmulatorPick.packageFor(context, Console.PSP)

    fun openApp(): LaunchResult {
        val pkg = installedPackage() ?: return LaunchResult.NotInstalled
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return LaunchResult.NotInstalled
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startEmulatorActivity(intent)
            LaunchResult.Success
        }.getOrElse { LaunchResult.Error(it.message ?: "Unknown launch error") }
    }

    fun launchGame(romUri: Uri, pkg: String? = installedPackage()): LaunchResult {
        pkg ?: return LaunchResult.NotInstalled
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return LaunchResult.NotInstalled
        // PPSSPP reads its shortcut extra on cold and warm starts. SAF URIs may not match its VIEW filter.
        intent.putExtra("org.ppsspp.ppsspp.Shortcuts", romUri.toString())
        intent.clipData = ClipData.newRawUri(null, romUri)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return runCatching {
            context.startEmulatorActivity(intent)
            LaunchResult.Success
        }.getOrElse { LaunchResult.Error(it.message ?: "Unknown launch error") }
    }

    suspend fun launchPrivateGame(rom: RomRef, hostedServer: String?): LaunchResult {
        if (installedPackage() == null) return LaunchResult.NotInstalled
        val prepared = withContext(Dispatchers.IO) {
            config.applyPrivate(rom.uri, rom.productCode, rom.filename, rom.displayName, hostedServer)
        }
        return prepared.asLaunchError() ?: launchGame(rom.uri)
    }

    fun launchPublicGame(rom: Rom, pkg: String? = installedPackage()): LaunchResult {
        pkg ?: return LaunchResult.NotInstalled
        restorePublic(rom)?.let { return it }
        return launchGame(rom.uri, pkg)
    }

    fun launchAutoPublic(rom: Rom): LaunchResult? {
        if (installedPackage() == null) return LaunchResult.NotInstalled
        return when (val prepared = config.applyPublic(
            rom.uri, rom.productCode, rom.filename, rom.displayName,
            PspServers.chosenHost ?: PspServers.DEFAULT_HOST,
        )) {
            PpssppConfigResult.Success -> launchGame(rom.uri)
            PpssppConfigResult.NotConfigured,
            PpssppConfigResult.PermissionMissing,
            PpssppConfigResult.InvalidRoot,
            PpssppConfigResult.UnknownDiscId -> null
            else -> prepared.asLaunchError()
        }
    }

    /** Restore first, or PPSSPP shows Emufii's private values. */
    fun openPublicSettings(rom: Rom): LaunchResult {
        if (installedPackage() == null) return LaunchResult.NotInstalled
        restorePublic(rom)?.let { return it }
        return openApp()
    }

    private fun restorePublic(rom: Rom): LaunchResult.Error? =
        config.restorePublic(rom.uri, rom.productCode, rom.filename, rom.displayName).asLaunchError()

    private fun PpssppConfigResult.asLaunchError(): LaunchResult.Error? = when (this) {
        PpssppConfigResult.Success -> null
        PpssppConfigResult.NotConfigured -> LaunchResult.Error(
            context.getString(R.string.ppsspp_config_not_configured),
        )
        PpssppConfigResult.PermissionMissing -> LaunchResult.Error(
            context.getString(R.string.ppsspp_config_permission_missing),
        )
        PpssppConfigResult.InvalidRoot -> LaunchResult.Error(
            context.getString(R.string.ppsspp_config_invalid_root),
        )
        PpssppConfigResult.UnknownDiscId -> LaunchResult.Error(
            context.getString(R.string.ppsspp_config_unknown_game),
        )
        PpssppConfigResult.ActiveOverrides -> LaunchResult.Error(
            context.getString(R.string.ppsspp_config_active_overrides),
        )
        is PpssppConfigResult.Failure -> LaunchResult.Error(detail)
    }
}

object PpssppPackage {
    val candidates = listOf("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold")
}
