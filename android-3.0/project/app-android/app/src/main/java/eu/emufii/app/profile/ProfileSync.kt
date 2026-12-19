package eu.emufii.app.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.core.content.edit
import eu.emufii.app.network.ANIMATED_BANNER_MAX_BYTES
import eu.emufii.app.network.BANNER_MAX_BYTES
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.network.SparkProfile
import eu.emufii.app.network.parseSparkProfile
import eu.emufii.app.network.coordinatorStorageName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

sealed interface ServerProfile {
    data object Unknown : ServerProfile

    /** A coordinator without `/profile/me`: the banner stays on the device, Spark+ and frames are not offered. */
    data object Unsupported : ServerProfile

    data class Known(val me: SparkProfile) : ServerProfile
}

val ServerProfile.spark: Boolean get() = (this as? ServerProfile.Known)?.me?.spark == true

/** Only a coordinator that answered says no: an unknown one keeps the GIF, as before Spark+. */
val ServerProfile.refusesGifs: Boolean get() = this is ServerProfile.Known && !me.spark

internal fun ServerProfile.forDiscordAccount(signedIn: Boolean): ServerProfile =
    if (signedIn || this !is ServerProfile.Known) this
    else ServerProfile.Known(me.copy(account = false, spark = false, relink = false, bannerAnimated = null, frame = null))

internal fun pictureAlreadySent(stored: String?, signature: String, signedIn: Boolean): Boolean =
    stored == signature || (!signedIn && signature.endsWith(":false") && stored == signature.removeSuffix(":false") + ":true")

class ProfileSync private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(coordinatorStorageName("profile_sync"), Context.MODE_PRIVATE)
    private val bannerDir = File(appContext.filesDir, coordinatorStorageName("friend_banners")).apply { mkdirs() }
    private val fetching = Mutex()
    private val profileRequests = Mutex()
    private val uploading = Mutex()
    private val rejected: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private val account = DiscordAccount.get(appContext)
    internal val signedIn get() = account.choice.value == DiscordAccount.Choice.DISCORD
    @Volatile internal var accountGeneration = 0L
        private set

    @Synchronized internal fun ifCurrentAccount(generation: Long, apply: () -> Unit) {
        if (generation == accountGeneration) apply()
    }

    private val _server = MutableStateFlow(restore().forDiscordAccount(signedIn))
    val server: StateFlow<ServerProfile> = _server.asStateFlow()

    private val _friendFrames = MutableStateFlow<Map<String, String>>(emptyMap())
    val friendFrames: StateFlow<Map<String, String>> = _friendFrames.asStateFlow()

    private val _friendBanners = MutableStateFlow<Map<String, String>>(emptyMap())
    val friendBanners: StateFlow<Map<String, String>> = _friendBanners.asStateFlow()

    private val _friendAnimatedBanners = MutableStateFlow<Map<String, String>>(emptyMap())
    val friendAnimatedBanners: StateFlow<Map<String, String>> = _friendAnimatedBanners.asStateFlow()

    @Volatile
    private var askedAt = 0L

    @Volatile
    private var askedFor: String? = null

    private fun restore(): ServerProfile = prefs.getString(KEY_STATE, null)
        ?.let { runCatching {
            val saved = JSONObject(it)
            ServerProfile.Known(parseSparkProfile(saved).copy(checkAfter = saved.optLong("spark_check_after")))
        }.getOrNull() }
        ?: ServerProfile.Unknown

    @Synchronized
    private fun publish(reply: ServerProfile, generation: Long) {
        if (generation != accountGeneration) return
        val state = reply.forDiscordAccount(signedIn)
        _server.value = state
        prefs.edit {
            if (state is ServerProfile.Known) putString(KEY_STATE, JSONObject().apply {
                put("account", state.me.account)
                put("spark", state.me.spark)
                put("spark_check_after", state.me.checkAfter)
                put("relink", state.me.relink)
                put("banner", state.me.banner ?: JSONObject.NULL)
                put("banner_animated", state.me.bannerAnimated ?: JSONObject.NULL)
                put("frame", state.me.frame ?: JSONObject.NULL)
            }.toString())
            else remove(KEY_STATE)
        }
    }

    /** At most every few minutes unless [force]: the coordinator asks Discord again only when its verdict is stale. */
    suspend fun refresh(client: CoordinatorClient, profile: Profile, force: Boolean = false): ServerProfile {
        val generation = accountGeneration
        val now = SystemClock.elapsedRealtime()
        if (!force && askedFor == profile.id && now - askedAt < REFRESH_MS) return _server.value
        askedAt = now
        askedFor = profile.id
        val key = AvatarSync.get(appContext).ownerKey()
        profileRequests.withLock {
            if (generation == accountGeneration) client.profileMe(profile.id, key)
                .onSuccess { publish(ServerProfile.Known(it), generation) }
                .onFailure { if (it is CoordinatorError.NotFound) publish(ServerProfile.Unsupported, generation) }
        }
        return _server.value
    }

    suspend fun checkSpark(client: CoordinatorClient, profile: Profile): Result<SparkProfile> {
        val generation = accountGeneration
        val key = AvatarSync.get(appContext).ownerKey()
        return profileRequests.withLock {
            val current = (_server.value as? ServerProfile.Known)?.me
            if (generation != accountGeneration || !signedIn || current?.account != true) {
                return@withLock Result.failure(IllegalStateException("Discord account changed"))
            }
            client.profileMe(profile.id, key, checkSpark = true)
                .onSuccess { publish(ServerProfile.Known(it), generation) }
                .onFailure { error ->
                    val latest = (_server.value as? ServerProfile.Known)?.me ?: return@onFailure
                    val updated = when {
                        error is CoordinatorError.RetryLater ->
                            latest.copy(checkAfter = System.currentTimeMillis() + error.seconds * 1000L)
                        error is CoordinatorError.Http && error.detail == "spark_relink" ->
                            latest.copy(relink = true, spark = false, frame = null, bannerAnimated = null)
                        else -> return@onFailure
                    }
                    publish(ServerProfile.Known(updated), generation)
                }
        }
    }

    /** Sent again when the file, the account or the right to animate it changes; deleted only if this device sent it. */
    suspend fun syncOwnBanner(client: CoordinatorClient, profile: Profile): Unit = uploading.withLock { sendBanner(client, profile) }

    private suspend fun sendBanner(client: CoordinatorClient, profile: Profile) = withContext(Dispatchers.IO) {
        val generation = accountGeneration
        val known = _server.value as? ServerProfile.Known ?: return@withContext
        val key = AvatarSync.get(appContext).ownerKey()
        val file = profile.bannerFile?.takeIf { it.exists() }
        val sent = prefs.getString(KEY_SENT, null)
        if (file == null) {
            if (sent == null) return@withContext
            if (known.me.banner == null || client.deleteBanner(profile.id, key).isSuccess) {
                ifCurrentAccount(generation) {
                    prefs.edit { remove(KEY_SENT) }
                    publish(ServerProfile.Known(known.me.copy(banner = null, bannerAnimated = null)), generation)
                }
            }
            return@withContext
        }
        val gif = isGifFile(file)
        val offerGif = known.me.spark && gif && file.length() <= ANIMATED_BANNER_MAX_BYTES
        val signature = "${profile.id}|${file.length()}:${file.lastModified()}:$offerGif"
        // A server that lost the banner, or a device that removed it, gets it again.
        if (pictureAlreadySent(sent, signature, signedIn) && known.me.banner != null) return@withContext
        val still = withContext(Dispatchers.Default) { encodeBanner(file) } ?: return@withContext
        if (generation != accountGeneration) return@withContext
        val animated = if (offerGif) file.readBytes() else null
        var reply = client.uploadBanner(profile.id, key, still, animated)
        val refusedOutright = animated != null && (reply.exceptionOrNull() as? CoordinatorError.Http)?.status == 403
        if (refusedOutright && generation == accountGeneration) reply = client.uploadBanner(profile.id, key, still, null)
        val done = reply.getOrNull() ?: return@withContext
        ifCurrentAccount(generation) {
            val gifRefused = refusedOutright || done.animatedRefused
            prefs.edit { putString(KEY_SENT, if (gifRefused) signature.replaceAfterLast(':', "false") else signature) }
            val current = (_server.value as? ServerProfile.Known)?.me ?: known.me
            publish(ServerProfile.Known(current.copy(
                banner = done.hash,
                bannerAnimated = done.animated,
                spark = current.spark && !gifRefused,
            )), generation)
        }
    }

    /** The answer is published at once: the rail and the lists show the frame without waiting for the next poll. */
    suspend fun setFrame(client: CoordinatorClient, profile: Profile, frame: String?): Result<String?> {
        val generation = accountGeneration
        if (frame != null && !signedIn) return Result.failure(IllegalStateException("Sign in with Discord to use a frame"))
        val result = client.setFrame(profile.id, AvatarSync.get(appContext).ownerKey(), frame)
        val known = _server.value as? ServerProfile.Known
        result.onSuccess { chosen ->
            if (known != null) publish(ServerProfile.Known(known.me.copy(frame = chosen)), generation)
        }.onFailure { error ->
            if (known != null && (error as? CoordinatorError.Http)?.status == 403) publish(ServerProfile.Known(known.me.copy(spark = false, frame = null)), generation)
        }
        return result
    }

    /** From each `/friends` poll: no file is fetched here, a banner is fetched when someone's plate opens. */
    fun noteFriends(codes: List<String>, banners: Map<String, String>, animated: Map<String, String>, frames: Map<String, String>) {
        val wanted = codes.toSet()
        _friendFrames.value = frames.filterKeys { it in wanted }
        _friendBanners.value = banners.filterKeys { it in wanted }
        _friendAnimatedBanners.value = animated.filterKeys { it in wanted }
        bannerDir.listFiles()?.forEach { f ->
            val code = f.name.substringBefore('-')
            val hash = f.name.substringAfter('-').substringBefore('.')
            val current = if (f.extension == "gif") animated[code] else banners[code]
            if (code !in wanted || current != hash) f.delete()
        }
    }

    fun cachedFriendBanner(code: String, animated: Boolean): File? {
        val hash = (if (animated) _friendAnimatedBanners.value else _friendBanners.value)[code] ?: return null
        return File(bannerDir, "$code-$hash.${if (animated) "gif" else "webp"}").takeIf { it.exists() }
    }

    /** Fetched once per hash, one at a time: opening ten plates in a row asks for ten files, never more. */
    suspend fun friendBanner(client: CoordinatorClient, code: String, animated: Boolean): File? = withContext(Dispatchers.IO) {
        val hash = (if (animated) _friendAnimatedBanners.value else _friendBanners.value)[code] ?: return@withContext null
        val target = File(bannerDir, "$code-$hash.${if (animated) "gif" else "webp"}")
        fetching.withLock {
            if (target.exists()) return@withLock target
            if (target.name in rejected) return@withLock null
            val bytes = (if (animated) client.fetchAnimatedBanner(code) else client.fetchBanner(code)).getOrNull() ?: return@withLock null
            if (!isSaneBanner(bytes, animated)) {
                rejected += target.name
                return@withLock null
            }
            File(bannerDir, "${target.nameWithoutExtension}.tmp").apply { writeBytes(bytes) }.renameTo(target)
            target.takeIf { it.exists() }
        }
    }

    /** The coordinator kept a still and dropped the GIF: its verdict is newer than the one held here. */
    @Synchronized fun noteGifRefused(generation: Long) {
        val known = _server.value as? ServerProfile.Known ?: return
        if (known.me.spark) publish(ServerProfile.Known(known.me.copy(spark = false)), generation)
    }

    @Synchronized fun clearDiscordAccount() {
        publish(_server.value, ++accountGeneration)
        askedFor = null
    }

    @Synchronized fun adoptKey(key: String) {
        AvatarSync.get(appContext).adoptKey(key)
        forgetSent()
    }

    /** A new friend code no longer owns what the old one sent. */
    @Synchronized fun forgetSent() {
        prefs.edit { remove(KEY_SENT) }
        publish(ServerProfile.Unknown, ++accountGeneration)
        askedFor = null
    }

    companion object {
        private const val KEY_STATE = "state"
        private const val KEY_SENT = "banner_sent"
        private const val REFRESH_MS = 5 * 60 * 1000L

        @Volatile
        private var instance: ProfileSync? = null

        fun get(context: Context): ProfileSync =
            instance ?: synchronized(this) { instance ?: ProfileSync(context).also { instance = it } }

        fun isGif(bytes: ByteArray): Boolean =
            bytes.size >= 6 && String(bytes, 0, 6, Charsets.US_ASCII).let { it == "GIF87a" || it == "GIF89a" }

        /** Kept and played here, but over what the coordinator takes: everyone else gets its first frame. */
        fun tooHeavyForOthers(file: File?): Boolean = file != null && file.length() > ANIMATED_BANNER_MAX_BYTES && isGifFile(file)

        fun isGifFile(file: File): Boolean = runCatching {
            file.inputStream().use { input -> ByteArray(6).let { head -> input.read(head) == 6 && isGif(head) } }
        }.getOrDefault(false)

        private fun isSaneBanner(bytes: ByteArray, animated: Boolean): Boolean {
            if (animated && !isGif(bytes)) return false
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            return opts.outWidth in 1..BannerFit.MAX_SOURCE && opts.outHeight in 1..BannerFit.MAX_SOURCE
        }

        /** The first frame of a GIF, cropped to the banner's shape: what non-Spark+ viewers and older apps get. */
        fun encodeBanner(file: File): ByteArray? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = BannerFit.sample(bounds.outWidth, bounds.outHeight)
            val source = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val crop = BannerFit.crop(source.width, source.height)
            val cut = Bitmap.createBitmap(source, crop.left, crop.top, crop.width, crop.height)
            var (w, h) = BannerFit.target(cut.width, cut.height)
            repeat(BannerFit.SHRINKS + 1) {
                val scaled = Bitmap.createScaledBitmap(cut, w, h, true)
                for (quality in BannerFit.QUALITIES) {
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, out)
                    if (out.size() <= BANNER_MAX_BYTES) return out.toByteArray()
                }
                w = (w * BannerFit.SHRINK).toInt().coerceAtLeast(1)
                h = (h * BannerFit.SHRINK).toInt().coerceAtLeast(1)
            }
            null
        }.getOrNull()
    }
}

data class CropBox(val left: Int, val top: Int, val width: Int, val height: Int)

/** The banner's shape is the profile popup's: three wide for one high. */
object BannerFit {
    const val WIDTH = 960
    const val HEIGHT = 320
    const val MAX_SOURCE = 4096
    val QUALITIES = listOf(85, 75, 65, 55, 45, 35)
    const val SHRINKS = 2
    const val SHRINK = 0.75f

    /** The largest power of two that still leaves the centre crop at least the banner's size. */
    fun sample(width: Int, height: Int): Int {
        val crop = crop(width, height)
        var sample = 1
        while (crop.width / (sample * 2) >= WIDTH && crop.height / (sample * 2) >= HEIGHT) sample *= 2
        return sample
    }

    fun crop(width: Int, height: Int): CropBox {
        if (width <= 0 || height <= 0) return CropBox(0, 0, 0, 0)
        return if (width.toLong() * HEIGHT > height.toLong() * WIDTH) {
            val w = (height.toLong() * WIDTH / HEIGHT).toInt().coerceIn(1, width)
            CropBox((width - w) / 2, 0, w, height)
        } else {
            val h = (width.toLong() * HEIGHT / WIDTH).toInt().coerceIn(1, height)
            CropBox(0, (height - h) / 2, width, h)
        }
    }

    /** Never upscaled: a small picture is sent at its own size. */
    fun target(width: Int, height: Int): Pair<Int, Int> {
        if (width <= WIDTH) return width.coerceAtLeast(1) to height.coerceAtLeast(1)
        val scale = WIDTH / width.toFloat()
        return WIDTH to (height * scale).toInt().coerceAtLeast(1)
    }
}
