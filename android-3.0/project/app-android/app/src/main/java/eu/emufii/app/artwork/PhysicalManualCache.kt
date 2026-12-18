package eu.emufii.app.artwork

import eu.emufii.app.appCatalogue
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest

internal const val MAX_MANUAL_BYTES = 64L * 1024 * 1024
internal const val MAX_MANUAL_CACHE_BYTES = 192L * 1024 * 1024
internal const val MANUAL_ORIGIN = "https://appassets.androidplatform.net"

internal class ManualTooLarge : Exception()
internal class InvalidManualPdf : Exception()

private val MANUAL_HOSTS = setOf("psxdatacenter.com", "www.psxdatacenter.com", "www.videogamemanual.com", "videogamemanual.com",
    "archive.org", "www.archive.org")

// archive.org answers from whichever storage node holds the item: ia600601.us.archive.org and its siblings.
private val ARCHIVE_NODE = Regex("ia\\d{3,6}\\.us\\.archive\\.org")

/** Apply to the initial source and every redirect, matching the desktop download boundary. */
internal fun physicalManualDownloadUrl(address: String): Boolean = runCatching {
    if (appCatalogue.release) return@runCatching false
    val uri = URI(address)
    val host = uri.host?.lowercase()
    uri.scheme == "https" && (host in MANUAL_HOSTS || host != null && ARCHIVE_NODE.matches(host)) && uri.rawUserInfo == null &&
        uri.port in setOf(-1, 443) && uri.rawFragment == null
}.getOrDefault(false)

internal fun manualCacheKey(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
    .joinToString("") { "%02x".format(it) }

internal fun manualUrlKey(address: String): String? {
    val url = runCatching { URI(address) }.getOrNull() ?: return null
    if (url.scheme != "https" || url.rawAuthority != "appassets.androidplatform.net" || url.rawQuery != null || url.rawFragment != null) return null
    return Regex("/physical-media/manual/([a-f0-9]{64})\\.pdf").matchEntire(url.rawPath ?: "")?.groupValues?.get(1)
}

internal fun copyValidatedManual(input: InputStream, output: OutputStream, limit: Long = MAX_MANUAL_BYTES, checkCancelled: () -> Unit = {}): Long {
    val buffer = ByteArray(32 * 1024)
    val signature = ByteArray(5)
    var count = 0L
    while (true) {
        checkCancelled()
        val read = input.read(buffer)
        if (read < 0) break
        if (read == 0) continue
        if (count + read > limit) throw ManualTooLarge()
        if (count < 5) {
            val take = minOf(read, (5 - count).toInt())
            buffer.copyInto(signature, count.toInt(), 0, take)
            if (count + take == 5L && !signature.contentEquals("%PDF-".toByteArray())) throw InvalidManualPdf()
        }
        output.write(buffer, 0, read)
        count += read
    }
    if (count < 5 || !signature.contentEquals("%PDF-".toByteArray())) throw InvalidManualPdf()
    return count
}

internal fun validCachedManual(file: File): Boolean = file.isFile && file.length() in 5..MAX_MANUAL_BYTES && runCatching {
    file.inputStream().use { input ->
        val head = ByteArray(5)
        var offset = 0
        while (offset < head.size) {
            val size = input.read(head, offset, head.size - offset)
            if (size <= 0) return@use false
            offset += size
        }
        head.contentEquals("%PDF-".toByteArray())
    }
}.getOrDefault(false)

/** Owned cache files only. Reserving one PDF before transfer bounds temporary files too. */
internal fun trimManualCache(directory: File, maximum: Long, preserve: Set<String> = emptySet()) {
    val files = directory.listFiles()?.filter { it.name.matches(Regex("[a-f0-9]{64}\\.pdf")) }.orEmpty()
    var total = files.sumOf(File::length)
    for (file in files.sortedBy(File::lastModified)) {
        if (total <= maximum) break
        if (file.name in preserve) continue
        val size = file.length()
        if (file.delete()) total -= size
    }
    check(total <= maximum) { "Manual cache is full" }
}
