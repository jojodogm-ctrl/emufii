package eu.emufii.app.players

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import eu.emufii.app.azahar.LaunchResult
import eu.emufii.app.library.EmulatorPick
import eu.emufii.app.library.Rom
import eu.emufii.app.library.startEmulatorActivity

/** Opens a game alone in the emulator picked for its console, among those of `PlayerCatalog`. */
class PlayerLauncher(private val context: Context) {

    fun launchGame(rom: Rom): LaunchResult {
        val player = PlayerCatalog.player(rom.console, EmulatorPick.keyFor(context, rom.console)) ?: return LaunchResult.NotInstalled
        val id = if (PlayerLaunch.wantsId(player)) idIn(rom.uri) else null
        val spec = PlayerLaunch.gameSpec(player, rom.uri.toString(), pathOf(rom.uri), id, rom.filename, rom.titleIdHex) ?: return LaunchResult.Error(
            if (player.pkg == PlayerCatalog.PEANUTS || PlayerLaunch.wantsId(player)) "${rom.filename} does not hold an identifier ${player.name} can open: the game itself is installed in ${player.name}"
            else "${player.name} opens a file by its path, and this game's folder gives none"
        )
        return runCatching {
            context.startEmulatorActivity(intent(spec))
            LaunchResult.Success
        }.getOrElse { LaunchResult.Error(it.message ?: "Unknown launch error") }
    }

    /** The identifier a small text file holds: its first word, a longer file is not one of these. */
    private fun idIn(uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val head = ByteArray(64)
            val read = input.read(head).coerceAtLeast(0)
            String(head, 0, read, Charsets.US_ASCII).trim().split(Regex("\\s+")).firstOrNull()?.takeIf { it.isNotEmpty() }
        }
    }.getOrNull()

    private fun pathOf(uri: Uri): String? =
        runCatching { PlayerLaunch.pathOf(uri.authority, DocumentsContract.getDocumentId(uri)) }.getOrNull()

    private fun intent(spec: LaunchSpec): Intent = Intent(spec.action).apply {
        component = ComponentName(spec.pkg, spec.activity)
        val data = spec.data?.let(Uri::parse)
        when {
            data != null && spec.mime != null -> setDataAndType(data, spec.mime)
            data != null -> setData(data)
        }
        for ((key, value) in spec.strings) putExtra(key, value)
        for ((key, value) in spec.ints) putExtra(key, value)
        for ((key, value) in spec.lists) putExtra(key, value.toTypedArray())
        for ((key, value) in spec.flags) putExtra(key, value)
        // An address carried in an extra is covered by the grant only through the clip.
        spec.grant?.let {
            clipData = ClipData.newRawUri(null, Uri.parse(it))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
