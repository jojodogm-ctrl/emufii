package eu.emufii.app.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.edit
import eu.emufii.app.network.coordinatorStorageName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.math.abs

data class Profile(
    val id: String,
    val name: String,
    val avatarFile: File? = null,
    /** The bytes as picked; the coordinator gets a still WebP of it, and the GIF itself only from a Spark+ player. */
    val bannerFile: File? = null
) {
    val isNamed: Boolean get() = name.isNotBlank() && name != DEFAULT_NAME

    val friendCode: String get() = FriendCode.format(id)

    companion object {
        const val DEFAULT_NAME = "Joueur"
        const val MAX_NAME_LENGTH = 20

        /** Azahar's netplay form rejects shorter nicknames (validator in its DEX). */
        const val MIN_NAME_LENGTH = 4
    }
}

class ProfileStore(context: Context) {

    private val prefs = context.getSharedPreferences("emufii_profile", Context.MODE_PRIVATE)
    private val identityPrefs = context.getSharedPreferences(coordinatorStorageName("emufii_profile"), Context.MODE_PRIVATE)
    private val avatarTarget = File(context.filesDir, "avatar.png")
    private val animatedTarget = File(context.filesDir, "avatar.gif")
    private val bannerTarget = File(context.filesDir, "banner")
    private val appContext = context.applicationContext

    private val _profile = MutableStateFlow(load())
    val profile: StateFlow<Profile> = _profile.asStateFlow()

    private fun load(): Profile {
        val stored = identityPrefs.getString(KEY_ID, null)
        val id = stored?.takeIf { FriendCode.isValid(it) }
            ?: FriendCode.generate().also { identityPrefs.edit { putString(KEY_ID, it) } }
        return Profile(
            id = id,
            name = prefs.getString(KEY_NAME, Profile.DEFAULT_NAME) ?: Profile.DEFAULT_NAME,
            avatarFile = shownAvatar(),
            bannerFile = bannerTarget.takeIf { it.exists() }
        )
    }

    /** The GIF when there is one: everything that draws the picture animates it, the upload sends both. */
    private fun shownAvatar(): File? = animatedTarget.takeIf { it.exists() } ?: avatarTarget.takeIf { it.exists() }

    /** A Discord account's friend code replaces this device's. */
    fun adoptId(id: String) {
        if (!FriendCode.isValid(id)) return
        identityPrefs.edit { putString(KEY_ID, id) }
        _profile.value = _profile.value.copy(id = id)
    }

    fun setName(name: String) {
        val trimmed = name.trim()
        val usable = if (trimmed.length < Profile.MIN_NAME_LENGTH) "" else trimmed
        val clean = usable.take(Profile.MAX_NAME_LENGTH).ifBlank { Profile.DEFAULT_NAME }
        prefs.edit { putString(KEY_NAME, clean) }
        _profile.value = _profile.value.copy(name = clean)
    }

    /** Copied and downscaled: the SAF grant is not persisted, and phone photos are huge. A GIF stays animated. */
    fun setAvatar(source: Uri, stillOnly: Boolean = false): Result<Unit> = runCatching {
        val gif = appContext.contentResolver.openInputStream(source).use { readGif(requireNotNull(it) { "image illisible" }) }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        appContext.contentResolver.openInputStream(source).use {
            BitmapFactory.decodeStream(requireNotNull(it) { "image illisible" }, null, bounds)
        }

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= AVATAR_PX &&
            bounds.outHeight / (sample * 2) >= AVATAR_PX
        ) {
            sample *= 2
        }

        val decoded = appContext.contentResolver.openInputStream(source).use {
            BitmapFactory.decodeStream(
                requireNotNull(it) { "image illisible" },
                null,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } ?: error("format d'image non reconnu")

        avatarTarget.outputStream().use { out ->
            decoded.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        decoded.recycle()
        keepAnimated(gif.takeUnless { stillOnly })
    }

    /** Six bytes read: whether the player picked a GIF, before anything is copied. */
    fun pickedGif(source: Uri): Boolean = runCatching {
        appContext.contentResolver.openInputStream(source).use { isGif(requireNotNull(it).readUpTo(6)) }
    }.getOrDefault(false)

    /** -1 when the provider does not say. */
    fun pickedSize(source: Uri): Long = runCatching {
        appContext.contentResolver.openAssetFileDescriptor(source, "r").use { requireNotNull(it).length }
    }.getOrDefault(-1L)

    /** A picture already in memory, Discord's: a GIF is kept as it is, the still is its first frame. */
    fun setAvatar(bytes: ByteArray): Result<Unit> = runCatching {
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("format d'image non reconnu")
        avatarTarget.outputStream().use { out -> decoded.compress(Bitmap.CompressFormat.PNG, 100, out) }
        decoded.recycle()
        keepAnimated(bytes.takeIf { isGif(it) && it.size <= ANIMATED_MAX_BYTES })
    }

    private fun keepAnimated(gif: ByteArray?) {
        if (gif != null) animatedTarget.writeBytes(gif) else animatedTarget.delete()
        // New File instance so Compose sees a change at the same path.
        _profile.value = _profile.value.copy(avatarFile = shownAvatar()?.let { File(it.path) })
    }

    /** The whole file if it is a GIF the coordinator takes (1 MB at most), else null. */
    private fun readGif(input: java.io.InputStream): ByteArray? {
        val head = input.readUpTo(6)
        if (!isGif(head)) return null
        val rest = input.readUpTo(ANIMATED_MAX_BYTES + 1 - head.size)
        return (head + rest).takeIf { it.size <= ANIMATED_MAX_BYTES }
    }

    private fun java.io.InputStream.readUpTo(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (out.size() < limit) {
            val n = read(chunk, 0, minOf(chunk.size, limit - out.size()))
            if (n < 0) break
            out.write(chunk, 0, n)
        }
        return out.toByteArray()
    }

    private fun isGif(bytes: ByteArray) = bytes.size >= 6 && String(bytes, 0, 6, Charsets.US_ASCII).let { it == "GIF87a" || it == "GIF89a" }

    /** The bytes as picked: ImageDecoder reads the format from them, and a GIF or an animated WebP keeps its frames. */
    fun setBanner(source: Uri, stillOnly: Boolean = false): Result<Unit> = runCatching {
        val picked = appContext.contentResolver.openInputStream(source).use { requireNotNull(it) { "image illisible" }.readUpTo(BANNER_MAX_BYTES + 1) }
        require(picked.size <= BANNER_MAX_BYTES) { "image trop lourde (16 Mo au plus)" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(picked, 0, picked.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "format d'image non reconnu" }
        val bytes = if (stillOnly && isGif(picked)) firstFrame(picked) else picked
        val staged = File(bannerTarget.path + ".tmp")
        staged.writeBytes(bytes)
        if (!staged.renameTo(bannerTarget)) {
            staged.delete()
            error("écriture impossible")
        }
        _profile.value = _profile.value.copy(bannerFile = File(bannerTarget.path))
    }

    /** BitmapFactory decodes a GIF's first frame only. */
    private fun firstFrame(gif: ByteArray): ByteArray {
        val frame = BitmapFactory.decodeByteArray(gif, 0, gif.size) ?: error("format d'image non reconnu")
        val out = java.io.ByteArrayOutputStream()
        frame.compress(Bitmap.CompressFormat.PNG, 100, out)
        frame.recycle()
        return out.toByteArray()
    }

    fun clearBanner() {
        bannerTarget.delete()
        _profile.value = _profile.value.copy(bannerFile = null)
    }

    fun clearAvatar() {
        avatarTarget.delete()
        animatedTarget.delete()
        _profile.value = _profile.value.copy(avatarFile = null)
    }

    fun reset() {
        bannerTarget.delete()
        avatarTarget.delete()
        animatedTarget.delete()
        prefs.edit { clear() }
        _profile.value = load()
    }

    private companion object {
        const val KEY_ID = "id"
        const val KEY_NAME = "name"

        /** Generous for the largest place an avatar is drawn (104dp on a dense screen). */
        const val AVATAR_PX = 512

        const val ANIMATED_MAX_BYTES = eu.emufii.app.network.ANIMATED_AVATAR_MAX_BYTES

        const val BANNER_MAX_BYTES = 16 * 1024 * 1024
    }
}

fun initialsFor(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> (words[0].take(1) + words[1].take(1)).uppercase()
    }
}

fun avatarPaletteFor(name: String, paletteSize: Int): Int =
    if (paletteSize <= 0) 0 else abs(name.hashCode()) % paletteSize
