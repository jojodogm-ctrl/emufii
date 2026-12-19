package eu.emufii.app.romm

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.core.content.edit
import androidx.documentfile.provider.DocumentFile
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.profile.ProfileSync
import eu.emufii.app.profile.spark
import eu.emufii.app.ui.notify.Notices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.InputStream

private fun InputStream.saveData(): ByteArray {
    val result = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(32768)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        if (result.size() + n > RommApi.MAX_SAVE) throw RommFailure(RommIssue.SAVE)
        result.write(buffer, 0, n)
    }
    if (result.size() == 0) throw RommFailure(RommIssue.SAVE)
    return result.toByteArray()
}

internal fun Rom.nativeSave(context: Context): File? {
    if (console !in setOf(Console.NES, Console.SNES, Console.N64)) return null
    val code = productCode?.takeIf { it.matches(Regex("[A-Za-z0-9]+-[A-Fa-f0-9]{8}")) } ?: return null
    return File(context.filesDir, "retro/${console.name.lowercase()}/$code.srm")
}

internal class RommLibrary(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("romm_library", Context.MODE_PRIVATE)

    fun link(api: RommApi, game: RommGame, rom: Rom) {
        prefs.edit {
            putString("game.${api.accountId}.${game.id}", rom.uri.toString())
            if (rom.nativeSave(app) != null) {
                putLong("save.${api.accountId}.${rom.uri}.${rom.productCode}", game.id)
            }
        }
    }

    suspend fun installed(api: RommApi, games: List<RommGame>): Map<Long, Rom> = withContext(Dispatchers.IO) {
        val links = games.mapNotNull { game ->
            prefs.getString("game.${api.accountId}.${game.id}", null)?.let { game to it }
        }
        if (links.isEmpty()) return@withContext emptyMap()
        val files = RomsRepository.get(app).cachedOrScan().associateBy { it.uri.toString() }
        links.mapNotNull { (game, path) ->
            val rom = files[path] ?: return@mapNotNull null
            if (rom.filename != game.filename || rom.console != game.console ||
                (game.bytes > 0 && rom.size > 0 && rom.size != game.bytes)) return@mapNotNull null
            game.id to rom
        }.toMap()
    }

    fun automatic(api: RommApi) = prefs.getString("automatic", null) == api.accountId

    fun setAutomatic(api: RommApi?) {
        prefs.edit { putString("automatic", api?.accountId) }
        activeSync?.cancel()
    }

    suspend fun send(api: RommApi, game: RommGame, uri: Uri?, local: File?) = withContext(Dispatchers.IO) {
        val name = if (uri == null) game.filename.substringBeforeLast('.') + ".srm"
            else DocumentFile.fromSingleUri(app, uri)?.name ?: "game.sav"
        val bytes = (if (uri == null) local?.inputStream() else app.contentResolver.openInputStream(uri))
            ?.use { it.saveData() } ?: throw RommFailure(RommIssue.SAVE)
        api.upload(game.id, name, bytes)
    }

    suspend fun receive(api: RommApi, game: RommGame, save: RommSave, uri: Uri?, local: File?) = withContext(Dispatchers.IO) {
        val bytes = api.saveBytes(save)
        if (uri != null) {
            app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: throw RommFailure(RommIssue.SAVE)
        } else {
            if (local == null || !save.name.endsWith(".srm", true)) throw RommFailure(RommIssue.SAVE)
            lock.withLock {
                restore(local, bytes)
                if (save.slot == EMUFII_SLOT) prefs.edit { putString(baseline(api, game.id), bytes.saveDigest()) }
            }
        }
    }

    private fun restore(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        if (file.exists()) {
            if (file.length() != bytes.size.toLong()) throw RommFailure(RommIssue.SAVE)
            file.copyTo(File(file.parentFile, "${file.name}.${System.currentTimeMillis()}.bak"))
        }
        val target = AtomicFile(file)
        val out = target.startWrite()
        try {
            out.write(bytes)
            target.finishWrite(out)
        } catch (e: Exception) {
            target.failWrite(out)
            throw e
        }
    }

    private fun baseline(api: RommApi, game: Long) = "synced.${api.accountId}.$game"

    // Runs on the engine's loader thread, before SRAM is opened or after nativeClose has flushed it.
    fun sync(uri: Uri, file: File, beforePlay: Boolean) {
        if (!prefs.contains("automatic")) return
        val profile = ProfileSync.get(app).server
        if (!profile.value.spark) return
        try {
            runBlocking {
                withTimeout(10_000) {
                    lock.withLock {
                        val api = RommAccount(app).read() ?: return@withLock
                        val game = prefs.getLong("save.${api.accountId}.$uri.${file.nameWithoutExtension}", -1)
                        if (game <= 0 || !automatic(api)) return@withLock
                        val owner = currentCoroutineContext()[Job]!!
                        activeSync = owner
                        val watch = launch { profile.collectLatest { if (!it.spark) owner.cancel() } }
                        try {
                            val key = baseline(api, game)
                            val local = file.takeIf { it.isFile }?.inputStream()?.use { it.saveData() }
                            syncRommSave(api, game, file.name, local, prefs.getString(key, null), beforePlay,
                                allowed = { owner.isActive && profile.value.spark && automatic(api) },
                                restore = { restore(file, it) },
                                record = { hash -> prefs.edit { putString(key, hash) } })
                        } finally {
                            watch.cancel()
                            activeSync = null
                        }
                    }
                }
            }
        } catch (e: Exception) {
            val conflict = (e as? RommFailure)?.issue == RommIssue.CONFLICT
            Notices.info(app.getString(if (conflict) R.string.romm_conflict else R.string.romm_sync_failed), "romm-sync")
        }
    }

    private companion object {
        val lock = Mutex()
        @Volatile var activeSync: Job? = null
    }
}
