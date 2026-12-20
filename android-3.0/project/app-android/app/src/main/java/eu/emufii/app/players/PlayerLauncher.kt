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
        val player = PlayerCatalog.player(rom.console, EmulatorPick.pickFor(context, rom)) ?: return LaunchResult.NotInstalled
        val shortcut = PlayerLaunch.wantsId(player, rom.filename)
        val id = if (shortcut) idIn(player, rom) else null
        val spec = PlayerLaunch.spec(player, rom.uri.toString(), pathOf(rom.uri), id, rom.filename) ?: return LaunchResult.Error(
            if (shortcut) "${rom.filename} does not hold an identifier ${player.name} can open: the game itself is installed in ${player.name}"
            else "${player.name} opens a file by its path, and this game's folder gives none"
        )
        return runCatching {
            context.startEmulatorActivity(intent(spec))
            LaunchResult.Success
        }.getOrElse { LaunchResult.Error(it.message ?: "Unknown launch error") }
    }

    private fun idIn(player: ExternalPlayer, rom: Rom): String? = runCatching {
        context.contentResolver.openInputStream(rom.uri)?.use { input ->
            val bytes = ByteArray(4097)
            var size = 0
            while (size < bytes.size) {
                val count = input.read(bytes, size, bytes.size - size)
                if (count < 0) return@use PlayerLaunch.shortcutId(player, rom.filename, String(bytes, 0, size, Charsets.UTF_8))
                size += count
            }
            null
        }
    }.getOrNull()

    private fun pathOf(uri: Uri): String? =
        runCatching { PlayerLaunch.pathOf(uri.authority, DocumentsContract.getDocumentId(uri)) }.getOrNull()

    private fun intent(spec: LaunchSpec): Intent = Intent(spec.action).apply {
        component = ComponentName(spec.pkg, spec.activity)
        val data = spec.data?.let { if (it.startsWith('/')) Uri.Builder().path(it).build() else Uri.parse(it) }
        when {
            data != null && spec.mime != null -> setDataAndType(data, spec.mime)
            data != null -> setData(data)
        }
        for ((key, value) in spec.strings) putExtra(key, value)
        for ((key, value) in spec.ints) putExtra(key, value)
        for ((key, value) in spec.lists) putExtra(key, value.toTypedArray())
        for ((key, value) in spec.flags) putExtra(key, value)
        spec.streamPath?.let { putExtra(Intent.EXTRA_STREAM, Uri.Builder().path(it).build()) }
        // An address carried in an extra is covered by the grant only through the clip.
        spec.grant?.let {
            clipData = ClipData.newRawUri(null, Uri.parse(it))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
