package eu.emufii.app.update

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class ReleaseUpgradeTest {
    private val channel = AndroidUpdateChannel.Release
    private val installed = ApkIdentity(channel.packageName, 168, "a".repeat(64))
    private val updated = installed.copy(versionCode = 169)
    private val apk = "Emufii-3.0.1-169.apk"
    private val manifest = JSONObject()
        .put("package_name", installed.packageName)
        .put("version_name", "3.0.1")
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
        .put(asset("emufii-android-release.json", 13, manifest.toString().length))
    private val feed = JSONObject()
        .put("id", 1).put("url", "${channel.releases}/1").put("tag_name", "v3.0.1")
        .put("prerelease", false).put("draft", false).put("assets", assets)

    @Test fun installedClientFindsTheAttachedManifestAndUpgradesOnce() {
        val release = requireNotNull(channel.latest(feed.toString()))
        assertEquals(URI("${channel.releases}/assets/13"), release.manifest()?.uri)
        val offer = requireNotNull(release.offer(manifest, installed, "fr"))
        assertEquals(URI("${channel.releases}/assets/12"), offer.apkUri)
        assertTrue(offer.acceptsArchive(installed, updated))
        assertFalse(offer.acceptsArchive(installed, updated.copy(signerSha256 = "c".repeat(64))))
        assertFalse(offer.acceptsArchive(installed, updated.copy(packageName = "eu.emufii.app.preview")))
        assertNull(release.offer(manifest, updated, "fr"))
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
