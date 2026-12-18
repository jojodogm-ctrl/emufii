package eu.emufii.app.update

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class RepositoryManifestTest {
    private val channel = AndroidUpdateChannel.Release
    private val installed = ApkIdentity(channel.packageName, 167, "a".repeat(64))
    private val apk = JSONObject()
        .put("name", "Emufii-3.0.0-168.apk")
        .put("id", 12)
        .put("url", "${channel.releases}/assets/12")
        .put("size", 4096)
        .put("state", "uploaded")
        .put("digest", "sha256:" + "b".repeat(64))
    private val assets = JSONArray().put(apk)
    private val manifest = JSONObject()
        .put("package_name", installed.packageName)
        .put("version_code", 168)
        .put("version_name", "3.0.0")
        .put("signer_sha256", installed.signerSha256)
        .put("sha256", "b".repeat(64))
        .put("size", 4096)
        .put("asset", apk.getString("name"))

    private fun release(tag: String = "v3.0.0") = GitHubRelease(channel, assets, null, tag)

    @Test
    fun apkOnlyReleaseUsesVersionedManifest() {
        val release = release()
        assertEquals(URI("$PUBLIC_RELEASE_FILES/v3.0.0/emufii-android-release.json"), release.repositoryManifest())
        val offer = requireNotNull(release.offer(manifest, installed, "en"))
        assertEquals(URI(apk.getString("url")), offer.apkUri)
        assertTrue(offer.acceptsArchive(installed, installed.copy(versionCode = 168)))
    }

    @Test
    fun previewAndInvalidTagsNeverUsePublicFiles() {
        assertNull(GitHubRelease(AndroidUpdateChannel.Preview, assets, null, "v3.0.0").repositoryManifest())
        assertNull(release("v3.0.0/../main").repositoryManifest())
        assertNull(release("v3.0.0?other").repositoryManifest())
    }

    @Test
    fun attachedManifestTakesPrecedenceEvenIfMalformed() {
        val file = JSONObject(apk.toString()).put("name", channel.manifest)
        assets.put(file)
        assertEquals(URI(file.getString("url")), release().manifest()?.uri)
        assertNull(release().repositoryManifest())
        file.put("state", "new")
        assertNull(release().manifest())
        assertNull(release().repositoryManifest())
    }

    @Test
    fun repositoryManifestMustMatchReleaseAndSigner() {
        assertNull(release("v3.0.1").offer(manifest, installed, "en"))
        assertNull(release().offer(manifest, installed.copy(signerSha256 = "c".repeat(64)), "en"))
        assertNull(release().offer(manifest, installed.copy(versionCode = 168), "en"))
        assertNull(release().offer(manifest.put("version_code", 169), installed, "en"))
    }

    @Test
    fun repositoryManifestRequiresMatchingApkDigest() {
        apk.put("digest", "sha256:" + "c".repeat(64))
        assertNull(release().offer(manifest, installed, "en"))
        apk.remove("digest")
        assertNull(release().offer(manifest, installed, "en"))
    }
}
