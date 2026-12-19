package eu.emufii.app.romm

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.util.DeviceSecret
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal class RommAccount(context: Context) {
    private val secret = DeviceSecret(context, "romm_account", "emufii.romm")

    val saved get() = secret.saved

    fun read(): RommApi? {
        val saved = secret.read().takeIf { it.isNotEmpty() } ?: return null
        val data = JSONObject(saved)
        return RommApi(data.getString("server"), data.getString("token"))
    }

    fun save(api: RommApi, token: String) {
        val data = JSONObject().put("server", api.server).put("token", token)
        if (!secret.write(data.toString())) throw RommFailure(RommIssue.SECRET)
    }

    fun clear() {
        if (!secret.write("")) throw RommFailure(RommIssue.SECRET)
    }
}

internal suspend fun importRommGame(
    context: Context,
    api: RommApi,
    game: RommGame,
    tree: Uri,
    progress: (Long) -> Unit,
) = withContext(Dispatchers.IO) {
    val repo = RomsRepository.get(context)
    val console = game.console ?: throw RommFailure(RommIssue.UNSUPPORTED)
    val root = DocumentFile.fromTreeUri(context, tree) ?: throw RommFailure(RommIssue.FOLDER)
    val folder = root.findFile(console.wireName) ?: root.createDirectory(console.wireName)
    if (folder == null || !folder.isDirectory || !folder.canWrite()) throw RommFailure(RommIssue.FOLDER)
    if (folder.findFile(game.filename) != null) throw RommFailure(RommIssue.EXISTS)
    val file = folder.createFile("application/octet-stream", "romm-${UUID.randomUUID()}.part")
        ?: throw RommFailure(RommIssue.FOLDER)
    var complete = false
    try {
        val output = context.contentResolver.openOutputStream(file.uri, "w") ?: throw RommFailure(RommIssue.FOLDER)
        output.use { api.download(game, it, progress) }
        val cover = downloadCover(api, game)
        currentCoroutineContext().ensureActive()
        if (folder.findFile(game.filename) != null) throw RommFailure(RommIssue.EXISTS)
        if (!file.renameTo(game.filename)) throw RommFailure(RommIssue.FOLDER)
        val rom = repo.addFile(file.uri, console.wireName) ?: throw RommFailure(RommIssue.UNSUPPORTED)
        complete = true
        RommLibrary(context).link(api, game, rom)
        if (cover != null) runCatching {
            val store = ArtworkStore(context)
            if (store.chosenFor(rom) == null) {
                val dir = File(context.filesDir, "art").apply { mkdirs() }
                val image = File.createTempFile("romm-", ".img", dir)
                try {
                    image.writeBytes(cover)
                    store.choose(rom, Uri.fromFile(image).toString())
                } catch (e: Exception) {
                    image.delete()
                    throw e
                }
            }
        }
        rom
    } finally {
        if (!complete) file.delete()
    }
}

private suspend fun downloadCover(api: RommApi, game: RommGame): ByteArray? {
    for (path in listOfNotNull(game.cover, game.thumb).distinct()) {
        try {
            val bytes = api.image(path)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth in 1..8192 && bounds.outHeight in 1..8192) return bytes
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            continue
        }
    }
    return null
}
