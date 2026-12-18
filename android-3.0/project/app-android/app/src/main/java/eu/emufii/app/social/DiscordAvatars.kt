package eu.emufii.app.social

import android.content.Context
import eu.emufii.app.network.ANIMATED_AVATAR_MAX_BYTES
import eu.emufii.app.party.PartyController
import eu.emufii.app.profile.AvatarSync
import eu.emufii.discord.DiscordAvatarUrl
import eu.emufii.discord.DiscordSocial
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Discord pictures on disk, by the hash of their CDN link: a new picture is a new link, and a restart offline
 * still draws the ones already fetched. Only people a screen can show are fetched, never a whole friend list.
 */
class DiscordAvatars private constructor(context: Context) {

    private val dir = File(context.applicationContext.filesDir, "discord_avatars").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val failedAt = HashMap<String, Long>()

    /** The largest face drawn (the 56 dp seats), in Discord's power-of-two sizes. */
    private val px = if (56f * context.resources.displayMetrics.density <= 128f) 128 else 256

    private val _files = MutableStateFlow<Map<Long, File>>(emptyMap())
    val files: StateFlow<Map<Long, File>> = _files.asStateFlow()

    init {
        val wanted = combine(
            DiscordSocial.user.map { it?.id }.distinctUntilChanged(),
            DiscordSocial.invites.map { list -> list.map { it.senderId } }.distinctUntilChanged(),
            PartyController.state.map { s -> s.party?.members.orEmpty().mapNotNull { it.discordId } }.distinctUntilChanged(),
            DiscordSocial.friends,
        ) { me, senders, party, friends ->
            // Party members are known by Discord id only in the call, where the SDK's lobby lets it look them up.
            DiscordSocial.lookUp(party)
            (listOfNotNull(me) + senders + party + friends.filter { it.online }.map { it.id }).distinct()
        }
        scope.launch {
            combine(DiscordSocial.avatarUrls, wanted) { urls, ids -> urls to ids }
                .conflate()
                .collect { (urls, ids) -> pass(urls, ids) }
        }
    }

    private fun pass(urls: Map<Long, String>, ids: List<Long>) {
        for (id in ids) {
            val url = urls[id] ?: continue
            if (fileFor(url).exists()) continue
            if (fetch(url)) publish(urls)
        }
        publish(urls)
        sweep(urls.values.map { fileFor(it).name }.toSet())
    }

    private fun publish(urls: Map<Long, String>) {
        val next = urls.mapNotNull { (id, url) -> fileFor(url).takeIf { it.exists() }?.let { id to it } }.toMap()
        if (next != _files.value) _files.value = next
    }

    private fun fileFor(url: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest("$url@$px".toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)
        return File(dir, "$hash.${url.substringAfterLast('.')}")
    }

    /** A GIF over the coordinator's own animated limit is replaced by the still of the same picture. */
    private fun fetch(url: String): Boolean {
        val now = System.currentTimeMillis()
        if (failedAt[url]?.let { now - it < RETRY_MS } == true) return false
        val sources = if (url.endsWith(".gif")) listOf(url, url.removeSuffix(".gif") + ".png") else listOf(url)
        for (source in sources) {
            val bytes = runCatching { download(DiscordAvatarUrl.sized(source, px)) }.getOrNull() ?: continue
            if (!AvatarSync.isSanePicture(bytes)) continue
            val target = fileFor(url)
            val tmp = File(dir, target.name + ".tmp")
            tmp.writeBytes(bytes)
            if (tmp.renameTo(target)) return true
            tmp.delete()
        }
        failedAt[url] = now
        return false
    }

    private fun download(url: String): ByteArray {
        requireNotNull(DiscordAvatarUrl.clean(url.substringBefore('?'))) { "not a Discord picture" }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 6000
        conn.readTimeout = 10_000
        try {
            check(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
            return conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    out.write(chunk, 0, n)
                    check(out.size() <= ANIMATED_AVATAR_MAX_BYTES) { "picture too large" }
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }

    /** Pictures nobody has pointed at for a month go; one still pointed at is touched at most once a day. */
    private fun sweep(live: Set<String>) {
        val now = System.currentTimeMillis()
        dir.listFiles()?.forEach { f ->
            when {
                f.name in live -> if (now - f.lastModified() > DAY_MS) f.setLastModified(now)
                now - f.lastModified() > TTL_MS -> f.delete()
            }
        }
    }

    companion object {
        private const val RETRY_MS = 10 * 60 * 1000L
        private const val DAY_MS = 24 * 3600 * 1000L
        private const val TTL_MS = 30 * DAY_MS

        @Volatile
        private var instance: DiscordAvatars? = null

        fun get(context: Context): DiscordAvatars =
            instance ?: synchronized(this) { instance ?: DiscordAvatars(context).also { instance = it } }
    }
}
