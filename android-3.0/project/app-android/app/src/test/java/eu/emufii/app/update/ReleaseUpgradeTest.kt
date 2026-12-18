package eu.emufii.app.update

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import javax.net.ssl.HttpsURLConnection

class ReleaseUpgradeTest {
    private val channel = AndroidUpdateChannel.Release
    private val installed = ApkIdentity(channel.packageName, 169, "a".repeat(64))
    private val updated = installed.copy(versionCode = 170)
    private val apk = "Emufii-3.0.2-170.apk"
    private val manifest = JSONObject()
        .put("package_name", installed.packageName)
        .put("version_name", "3.0.2")
        .put("version_code", updated.versionCode)
        .put("signer_sha256", installed.signerSha256)
        .put("asset", apk)
        .put("size", 4096)
        .put("sha256", "b".repeat(64))

    private fun asset(name: String, id: Int, size: Int) = JSONObject()
        .put("id", id).put("name", name).put("state", "uploaded")
        .put("url", "${channel.releases}/assets/$id").put("size", size)

    private val assets = JSONArray()
        .put(asset(apk, 12, 4096).put("digest", "sha256:" + "b".repeat(64)))
    private val feed = JSONObject()
        .put("id", 1).put("url", "${channel.releases}/1").put("tag_name", "v3.0.2")
        .put("prerelease", false).put("draft", false).put("assets", assets)

    private val repository = URI(
        "https://raw.githubusercontent.com/jojodogm-ctrl/emufii/main/releases/v3.0.2/emufii-android-release.json"
    )

    private fun updates(status: Int = 200) = GitHubUpdates(channel, { error("Unexpected token request") }) { uri ->
        val body = when (uri) {
            channel.feed -> feed
            repository -> manifest
            else -> error("Unexpected request to $uri")
        }
        object : HttpsURLConnection(uri.toURL()) {
            override fun getResponseCode() = if (uri == repository) status else 200
            override fun getInputStream() = body.toString().byteInputStream()
            override fun getCipherSuite() = "TLS"
            override fun getLocalCertificates() = null
            override fun getServerCertificates() = null
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
        }
    }

    @Test fun build169ChecksMainWhenTheReleaseOnlyHasAnApk() {
        val client = updates()
        val offer = requireNotNull(client.findRelease(installed, "fr"))
        assertEquals(URI("${channel.releases}/assets/12"), offer.apkUri)
        assertTrue(offer.acceptsArchive(installed, updated))
        assertFalse(offer.acceptsArchive(installed, updated.copy(signerSha256 = "c".repeat(64))))
        assertFalse(offer.acceptsArchive(installed, updated.copy(packageName = "eu.emufii.app.preview")))
        assertNull(client.findRelease(updated, "fr"))
    }

    @Test fun missingRepositoryManifestNeverOffersAnUnverifiedApk() {
        assertNull(updates(404).findRelease(installed, "fr"))
    }

    @Test fun mismatchedReleaseFilesAreRejected() {
        val release = requireNotNull(channel.latest(feed.toString()))
        for ((key, value) in mapOf("size" to 4095, "sha256" to "c".repeat(64),
            "signer_sha256" to "c".repeat(64), "package_name" to "eu.emufii.app.preview")) {
            assertNull(key, release.offer(JSONObject(manifest.toString()).put(key, value), installed, "fr"))
        }
    }

    @Test fun draftsAndPrereleasesStayHidden() {
        assertNull(channel.latest(feed.put("draft", true).toString()))
        assertNull(channel.latest(feed.put("draft", false).put("prerelease", true).toString()))
    }
}
