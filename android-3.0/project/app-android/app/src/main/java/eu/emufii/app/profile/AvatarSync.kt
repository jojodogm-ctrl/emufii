package eu.emufii.app.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.edit
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.coordinatorStorageName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom

class AvatarSync private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(coordinatorStorageName("avatar_sync"), Context.MODE_PRIVATE)
    private val cacheDir = File(appContext.filesDir, coordinatorStorageName("friend_avatars")).apply { mkdirs() }

    @Volatile
    private var verified = false

    private val rejected: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private val _friendFiles = MutableStateFlow(scanCache())
    val friendFiles: StateFlow<Map<String, File>> = _friendFiles.asStateFlow()

    /** Never sent in clear: the coordinator keeps only its hash. */
    fun ownerKey(): String = prefs.getString(KEY_OWNER, null) ?: ByteArray(32)
        .also { SecureRandom().nextBytes(it) }
        .joinToString("") { "%02x".format(it) }
        .also { prefs.edit { putString(KEY_OWNER, it) } }

    /** A Discord account's key replaces this device's: the picture is sent again under the account's code. */
    fun adoptKey(key: String) {
        prefs.edit {
            putString(KEY_OWNER, key)
            remove(KEY_SENT)
        }
        verified = false
        CoordinatorClient.identityKey = key
    }

    suspend fun syncOwn(client: CoordinatorClient, profile: Profile) = withContext(Dispatchers.IO) {
        val profileSync = ProfileSync.get(appContext)
        val generation = profileSync.accountGeneration
        val key = ownerKey()
        val file = profile.avatarFile?.takeIf { it.exists() }
        val sent = prefs.getString(KEY_SENT, null)
        if (file == null) {
            if (sent != null && client.deleteAvatar(profile.id, key).isSuccess) {
                profileSync.ifCurrentAccount(generation) { prefs.edit { remove(KEY_SENT) } }
            }
            return@withContext
        }
        val gifFile = file.extension == "gif"
        val base = "${file.name}:${file.lastModified()}:${file.length()}"
        val server = profileSync.server.value
        // The GIF's right to be sent is part of what was sent: becoming Spark+ sends it again, a refusal is not retried.
        val offerGif = gifFile && profileSync.signedIn && if (server is ServerProfile.Known) server.me.spark else sent != "$base:false"
        val signature = base + if (gifFile) ":$offerGif" else ""
        if (pictureAlreadySent(sent, signature, profileSync.signedIn) && !verified) {
            // A server that lost the picture (or never stored it) must get it again.
            val missing = client.fetchAvatar(profile.id).exceptionOrNull() is eu.emufii.app.network.CoordinatorError.NotFound
            profileSync.ifCurrentAccount(generation) {
                if (!missing) verified = true
                else prefs.edit { remove(KEY_SENT) }
            }
        }
        if (pictureAlreadySent(prefs.getString(KEY_SENT, null), signature, profileSync.signedIn)) return@withContext
        val webp = withContext(Dispatchers.Default) { encode(file) } ?: return@withContext
        if (generation != profileSync.accountGeneration) return@withContext
        val gif = file.takeIf { offerGif }?.readBytes()
        var reply = client.uploadAvatar(profile.id, key, webp, gif)
        val refusedOutright = gif != null && (reply.exceptionOrNull() as? eu.emufii.app.network.CoordinatorError.Http)?.status == 403
        if (refusedOutright && generation == profileSync.accountGeneration) reply = client.uploadAvatar(profile.id, key, webp, null)
        val done = reply.getOrNull() ?: return@withContext
        profileSync.ifCurrentAccount(generation) {
            val refused = refusedOutright || done.animatedRefused
            if (refused) profileSync.noteGifRefused(generation)
            prefs.edit { putString(KEY_SENT, if (refused) "$base:false" else signature) }
        }
    }

    /** [animated]: the friends whose picture also exists as a GIF, by its own hash. That one is shown when it comes. */
    suspend fun syncFriends(client: CoordinatorClient, codes: List<String>, hashes: Map<String, String>, animated: Map<String, String> = emptyMap()) {
        withContext(Dispatchers.IO) {
            for (code in codes) {
                if (!code.matches(CODE_RE)) continue
                hashes[code]?.takeIf { it.matches(HASH_RE) }?.let { hash ->
                    fetchInto(File(cacheDir, "$code-$hash.webp")) { client.fetchAvatar(code).getOrNull() }
                }
                animated[code]?.takeIf { it.matches(HASH_RE) }?.let { hash ->
                    fetchInto(File(cacheDir, "$code-$hash.gif")) { client.fetchAnimatedAvatar(code).getOrNull() }
                }
            }
            cacheDir.listFiles()?.forEach { f ->
                val code = f.name.substringBefore('-')
                val hash = f.name.substringAfter('-').substringBefore('.')
                val current = if (f.extension == "gif") animated[code] else hashes[code]
                if (code !in codes || current != hash) f.delete()
            }
        }
        _friendFiles.value = scanCache()
    }

    private suspend fun fetchInto(target: File, fetch: suspend () -> ByteArray?) {
        if (target.exists() || target.name in rejected) return
        val bytes = fetch() ?: return
        if (!isSanePicture(bytes)) {
            rejected += target.name // refetched every poll otherwise, until the hash changes
            return
        }
        File(target.parentFile, target.nameWithoutExtension + ".tmp").apply { writeBytes(bytes) }.renameTo(target)
    }

    private val memberDir = File(appContext.filesDir, "member_avatars").apply { mkdirs() }

    private val _memberFiles = MutableStateFlow<Map<String, File>>(emptyMap())
    /** Session handle to picture, for the members of the current session. */
    val memberFiles: StateFlow<Map<String, File>> = _memberFiles.asStateFlow()

    suspend fun syncMembers(client: CoordinatorClient, code: String, members: List<eu.emufii.app.network.Member>) {
        withContext(Dispatchers.IO) {
            val files = mutableMapOf<String, File>()
            for (m in members) {
                val hash = m.avatar?.takeIf { it.matches(Regex("[0-9a-f]{8,128}")) } ?: continue
                val target = File(memberDir, "$hash.webp")
                if (!target.exists()) {
                    if (target.name in rejected) continue
                    val bytes = client.fetchMemberAvatar(code, m.id).getOrNull() ?: continue
                    if (!isSanePicture(bytes)) { rejected += target.name; continue }
                    File(memberDir, "$hash.tmp").apply { writeBytes(bytes) }.renameTo(target)
                }
                files[m.id] = target
            }
            val keep = files.values.map { it.name }.toSet()
            memberDir.listFiles()?.forEach { if (it.name !in keep && it.lastModified() < System.currentTimeMillis() - MEMBER_TTL_MS) it.delete() }
            _memberFiles.value = files
        }
    }

    private val _hostFiles = MutableStateFlow<Map<String, File>>(emptyMap())
    /** Picture hash to file, for the hosts of the open rooms. */
    val hostFiles: StateFlow<Map<String, File>> = _hostFiles.asStateFlow()

    suspend fun syncHosts(client: CoordinatorClient, sessions: List<eu.emufii.app.network.OpenSession>) {
        withContext(Dispatchers.IO) {
            val files = mutableMapOf<String, File>()
            for (s in sessions) {
                val hash = s.hostAvatar?.takeIf { it.matches(HASH_RE) } ?: continue
                val handle = s.hostHandle ?: continue
                val target = File(memberDir, "$hash.webp")
                if (!target.exists()) {
                    if (target.name in rejected) continue
                    val bytes = client.fetchMemberAvatar(s.code, handle).getOrNull() ?: continue
                    if (!isSanePicture(bytes)) { rejected += target.name; continue }
                    File(memberDir, "$hash.tmp").apply { writeBytes(bytes) }.renameTo(target)
                }
                files[hash] = target
            }
            if (files != _hostFiles.value) _hostFiles.value = files
        }
    }

    private fun scanCache(): Map<String, File> =
        cacheDir.listFiles { f -> f.extension == "webp" || f.extension == "gif" }
            ?.sortedBy { it.extension == "gif" }
            ?.associateBy { it.name.substringBefore('-') }
            ?: emptyMap()

    companion object {
        private const val KEY_OWNER = "owner_key"
        private const val KEY_SENT = "sent_signature"
        private val HASH_RE = Regex("[0-9a-f]{8,128}")
        private val CODE_RE = Regex("[0-9A-Z]{12}")
        private const val SIDE = 256
        private const val MEMBER_TTL_MS = 7L * 24 * 3600 * 1000
        private const val MAX_BYTES = 40 * 1024

        @Volatile
        private var instance: AvatarSync? = null

        fun get(context: Context): AvatarSync =
            instance ?: synchronized(this) { instance ?: AvatarSync(context).also { instance = it } }

        /** Checks bounds before decoding, against crafted files asking for a huge bitmap. */
        fun isSanePicture(bytes: ByteArray): Boolean {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            return opts.outWidth in 1..1024 && opts.outHeight in 1..1024
        }

        /** Centre square, 256 px, WebP stepped down until under 40 KB. */
        private fun encode(file: File): ByteArray? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SIDE) sample *= 2
            val source = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return null
            val side = minOf(source.width, source.height)
            val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
            val scaled = Bitmap.createScaledBitmap(square, SIDE, SIDE, true)
            var quality = 85
            while (quality >= 30) {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, out)
                if (out.size() <= MAX_BYTES) return out.toByteArray()
                quality -= 15
            }
            null
        }.getOrNull()
    }
}
