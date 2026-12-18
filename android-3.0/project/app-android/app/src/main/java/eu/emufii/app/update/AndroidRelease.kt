package eu.emufii.app.update

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale

internal const val PUBLIC_RELEASE_FILES = "https://raw.githubusercontent.com/jojodogm-ctrl/emufii/main/releases"
internal const val MAX_APK_BYTES = 512L * 1024 * 1024

internal enum class AndroidUpdateChannel(val packageName: String, repository: String) {
    Release("eu.emufii.app", "emufii"),
    Preview("eu.emufii.app.preview", "emufiiprivate");

    val releases = "https://api.github.com/repos/jojodogm-ctrl/$repository/releases"
    val manifest = "emufii-android-${name.lowercase(Locale.ROOT)}.json"
    val feed: URI get() = URI(if (this == Release) "$releases/latest" else "$releases?per_page=10")

    fun latest(text: String): GitHubRelease? {
        val release = if (this == Release) {
            JSONObject(text).takeIf { it.opt("prerelease") == false }
        } else {
            val list = JSONArray(text)
            (0 until list.length()).map { list.getJSONObject(it) }
                .filter { it.opt("draft") == false && !it.isNull("published_at") }
                .filter { row ->
                    val assets = row.getJSONArray("assets")
                    (0 until assets.length()).any { assets.getJSONObject(it).opt("name") == manifest }
                }
                .maxByOrNull { it.getString("published_at") }
        } ?: return null
        val id = release.positiveLong("id") ?: return null
        if (release.opt("draft") != false || release.opt("url") != "$releases/$id" ||
            (release.opt("tag_name") as? String).isNullOrBlank()
        ) return null
        return GitHubRelease(
            this, release.getJSONArray("assets"), release.opt("body") as? String, release.getString("tag_name")
        )
    }

    companion object {
        fun forPackage(packageName: String): AndroidUpdateChannel? =
            entries.firstOrNull { it.packageName == packageName }
    }
}

internal data class ApkIdentity(
    val packageName: String,
    val versionCode: Long,
    val signerSha256: String
)

internal data class AndroidRelease(
    val identity: ApkIdentity,
    val versionName: String,
    val sha256: String,
    val apkUri: URI,
    val size: Long,
    val highlights: List<String> = emptyList()
) {
    fun sameArtifact(other: AndroidRelease): Boolean = copy(highlights = other.highlights) == other

    fun acceptsArchive(installed: ApkIdentity, archive: ApkIdentity): Boolean =
        installed.packageName == identity.packageName && installed.signerSha256 == identity.signerSha256 &&
            identity.versionCode > installed.versionCode && archive == identity
}

internal data class GitHubAsset(val uri: URI, val size: Long, val sha256: String?)

internal class GitHubRelease(
    private val channel: AndroidUpdateChannel,
    private val assets: JSONArray,
    private val notes: String?,
    private val tag: String
) {
    private fun asset(name: String): GitHubAsset? {
        val row = (0 until assets.length()).map { assets.getJSONObject(it) }
            .singleOrNull { it.opt("name") == name } ?: return null
        val id = row.positiveLong("id") ?: return null
        val uri = URI("${channel.releases}/assets/$id")
        if (row.opt("state") != "uploaded" || row.opt("url") != uri.toString()) return null
        val size = row.positiveLong("size") ?: return null
        val digest = if (row.isNull("digest")) null else {
            val value = row.opt("digest") as? String ?: return null
            if (!value.startsWith("sha256:")) return null
            value.substringAfter(':').takeIf(hexSha256::matches)?.lowercase(Locale.ROOT) ?: return null
        }
        return GitHubAsset(uri, size, digest)
    }

    fun manifest(): GitHubAsset? = asset(channel.manifest)

    fun repositoryManifest(): URI? {
        if (channel != AndroidUpdateChannel.Release || !releaseTag.matches(tag)) return null
        if ((0 until assets.length()).any { assets.getJSONObject(it).opt("name") == channel.manifest }) return null
        return URI("$PUBLIC_RELEASE_FILES/$tag/${channel.manifest}")
    }

    fun offer(json: JSONObject, installed: ApkIdentity, language: String): AndroidRelease? {
        val version = json.positiveLong("version_code") ?: return null
        val label = (json.opt("version_name") as? String)?.takeIf(versionLabel::matches) ?: return null
        val signer = json.sha256("signer_sha256") ?: return null
        val digest = json.sha256("sha256") ?: return null
        val name = (json.opt("asset") as? String)?.takeIf(apkName::matches) ?: return null
        if (version <= installed.versionCode || version > 2_100_000_000 || signer != installed.signerSha256 ||
            installed.packageName != channel.packageName || json.opt("package_name") != channel.packageName
        ) return null
        val apk = asset(name) ?: return null
        if (repositoryManifest() != null &&
            (apk.sha256 == null || tag != "v$label" || name != "Emufii-$label-$version.apk")
        ) return null
        if (apk.size > MAX_APK_BYTES || apk.size != json.positiveLong("size") ||
            apk.sha256 != null && apk.sha256 != digest
        ) return null
        val identity = ApkIdentity(channel.packageName, version, signer)
        return AndroidRelease(identity, label, digest, apk.uri, apk.size, highlights(notes.orEmpty(), language))
    }

    private fun JSONObject.sha256(field: String): String? =
        (opt(field) as? String)?.takeIf(hexSha256::matches)?.lowercase(Locale.ROOT)

    companion object {
        private val releaseTag = Regex("""v[0-9]+\.[0-9]+\.[0-9]+""")
        private val hexSha256 = Regex("[0-9a-fA-F]{64}")
        private val versionLabel = Regex("[0-9A-Za-z][0-9A-Za-z ._+-]{0,63}")
        private val apkName = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,119}\\.apk")
    }
}

private fun JSONObject.positiveLong(key: String): Long? = when (val value = opt(key)) {
    is Long -> value.takeIf { it > 0 }
    is Int -> value.toLong().takeIf { it > 0 }
    else -> null
}

private val markdownLink = Regex("!?\\[([^]\\n]{1,120})]\\([^)]*\\)")
private val url = Regex("https?://\\S+|<[^>]*>", RegexOption.IGNORE_CASE)
private val formatting = Regex("[*_~`\\p{Cc}\\p{Cf}]")

internal fun highlights(notes: String, language: String): List<String> {
    val sections = mutableMapOf<String, MutableList<String>>()
    var section = ""
    var code = false
    for (line in notes.take(16_384).lineSequence().map { it.trim() }) {
        if (line.startsWith("```")) code = !code
        if (code || line.isBlank()) continue
        if (line.startsWith('#')) {
            section = when (line.trim('#', ' ').lowercase(Locale.ROOT)) {
                "fr", "français", "french" -> "fr"
                "en", "english" -> "en"
                else -> section
            }
            continue
        }
        val items = sections.getOrPut(section) { mutableListOf() }
        if (items.size == 2) continue
        val clean = line.trimStart('-', '*', '+', ' ').replace(markdownLink, "$1")
            .replace(url, "").replace(formatting, "").trim()
        if (clean.isNotBlank()) items += clean.take(100)
    }
    return listOf(language, "", "en", "fr").firstNotNullOfOrNull { sections[it]?.takeIf(List<String>::isNotEmpty) }
        .orEmpty()
}
