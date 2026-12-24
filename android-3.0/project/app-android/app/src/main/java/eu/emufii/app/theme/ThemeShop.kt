package eu.emufii.app.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.edit
import eu.emufii.app.BuildConfig
import eu.emufii.app.network.ClientAuth
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.network.ThemeSubmission
import eu.emufii.app.profile.AvatarSync
import eu.emufii.app.profile.DiscordAccount
import eu.emufii.app.profile.ProfileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * The community store, read-only: the list the coordinator publishes, kept on disk so the store opens offline, its
 * previews cached by hash, and packages installed through the same checks as a file the player imports.
 */
object ThemeShop {
    private const val TAG = "ThemeShop"

    class Item(
        val id: String,
        val name: String,
        val author: String,
        val version: String,
        val description: String,
        val licence: String,
        val minAppVersion: Int,
        val parts: Set<ThemePart>,
        val accent: Color?,
        val sha256: String,
        val size: Long,
        val previews: List<String>,
        val likes: Int,
        val installs: Int,
        val featured: Boolean,
        val publishedAt: Long,
        val updatedAt: Long,
        val revoked: Boolean,
    )

    sealed interface Shelf {
        data object Loading : Shelf
        /** This coordinator runs no store. */
        data object Closed : Shelf
        data class Maintenance(val message: String) : Shelf
        /** Never synced and nothing reachable. */
        data object Unreachable : Shelf
        class Ready(val items: List<Item>, val syncedAt: Long, val offline: Boolean) : Shelf
    }

    private val _shelf = MutableStateFlow<Shelf>(Shelf.Loading)
    val shelf: StateFlow<Shelf> = _shelf.asStateFlow()

    data class LikedThemes(val profileId: String?, val ids: Set<String> = emptySet()) {
        fun forProfile(id: String): Set<String> = if (id == profileId) ids else emptySet()
    }

    private val _liked = MutableStateFlow(LikedThemes(null))
    val liked = _liked.asStateFlow()

    /** The theme being downloaded and checked, at most one at a time. */
    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()

    private val client by lazy { CoordinatorClient() }
    private val sync = Mutex()

    private fun dir(context: Context) = File(context.filesDir, "theme-store").apply { mkdirs() }
    private fun previews(context: Context) = File(dir(context), "previews").apply { mkdirs() }
    private fun cacheFile(context: Context) = File(dir(context), "index.json")

    fun parse(text: String): List<Item> {
        val a = JSONObject(text).getJSONArray("themes")
        val keys = ThemePart.entries.associateBy { it.key }
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val sha = o.optString("sha256").takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: return@mapNotNull null
            val parts = o.optJSONArray("parts")?.let { p -> (0 until p.length()).mapNotNull { keys[p.optString(it)] }.toSet() }.orEmpty()
            val previews = o.optJSONArray("previews")?.let { p -> (0 until p.length()).map { p.optString(it) } }.orEmpty()
                .filter { it.matches(Regex("[0-9a-f]{64}\\.(png|webp|jpg)")) }
            Item(
                id = id, name = o.optString("name"), author = o.optString("author"), version = o.optString("version"),
                description = o.optString("description"), licence = o.optString("licence"),
                minAppVersion = o.optInt("minAppVersion"), parts = parts,
                accent = o.optString("accent").takeIf { it.isNotEmpty() }?.let(ThemeTokens::parseColor),
                sha256 = sha, size = o.optLong("size"), previews = previews,
                likes = o.optInt("likes"), installs = o.optInt("installs"), featured = o.optBoolean("featured"),
                publishedAt = o.optLong("publishedAt"), updatedAt = o.optLong("updatedAt"), revoked = o.optBoolean("revoked"),
            )
        }
    }

    internal fun cachedClosure(state: Map<String, *>, language: String, now: Long): Shelf? {
        if (state["closed"] == true) return Shelf.Closed
        val message = state["message"] as? String ?: return null
        val until = state["until"] as? Long
        if (until != null && until <= now) return null
        return Shelf.Maintenance(if (state["language"] == language) message else "")
    }

    internal suspend fun restoreShelf(cache: File, dropRevoked: suspend (List<Item>) -> Unit): Shelf {
        val (items, syncedAt) = withContext(Dispatchers.IO) {
            runCatching { parse(cache.readText()) to cache.lastModified() }.getOrNull()
        } ?: return Shelf.Unreachable
        dropRevoked(items)
        return Shelf.Ready(shown(items), syncedAt, offline = true)
    }

    /** Check for maintenance before displaying the cached catalogue. */
    suspend fun refresh(context: Context) = sync.withLock {
        val app = context.applicationContext
        val cache = cacheFile(app)
        val closure = app.getSharedPreferences("theme-store-maintenance", Context.MODE_PRIVATE)
        val language = context.resources.configuration.locales[0].toLanguageTag()
        fun activeClosure() = cachedClosure(closure.all, language, ClientAuth.nowSeconds())

        val owner = identity(app)
        if (_liked.value.profileId != owner?.first) _liked.value = LikedThemes(owner?.first)
        val previous = _shelf.value as? Shelf.Ready
        _shelf.value = activeClosure() ?: Shelf.Loading
        client.themeIndex(language).mapCatching { bytes ->
            val text = String(bytes, Charsets.UTF_8)
            text to parse(text)
        }.onSuccess { (text, items) ->
            closure.edit { clear() }
            withContext(Dispatchers.IO) {
                try {
                    val tmp = File(cache.parentFile, "index.json.tmp")
                    tmp.writeText(text)
                    if (!tmp.renameTo(cache)) Log.w(TAG, "Could not replace the cached theme index")
                } catch (err: IOException) {
                    Log.w(TAG, "Could not cache the theme index", err)
                }
            }
            dropRevoked(app, items)
            _shelf.value = Shelf.Ready(shown(items), System.currentTimeMillis(), offline = false)
        }.onFailure { err ->
            _shelf.value = when {
                err is CoordinatorError.Maintenance && err.service == "themes" -> {
                    closure.edit {
                        clear()
                        putString("language", language)
                        putString("message", err.notice)
                        putLong("until", err.until ?: Long.MAX_VALUE)
                    }
                    Shelf.Maintenance(err.notice)
                }
                err is CoordinatorError.NotFound -> {
                    closure.edit {
                        clear()
                        putBoolean("closed", true)
                    }
                    Shelf.Closed
                }
                else -> activeClosure() ?: previous?.let { Shelf.Ready(it.items, it.syncedAt, offline = true) }
                    ?: restoreShelf(cache) { dropRevoked(app, it) }
            }
        }
        if (_shelf.value is Shelf.Ready) {
            owner?.let { (id, key) -> client.likedThemes(id, key).onSuccess { _liked.value = LikedThemes(id, it) } }
        }
    }

    private fun shown(items: List<Item>) = items.filter { !it.revoked && it.minAppVersion <= BuildConfig.VERSION_CODE }

    private suspend fun dropRevoked(context: Context, items: List<Item>) {
        for (item in items.filter { it.revoked }) {
            if (ThemeStore.revoke(context, item.id)) {
                eu.emufii.app.ui.notify.Notices.info(context.getString(eu.emufii.app.R.string.shop_revoked, item.name))
            }
        }
    }

    private fun identity(context: Context): Pair<String, String>? = runCatching {
        ProfileStore(context).profile.value.id to AvatarSync.get(context).ownerKey()
    }.getOrNull()

    private val memory = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    /** A preview at most [maxWidth] px wide, from memory, disk or the coordinator; null when none can be had. */
    suspend fun preview(context: Context, name: String, maxWidth: Int): ImageBitmap? {
        val key = "$name@$maxWidth"
        memory.get(key)?.let { return it }
        val file = File(previews(context), name)
        if (!file.isFile) {
            val bytes = client.themePreview(name).getOrNull() ?: return null
            if (sha256(bytes) != name.substringBefore('.')) return null
            withContext(Dispatchers.IO) {
                val tmp = File(file.parentFile, "$name.tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(file)
            }
        }
        return withContext(Dispatchers.Default) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outWidth > 4096 || bounds.outHeight > 4096) return@runCatching null
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.HARDWARE
                }
                BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        }?.also { memory.put(key, it) }
    }

    /** Downloaded, checked against the list's hash and size, then installed as an imported file is. */
    suspend fun install(context: Context, item: Item): ThemeStore.InstallResult {
        val app = context.applicationContext
        if (_busy.value != null) return ThemeStore.InstallResult.Refused("busy")
        _busy.value = item.id
        try {
            val bytes = client.themePackage(item.sha256).getOrElse {
                return ThemeStore.InstallResult.Refused(app.getString(eu.emufii.app.R.string.shop_download_failed))
            }
            if (bytes.size.toLong() != item.size || sha256(bytes) != item.sha256) {
                return ThemeStore.InstallResult.Refused(app.getString(eu.emufii.app.R.string.shop_download_damaged))
            }
            val zip = File(dir(app), ".download-${System.nanoTime()}")
            try {
                withContext(Dispatchers.IO) { zip.writeBytes(bytes) }
                val result = ThemeStore.installZip(app, zip, item.sha256)
                if (result is ThemeStore.InstallResult.Done) {
                    identity(app)?.let { (id, key) -> client.themeInstalled(id, key, item.id) }
                    refresh(context)
                }
                return result
            } finally {
                zip.delete()
            }
        } finally {
            _busy.value = null
        }
    }

    sealed interface Sent {
        data object Done : Sent
        /** Publishing wants a linked Discord account. */
        data object NeedsAccount : Sent
        /** The coordinator's reason, in its own words. */
        class Refused(val reason: String) : Sent
        data object TooLarge : Sent
        data object Unreachable : Sent
    }

    data class Submissions(val owner: String, val themes: List<ThemeSubmission>)
    private val _mine = MutableStateFlow<Submissions?>(null)
    val mine = _mine.asStateFlow()

    private val _sending = MutableStateFlow<String?>(null)
    val sending: StateFlow<String?> = _sending.asStateFlow()

    private fun author(context: Context) = if (DiscordAccount.get(context).linked.value != null) identity(context) else null

    suspend fun refreshMine(context: Context) {
        val owner = author(context) ?: return
        client.myThemes(owner.first, owner.second).onSuccess { (_, themes) ->
            if (author(context) == owner) _mine.value = Submissions(owner.first, themes)
        }
    }

    /** Sends the installed theme [themeId] as it stands; it then waits for the team's answer. */
    suspend fun submit(context: Context, themeId: String): Sent {
        val app = context.applicationContext
        val owner = author(app) ?: return Sent.NeedsAccount
        if (ThemeStore.installed.value.any { it.id == themeId && it.imported }) return Sent.Refused("a theme imported from another launcher stays on this console")
        if (_sending.value != null) return Sent.Unreachable
        _sending.value = themeId
        try {
            val zip = ThemeStore.pack(app, themeId, PACKAGE_MAX) ?: return Sent.TooLarge
            if (author(app) != owner) return Sent.NeedsAccount
            val err = client.submitTheme(owner.first, owner.second, zip).exceptionOrNull() ?: run {
                refreshMine(app)
                return Sent.Done
            }
            Log.w(TAG, "submit", err)
            val http = err as? CoordinatorError.Http ?: return Sent.Unreachable
            return when (http.status) {
                403 -> if (http.detail?.contains("Discord") == true) Sent.NeedsAccount else Sent.Unreachable
                413 -> Sent.TooLarge
                422, 429 -> Sent.Refused(http.detail ?: "HTTP ${http.status}")
                else -> Sent.Unreachable
            }
        } finally {
            _sending.value = null
        }
    }

    suspend fun withdraw(context: Context, themeId: String): Boolean {
        val (id, key) = author(context) ?: return false
        val ok = client.withdrawTheme(id, key, themeId).isSuccess
        if (ok) refreshMine(context.applicationContext)
        return ok
    }

    /** [reason] is one of the coordinator's: `stolen`, `offensive`, `broken`, `other`. */
    suspend fun report(context: Context, item: Item, reason: String): Boolean {
        val (id, key) = identity(context.applicationContext) ?: return false
        return client.reportTheme(id, key, item.id, reason).isSuccess
    }

    private const val PACKAGE_MAX = 20 * 1024 * 1024

    /** False when the coordinator did not take it (offline, or a profile it cannot prove). */
    suspend fun like(context: Context, item: Item, on: Boolean): Boolean {
        val (id, key) = identity(context.applicationContext) ?: return false
        val likes = client.likeTheme(id, key, item.id, on).getOrElse {
            Log.w(TAG, "like", it)
            return false
        }
        _liked.update { current ->
            if (current.profileId != id) current
            else current.copy(ids = if (on) current.ids + item.id else current.ids - item.id)
        }
        (_shelf.value as? Shelf.Ready)?.let { ready ->
            _shelf.value = Shelf.Ready(ready.items.map { if (it.id == item.id) it.withLikes(likes) else it }, ready.syncedAt, ready.offline)
        }
        return true
    }

    private fun Item.withLikes(n: Int) = Item(id, name, author, version, description, licence, minAppVersion, parts, accent,
        sha256, size, previews, n, installs, featured, publishedAt, updatedAt, revoked)

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
