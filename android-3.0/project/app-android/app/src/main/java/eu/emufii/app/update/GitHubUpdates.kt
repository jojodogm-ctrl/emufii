package eu.emufii.app.update

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal class GitHubAccessRequired : IOException()

internal class GitHubUpdates(
    private val channel: AndroidUpdateChannel,
    private val token: () -> String?,
    private val open: (URI) -> HttpsURLConnection = { it.toURL().openConnection() as HttpsURLConnection }
) {
    private var cached: String? = null
    private var etag: String? = null
    private var retryAt = 0L

    fun findRelease(installed: ApkIdentity, language: String): AndroidRelease? {
        val deadline = System.nanoTime() + 15_000_000_000L
        val text = get(channel.feed) {
            when (responseCode) {
                304 -> cached ?: throw IOException("Missing release cache")
                404 -> if (channel == AndroidUpdateChannel.Release) return@get null else throw GitHubAccessRequired()
                200 -> readBytes(MAX_RELEASE_BYTES, deadline).toString(Charsets.UTF_8).also {
                    cached = it
                    etag = getHeaderField("ETag")
                }
                else -> throw IOException("GitHub release request failed: $responseCode")
            }
        } ?: return null
        val release = channel.latest(text) ?: return null
        val manifest = release.manifest()
        val uri = manifest?.uri ?: release.repositoryManifest() ?: return null
        val limit = manifest?.size ?: MAX_MANIFEST_BYTES
        if (limit > MAX_MANIFEST_BYTES) throw InvalidUpdate()
        val bytes = get(uri) {
            if (manifest == null && responseCode == 404) return@get null
            if (responseCode != 200) throw IOException("Manifest request failed: $responseCode")
            readBytes(limit, deadline)
        } ?: return null
        if (manifest != null && bytes.size.toLong() != manifest.size) throw InvalidUpdate()
        if (manifest?.sha256 != null && MessageDigest.getInstance("SHA-256").digest(bytes).hex() != manifest.sha256) {
            throw InvalidUpdate()
        }
        return release.offer(JSONObject(bytes.toString(Charsets.UTF_8)), installed, language)
    }

    suspend fun download(release: AndroidRelease, apk: File, onProgress: (Long, Long) -> Unit) {
        val jobContext = currentCoroutineContext()
        val deadline = System.nanoTime() + 600_000_000_000L
        val digest = get(release.apkUri) {
            if (responseCode != 200) throw IOException("APK request failed: $responseCode")
            if (contentLengthLong >= 0 && contentLengthLong != release.size) throw InvalidUpdate()
            inputStream.use { input ->
                apk.outputStream().use { output ->
                    copyUpdateBody(input, output, release.size, MAX_APK_BYTES, onProgress) {
                        jobContext.ensureActive()
                        if (System.nanoTime() >= deadline) throw IOException("APK download timed out")
                    }.hex()
                }
            }
        }
        if (digest != release.sha256) throw InvalidUpdate()
    }

    private fun HttpsURLConnection.readBytes(limit: Long, deadline: Long): ByteArray = inputStream.use { input ->
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            if (System.nanoTime() >= deadline) throw IOException("GitHub release request timed out")
            val count = input.read(buffer)
            if (count < 0) break
            if (bytes.size() + count > limit) throw IOException("GitHub response exceeds its size limit")
            bytes.write(buffer, 0, count)
        }
        bytes.toByteArray()
    }

    private fun <T> get(uri: URI, block: HttpsURLConnection.() -> T): T {
        val feed = uri == channel.feed
        val assetPrefix = "${channel.releases}/assets/"
        val repositoryFile = channel == AndroidUpdateChannel.Release &&
            uri.toString().startsWith("$PUBLIC_RELEASE_FILES/") && uri.path.endsWith("/${channel.manifest}")
        if (!feed && !repositoryFile && (!uri.toString().startsWith(assetPrefix) ||
                uri.toString().removePrefix(assetPrefix).toLongOrNull() == null)
        ) throw InvalidUpdate()
        val key = if (channel == AndroidUpdateChannel.Preview) {
            token()?.takeUnless(String::isBlank) ?: throw GitHubAccessRequired()
        } else null
        if (System.currentTimeMillis() < retryAt) throw IOException("GitHub rate limit")
        var target = uri
        repeat(4) { hop ->
            val connection = open(target)
            try {
                connection.apply {
                    connectTimeout = 5_000
                    readTimeout = if (feed) 5_000 else 30_000
                    instanceFollowRedirects = false
                    useCaches = false
                    setRequestProperty("Accept-Encoding", "identity")
                    setRequestProperty("User-Agent", "Emufii-Android")
                    setRequestProperty("Accept", if (feed) "application/vnd.github+json" else "application/octet-stream")
                    if (hop == 0 && key != null) setRequestProperty("Authorization", "Bearer $key")
                    if (feed) etag?.let { setRequestProperty("If-None-Match", it) }
                }
                val status = connection.responseCode
                if (hop == 0 && (status == 403 || status == 429)) {
                    val delay = connection.getHeaderField("Retry-After")?.toLongOrNull()
                    val exhausted = connection.getHeaderField("X-RateLimit-Remaining") == "0"
                    if (status == 429 || delay != null || exhausted) {
                        val reset = connection.getHeaderField("X-RateLimit-Reset")?.toLongOrNull()
                        val now = System.currentTimeMillis()
                        retryAt = if (delay == null && exhausted && reset != null) reset * 1000
                            else now + (delay ?: 60).coerceIn(1, 86_400) * 1000
                        throw IOException("GitHub rate limit")
                    }
                }
                if (hop == 0 && key != null && (status == 401 || status == 403 || feed && status == 404)) {
                    throw GitHubAccessRequired()
                }
                if (feed || repositoryFile || status !in REDIRECTS) return connection.block()
                val location = connection.getHeaderField("Location") ?: throw InvalidUpdate()
                target = runCatching { target.resolve(location) }.getOrNull()?.takeIf {
                    it.scheme == "https" && it.rawAuthority in ASSET_HOSTS && it.rawFragment == null
                } ?: throw InvalidUpdate()
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many GitHub asset redirects")
    }

    companion object {
        private const val MAX_RELEASE_BYTES = 1024L * 1024
        private const val MAX_MANIFEST_BYTES = 64L * 1024
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private val ASSET_HOSTS = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")
    }
}

internal fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
