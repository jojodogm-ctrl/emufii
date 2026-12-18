package eu.emufii.app.ui.components

import java.net.URI

/** Native Coil output only; do not grant arbitrary data HTML, SVG, or scripts. */
internal fun isPhysicalMediaImageData(address: String): Boolean {
    if (address.length > 8 * 1024 * 1024) return false
    val prefix = listOf("data:image/png;base64,", "data:image/jpeg;base64,", "data:image/webp;base64,")
        .firstOrNull { address.startsWith(it) } ?: return false
    val body = address.substring(prefix.length)
    return body.isNotEmpty() && body.length % 4 == 0 && body.all {
        it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '='
    }
}

/**
 * A launch's scans handed to its page by address, served from here: written into the page's script as data URLs, a
 * game's scans were megabytes the main thread copied into Chromium, 50 ms and more, as the player scrolled on.
 */
internal object LaunchArt {
    const val PREFIX = "https://emufii-launch.local/launch-art/"
    private val kept = LinkedHashMap<String, Pair<String, ByteArray>>(16, 0.75f, true)
    private var bytes = 0L

    /** [value]'s address, kept here, when it is a data image; [value] itself otherwise. */
    fun address(value: String): String {
        val mime = IMAGE_TYPES.firstOrNull { value.startsWith("data:$it;base64,") } ?: return value
        val id = "${value.length}-${Integer.toHexString(value.hashCode())}"
        if (synchronized(kept) { kept[id] } != null) return PREFIX + id
        val data = runCatching { java.util.Base64.getDecoder().decode(value.substring(value.indexOf(',') + 1)) }.getOrNull() ?: return value
        synchronized(kept) {
            if (kept.put(id, mime to data) == null) bytes += data.size
            val oldest = kept.entries.iterator()
            while (bytes > MAX_BYTES && kept.size > 1 && oldest.hasNext()) {
                bytes -= oldest.next().value.second.size
                oldest.remove()
            }
        }
        return PREFIX + id
    }

    /** The type and bytes behind [address], null for any other address or one already let go. */
    fun served(address: String): Pair<String, ByteArray>? =
        if (!address.startsWith(PREFIX)) null else synchronized(kept) { kept[address.removePrefix(PREFIX)] }

    fun availableFor(payload: String): Boolean = ADDRESS.findAll(payload).all { served(it.value) != null }

    private val ADDRESS = Regex("${Regex.escape(PREFIX)}[0-9]+-[0-9a-f]+")
    private val IMAGE_TYPES = listOf("image/png", "image/jpeg", "image/webp")
    private const val MAX_BYTES = 32L * 1024 * 1024
}

internal fun physicalAssetPath(address: String): String? {
    val url = runCatching { URI(address) }.getOrNull() ?: return null
    if (url.scheme != "https" || url.rawAuthority != "emufii-launch.local") return null
    val path = url.path?.removePrefix("/") ?: return null
    if (!path.startsWith("physical-media/") || path.split('/').any { it == "." || it == ".." || '\\' in it }) return null
    return path
}
