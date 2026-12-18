package eu.emufii.app.retroachievements

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.content.edit
import eu.emufii.app.BuildConfig
import eu.emufii.app.library.Console
import eu.emufii.app.library.NdsArchive
import eu.emufii.app.library.Rom
import eu.emufii.app.settings.EmufiiOnline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

sealed interface RaFailure {
    data object NoAccount : RaFailure
    data object BadKey : RaFailure
    data object NoUser : RaFailure
    data object Offline : RaFailure
    data class Server(val status: Int) : RaFailure
}

class RaException(val failure: RaFailure) : Exception(failure.toString())

/** How a file was tied to a RetroAchievements game: by its hash, or, failing that, by its name only. */
data class RaLink(val gameId: Int, val title: String, val byTitle: Boolean, val hash: String?, val achievements: Int)

sealed interface RaIdentity {
    data class Linked(val link: RaLink) : RaIdentity
    /** Hashed, and RetroAchievements knows no game with that hash nor that name. */
    data class Unknown(val hash: String?) : RaIdentity
    data object Unreadable : RaIdentity
}

sealed interface RaCheck {
    data object Idle : RaCheck
    data object Checking : RaCheck
    data class Ok(val profile: RaProfile) : RaCheck
    data class Failed(val failure: RaFailure) : RaCheck
}

/**
 * What Emufii shows of RetroAchievements: the player's progress per game, read through the Web API with their own
 * key. Nothing unlocks here; the emulators do that, logged in on their side.
 */
class RetroAchievements private constructor(context: Context) {
    private val app = context.applicationContext
    private val vault = RaVault(app)
    private val dir = File(app.filesDir, "retroachievements").apply { mkdirs() }
    private val hashes = app.getSharedPreferences("retroachievements_hashes", Context.MODE_PRIVATE)
    private val links = app.getSharedPreferences("retroachievements_links", Context.MODE_PRIVATE)
    private val unlockState = app.getSharedPreferences("retroachievements_unlocks", Context.MODE_PRIVATE)
    private val unlockSweep = Mutex()
    private val accountLock = Any()
    private var accountGeneration = 0L
    private val listLocks = HashMap<Int, Mutex>()
    private val memory = java.util.concurrent.ConcurrentHashMap<String, RaProgress>()
    // Opened once: the AndroidKeyStore costs milliseconds per call, too much to ask on every recomposition.
    @Volatile private var apiKey: String = vault.apiKey

    data class Account(val user: String, val hasKey: Boolean) {
        val ready: Boolean get() = user.isNotBlank() && hasKey
    }

    private val _account = MutableStateFlow(readAccount())
    val account: StateFlow<Account> = _account.asStateFlow()

    private val _check = MutableStateFlow<RaCheck>(RaCheck.Idle)
    val check: StateFlow<RaCheck> = _check.asStateFlow()

    /** Bumped whenever a link or a progress lands, for the card's line to read the cache again. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun readAccount() = Account(vault.user, apiKey.isNotBlank())

    /** "••••9F2c": enough to recognise one's key, never enough to use it. */
    fun maskedKey(): String? = apiKey.takeIf { it.isNotBlank() }?.let { "••••" + it.takeLast(4) }

    fun setUser(user: String) = synchronized(accountLock) {
        vault.user = user
        accountChanged()
    }

    fun setKey(key: String) = synchronized(accountLock) {
        vault.apiKey = key
        apiKey = key.trim()
        accountChanged()
    }

    fun forget() = synchronized(accountLock) {
        vault.clear()
        apiKey = ""
        unlockState.edit { clear() }
        memory.clear()
        dir.listFiles { f -> f.name.startsWith("progress-") }?.forEach { it.delete() }
        accountChanged()
    }

    private fun accountChanged() {
        accountGeneration++
        _account.value = readAccount()
        _check.value = RaCheck.Idle
        _revision.value++
    }

    suspend fun testConnection() {
        _check.value = RaCheck.Checking
        _check.value = runCatching { profile() }.fold(
            onSuccess = { RaCheck.Ok(it) },
            onFailure = { RaCheck.Failed((it as? RaException)?.failure ?: RaFailure.Offline) },
        )
    }

    suspend fun profile(): RaProfile {
        val user = vault.user
        val body = get("API_GetUserProfile.php", "u" to user)
        return RaParse.profile(body) ?: throw RaException(RaFailure.NoUser)
    }

    private class UnlockRequest(val generation: Long, val user: String, val key: String, val cursor: RaUnlockCursor)

    internal suspend fun sweepUnlocks(publish: (List<RaUnlock>) -> Boolean) = unlockSweep.withLock {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val request = synchronized(accountLock) {
                val user = vault.user
                if (!EmufiiOnline.enabled.value || user.isBlank() || apiKey.isBlank()) return@withContext
                val identity = user.lowercase()
                val sameAccount = unlockState.getString("user", null) == identity
                val cursor = if (sameAccount) {
                    RaUnlockCursor(unlockState.getLong("at", now), unlockState.getStringSet("ties", null).orEmpty())
                } else {
                    RaUnlockCursor(now, emptySet()).also {
                        unlockState.edit { putString("user", identity); putLong("at", it.at); remove("ties") }
                    }
                }
                UnlockRequest(accountGeneration, user, apiKey, cursor)
            }
            val body = getForAccount("API_GetUserRecentAchievements.php", request.user, request.key,
                "u" to request.user, "m" to request.cursor.lookbackMinutes(now).toString())
            val fresh = request.cursor.fresh(RaParse.recentUnlocks(body), System.currentTimeMillis())
            currentCoroutineContext().ensureActive()
            synchronized(accountLock) {
                if (request.generation != accountGeneration || !EmufiiOnline.enabled.value || fresh.isEmpty()) return@withContext
                if (!publish(fresh)) return@withContext
                val cursor = request.cursor.advance(fresh)
                unlockState.edit { putLong("at", cursor.at); putStringSet("ties", cursor.ties) }
                fresh.map { it.gameId }.distinct().forEach { gameId ->
                    memory.remove(memoryKey(gameId))
                    progressFile(gameId)?.takeIf { it.isFile }?.setLastModified(0)
                }
                _revision.value++
            }
        }
    }

    suspend fun identify(rom: Rom): RaIdentity {
        val systems = RaSystems.of(rom.console) ?: return RaIdentity.Unreadable
        val hash = hashOf(rom)
        val lists = systems.map { gameList(it) }.flatten()
        val link = withContext(Dispatchers.Default) { RaMatch.byHash(lists, hash) ?: RaMatch.byTitle(lists, rom.displayName) }
        rememberLink(rom, link)
        return when {
            link != null -> RaIdentity.Linked(link)
            hash == null && !RaSystems.hashable(rom.console, rom.filename) -> RaIdentity.Unknown(null)
            hash == null -> RaIdentity.Unreadable
            else -> RaIdentity.Unknown(hash)
        }
    }

    /** The last link found for this file, without reading it or the network. */
    fun cachedLink(rom: Rom): RaLink? {
        return RaCache.decodeLink(links.getString(rom.uri.toString(), null) ?: return null)
    }

    private fun rememberLink(rom: Rom, link: RaLink?) {
        links.edit {
            if (link == null) remove(rom.uri.toString())
            else putString(rom.uri.toString(), RaCache.encodeLink(link))
        }
        _revision.value++
    }

    /** Hashed once per file version: a PSP EBOOT or a GameCube DOL is several megabytes to read. */
    suspend fun hashOf(rom: Rom): String? = withContext(Dispatchers.IO) {
        if (!RaSystems.hashable(rom.console, rom.filename)) return@withContext null
        val stamp = stamp(rom.uri)
        val key = rom.uri.toString()
        RaCache.hashFrom(hashes.getString(key, null), stamp)?.let { return@withContext it }
        val hash = runCatching { computeHash(rom) }
            .onFailure { Log.w(TAG, "hash failed for ${rom.filename}", it) }
            .getOrNull()
        if (hash != null) {
            Log.i(TAG, "${rom.console.wireName} ${rom.filename} -> $hash")
            hashes.edit { putString(key, RaCache.hashEntry(stamp, hash)) }
        }
        hash
    }

    private fun computeHash(rom: Rom): String? {
        val resolver = app.contentResolver
        if (rom.console == Console.ARCADE || rom.console == Console.NEO_GEO) return RaHash.arcade(rom.filename)
        if (rom.console == Console.DS && NdsArchive.isArchive(rom.filename)) {
            return StreamRaFile(Long.MAX_VALUE) {
                resolver.openInputStream(rom.uri)?.let { NdsArchive.openRom(it) }
            }.use { RaHash.nintendoDs(it) }
        }
        return resolver.openFileDescriptor(rom.uri, "r")?.use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                val file = ChannelRaFile(channel)
                when (rom.console) {
                    Console.DS -> RaHash.nintendoDs(file)
                    Console.GAMECUBE -> RaHash.gamecube(file)
                    Console.PSP -> when {
                        RaHash.isPbp(file) -> RaHash.wholeFile(file)
                        else -> openRaDisc(file)?.let(RaHash::psp)
                    }
                    Console.PS2 -> openRaDisc(file)?.let(RaHash::ps2)
                    Console.NES, Console.FDS -> RaHash.nes(file)
                    Console.SNES -> RaHash.snes(file)
                    Console.N64 -> RaHash.n64(file)
                    Console.GB, Console.GBC, Console.GBA, Console.MASTER_SYSTEM, Console.MEGA_DRIVE, Console.GAME_GEAR,
                    Console.SEGA_32X, Console.NGP, Console.NGPC -> RaHash.wholeFile(file)
                    else -> null
                }
            }
        }
    }

    private fun stamp(uri: Uri): String = runCatching {
        app.contentResolver.query(
            uri,
            arrayOf(DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED),
            null, null, null
        )?.use { c -> if (c.moveToFirst()) "${c.getLong(0)}-${c.getLong(1)}" else null }
    }.getOrNull() ?: RaCache.UNKNOWN_STAMP

    /** Every game of one system with its hashes, kept a week: a list RetroAchievements rarely changes. */
    suspend fun gameList(system: Int): List<RaListedGame> {
        val lock = synchronized(listLocks) { listLocks.getOrPut(system) { Mutex() } }
        return lock.withLock {
            val file = File(dir, "list-$system.json")
            val stored = withContext(Dispatchers.IO) { if (file.exists()) file.lastModified() else null }
            if (stored != null && RaCache.isFresh(stored, System.currentTimeMillis(), LIST_TTL_MS)) return@withLock parseList(file)
            try {
                val body = get("API_GetGameList.php", "i" to system.toString(), "h" to "1")
                // A system's list runs to megabytes of JSON: parsed off the main thread.
                withContext(Dispatchers.IO) {
                    writeAtomically(file, body)
                    RaParse.gameList(body)
                }
            } catch (e: RaException) {
                // An old list beats none: a handheld is often offline.
                if (file.exists() && e.failure !is RaFailure.BadKey) parseList(file) else throw e
            }
        }
    }

    private suspend fun parseList(file: File): List<RaListedGame> = withContext(Dispatchers.IO) {
        runCatching { RaParse.gameList(file.readText()) }.getOrDefault(emptyList())
    }


    /** The cached progress, however old; null when this game was never opened with this account. */
    suspend fun cachedProgress(gameId: Int): RaProgress? {
        peekProgress(gameId)?.let { return it }
        val file = progressFile(gameId) ?: return null
        return withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext null
            runCatching { RaParse.progress(file.readText(), file.lastModified()) }.getOrNull()
        }?.also { memory[memoryKey(gameId)] = it }
    }

    /** What this run already read, without touching the disk: safe during composition. */
    fun peekProgress(gameId: Int): RaProgress? = memory[memoryKey(gameId)]

    private fun memoryKey(gameId: Int) = vault.user.lowercase() + "|" + gameId

    fun isFresh(progress: RaProgress?): Boolean =
        progress != null && RaCache.isFresh(progress.fetchedAt, System.currentTimeMillis(), PROGRESS_TTL_MS)

    suspend fun progress(gameId: Int): RaProgress {
        val body = get("API_GetGameInfoAndUserProgress.php", "g" to gameId.toString(), "u" to vault.user, "a" to "1")
        val now = System.currentTimeMillis()
        val parsed = withContext(Dispatchers.Default) { RaParse.progress(body, now) } ?: throw RaException(RaFailure.NoUser)
        progressFile(gameId)?.let { withContext(Dispatchers.IO) { writeAtomically(it, body) } }
        memory[memoryKey(gameId)] = parsed
        _revision.value++
        return parsed
    }

    private fun progressFile(gameId: Int): File? {
        val user = vault.user.lowercase().takeIf { it.isNotBlank() } ?: return null
        val safe = user.replace(Regex("[^a-z0-9_-]"), "_")
        return File(dir, "progress-$safe-$gameId.json")
    }

    private fun writeAtomically(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }


    private suspend fun get(endpoint: String, vararg params: Pair<String, String>): String =
        getForAccount(endpoint, vault.user, apiKey, *params)

    private suspend fun getForAccount(
        endpoint: String,
        user: String,
        key: String,
        vararg params: Pair<String, String>,
    ): String = withContext(Dispatchers.IO) {
        if (user.isBlank() || key.isBlank()) throw RaException(RaFailure.NoAccount)
        val query = (params.toList() + ("y" to key)).joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        val connection = try {
            URL("$API/$endpoint?$query").openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw RaException(RaFailure.Offline)
        }
        connection.connectTimeout = 8_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("User-Agent", "Emufii/${BuildConfig.VERSION_NAME}")
        connection.setRequestProperty("Accept", "application/json")
        try {
            val status = try {
                connection.responseCode
            } catch (e: java.io.IOException) {
                throw RaException(RaFailure.Offline)
            }
            when (status) {
                200 -> connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }.also { body ->
                    // A wrong key answers 200 on some routes, with an error object in place of the data.
                    if (body.trimStart().startsWith("{") && body.contains("\"Error\"") && !body.contains("\"ID\"") && !body.contains("\"User\"")) {
                        throw RaException(RaFailure.BadKey)
                    }
                }
                401, 403 -> throw RaException(RaFailure.BadKey)
                404 -> throw RaException(RaFailure.NoUser)
                else -> throw RaException(RaFailure.Server(status))
            }
        } catch (e: RaException) {
            throw e
        } catch (e: Exception) {
            throw RaException(RaFailure.Offline)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val TAG = "RetroAchievements"
        private const val API = "https://retroachievements.org/API"
        private const val LIST_TTL_MS = 7L * 24 * 60 * 60 * 1000
        /** Long enough that reopening the card does not ask again, short enough that a fresh unlock shows. */
        private const val PROGRESS_TTL_MS = 30_000L

        @Volatile private var instance: RetroAchievements? = null

        fun get(context: Context): RetroAchievements =
            instance ?: synchronized(this) { instance ?: RetroAchievements(context).also { instance = it } }
    }
}

/** Emufii's consoles in RetroAchievements' system ids (`rc_consoles.h`). */
object RaSystems {
    fun of(console: Console): List<Int>? = when (console) {
        Console.DS -> listOf(18, 78)
        Console.PSP -> listOf(41)
        Console.PS2 -> listOf(21)
        Console.GAMECUBE -> listOf(16)
        Console.WII -> listOf(19)
        Console.NES -> listOf(7)
        Console.SNES -> listOf(3)
        Console.N64 -> listOf(2)
        // A Game Boy Color cartridge that also runs on the first Game Boy may be filed under either.
        Console.GB -> listOf(4, 6)
        Console.GBC -> listOf(6, 4)
        Console.GBA -> listOf(5)
        Console.PS1 -> listOf(12)
        Console.MASTER_SYSTEM -> listOf(11)
        Console.MEGA_DRIVE -> listOf(1)
        Console.GAME_GEAR -> listOf(15)
        Console.SATURN -> listOf(39)
        Console.DREAMCAST -> listOf(40)
        // Disk System games were filed with the NES before the system had its own list.
        Console.FDS -> listOf(81, 7)
        Console.SEGA_CD -> listOf(9)
        Console.SEGA_32X -> listOf(10)
        Console.NGP, Console.NGPC -> listOf(14)
        Console.NEO_GEO_CD -> listOf(56)
        // RetroAchievements files the Neo Geo's cartridges with the arcade.
        Console.ARCADE, Console.NEO_GEO -> listOf(27)
        // RetroAchievements lists the 3DS (62) as an inactive system and has no Switch at all.
        Console.THREE_DS, Console.SWITCH -> null
        // No achievements there for the Wii U (20), the Xbox (22), DOS (26) or the PlayStation 3 (82), nor for the rest.
        else -> null
    }

    private val ARCHIVES = setOf("zip", "7z")

    /**
     * Whether the file can be hashed here. Wii discs are encrypted per partition and stored as RVZ/WIA/WBFS on these
     * devices, and an RVZ or WIA GameCube disc would need Dolphin's decompressor: those fall back to the name, as do a
     * zipped cartridge and the CD consoles, hashed track by track through their cue sheet.
     */
    fun hashable(console: Console, filename: String): Boolean {
        val ext = filename.substringAfterLast('.', "").lowercase()
        return when (console) {
            Console.DS, Console.PSP, Console.PS2 -> true
            Console.GAMECUBE -> ext !in setOf("rvz", "wia", "gcz", "wbfs", "ciso")
            Console.NES, Console.SNES, Console.N64, Console.FDS, Console.GB, Console.GBC, Console.GBA, Console.MASTER_SYSTEM,
            Console.MEGA_DRIVE, Console.GAME_GEAR, Console.SEGA_32X, Console.NGP, Console.NGPC -> ext !in ARCHIVES
            Console.ARCADE, Console.NEO_GEO -> ext in ARCHIVES
            else -> false
        }
    }
}

object RaMatch {
    fun byHash(games: List<RaListedGame>, hash: String?): RaLink? {
        if (hash == null) return null
        val game = games.firstOrNull { hash in it.hashes } ?: return null
        return RaLink(game.id, game.title, byTitle = false, hash = hash, achievements = game.achievements)
    }

    /**
     * The name alone, only on an exact match once both sides are folded; a hack, a homebrew or a subset (`~Hack~`,
     * `[Subset - …]`) never stands in for the game, and among equals the one with achievements wins.
     */
    fun byTitle(games: List<RaListedGame>, name: String): RaLink? {
        val wanted = fold(name)
        if (wanted.isEmpty()) return null
        val game = games
            .filter { !it.title.contains('~') && !it.title.contains("[Subset", ignoreCase = true) }
            .filter { fold(it.title) == wanted }
            .maxByOrNull { it.achievements }
            ?: return null
        return RaLink(game.id, game.title, byTitle = true, hash = null, achievements = game.achievements)
    }

    fun fold(title: String): String {
        var t = Normalizer.normalize(title, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        t = t.replace(Regex("\\([^\\)]*\\)|\\[[^\\]]*\\]"), " ").lowercase().replace("&", " and ")
        t = t.replace(Regex("^the\\s+"), "").replace(Regex(",\\s*the\\b"), "")
        return t.replace(Regex("[^a-z0-9]+"), "")
    }
}

/** The small records kept between runs, as text in SharedPreferences. */
object RaCache {
    /** A provider that will not say a file's size and date: its hash is never trusted from the cache. */
    const val UNKNOWN_STAMP = "?"

    fun hashEntry(stamp: String, hash: String): String = "$stamp|$hash"

    fun hashFrom(raw: String?, stamp: String): String? {
        if (raw == null || stamp == UNKNOWN_STAMP) return null
        val parts = raw.split('|')
        return parts.takeIf { it.size == 2 && it[0] == stamp }?.get(1)
    }

    /** The title last: it is the only field that may itself hold a `|`. */
    fun encodeLink(link: RaLink): String = "${link.gameId}|${if (link.byTitle) "t" else "h"}|${link.hash.orEmpty()}|${link.title}"

    fun decodeLink(raw: String): RaLink? {
        val parts = raw.split('|', limit = 4)
        if (parts.size < 4) return null
        val id = parts[0].toIntOrNull() ?: return null
        return RaLink(id, parts[3], parts[1] == "t", parts[2].ifBlank { null }, 0)
    }

    /** A clock set back never makes a record look fresh forever. */
    fun isFresh(storedAt: Long, now: Long, ttl: Long): Boolean = storedAt in (now - ttl + 1)..now
}
