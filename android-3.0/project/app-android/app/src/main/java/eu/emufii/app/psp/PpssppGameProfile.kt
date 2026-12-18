package eu.emufii.app.psp

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

internal object PpssppGameProfile {
    /** PPSSPP receives the ACTION_VIEW URI verbatim. Its AndroidContentURI::GetLastPart reads the
     * provider's document ID, which may differ from the filename displayed by Android. */
    fun launchName(uri: String): String? = runCatching {
        val path = URI(uri)
        if (path.rawQuery != null || path.rawFragment != null) return null
        if (path.scheme != "content") {
            return if (path.scheme == null || path.scheme == "file") path.rawPath.substringAfterLast('/') else null
        }
        val parts = path.rawPath.removePrefix("/").split('/')
        fun decode(part: String) = URLDecoder.decode(part.replace("+", "%2B"), "UTF-8")
        val tree = parts.size == 4 && parts[0] == "tree" && parts[2] == "document"
        if (!tree && !(parts.size == 2 && parts[0] == "document")) return null
        val document = decode(parts.last())
        if (document.startsWith("raw:/")) return document.substringAfterLast('/')
        val canGoUp = if (tree) {
            val root = decode(parts[1])
            if (!document.startsWith(root)) return null
            document.length > root.length
        } else ':' in document && !document.endsWith(':')
        when {
            canGoUp && '/' in document -> document.substringAfterLast('/')
            ':' !in document -> ""
            document.endsWith(':') -> document
            else -> document.substringAfterLast(':')
        }
    }.getOrNull()

    fun usesHomebrewId(fields: Map<String, String>): Boolean {
        val id = fields["DISC_ID"].orEmpty()
        return id.isEmpty() || (id.take(2) in setOf("NP", "UL", "UC") && (id.getOrNull(2) ?: ' ') in "AEHIJKUX" &&
            (fields["DISC_TOTAL"]?.toIntOrNull() ?: 0) == 0 && (fields["PSP_SYSTEM_VER"]?.firstOrNull() ?: '0') < '5')
    }

    /** Matches PPSSPP 1.20.4's Load_PSP_ELF_PBP and ParamSFOData::GenerateFakeID. */
    fun pbpProfileId(fields: Map<String, String>, launchName: String?): String? {
        if (fields.isEmpty()) return null
        if (!usesHomebrewId(fields)) return fields["DISC_ID"]?.takeIf(::validFilename)
        val bytes = launchName?.toByteArray(Charsets.UTF_8) ?: return null
        val sum = bytes.sumOf { it.toInt() } // PPSSPP's Android build uses -fsigned-char.
        val padded = if (bytes.size < 4) bytes + "HOME".toByteArray() else bytes
        val prefix = padded.copyOf(4)
        for (i in prefix.indices) {
            val c = prefix[i].toInt().toChar()
            if (c in "%() []") prefix[i] = 'X'.code.toByte()
            else if (c in 'a'..'z') prefix[i] = c.uppercaseChar().code.toByte()
        }
        val text = prefix.toString(Charsets.UTF_8)
        if (!text.toByteArray().contentEquals(prefix)) return null
        return (text + String.format(Locale.ROOT, "%05d", sum)).takeIf(::validFilename)
    }

    private fun validFilename(id: String) = id.isNotBlank() && id.length <= 64 &&
        id.none { it.code < 32 || it in "\\/:*?\"<>|" }
}
