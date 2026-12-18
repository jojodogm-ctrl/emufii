package eu.emufii.app.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import eu.emufii.app.settings.SettingsStore
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal class InvalidUpdate : IOException()

internal enum class InstallSessionStatus { Pending, Uncommitted, Installed, Gone }

internal class AndroidUpdateInstaller(
    private val context: Context,
    channel: AndroidUpdateChannel,
    token: () -> String?
) {
    private val github = GitHubUpdates(channel, token)
    private val packages = context.packageManager
    private val installer get() = packages.packageInstaller
    private val cache get() = File(context.cacheDir, "app-update")

    fun findRelease(): AndroidRelease? {
        val installed = installedIdentity() ?: return null
        val language = SettingsStore.legacyLocaleContext(context).resources.configuration.locales[0].language
        return github.findRelease(installed, language)
    }

    suspend fun stage(release: AndroidRelease, onProgress: (Long, Long) -> Unit, onSession: (Int) -> Unit) {
        if (!cache.isDirectory && !cache.mkdirs()) throw IOException("Update cache unavailable")
        val apk = File.createTempFile("update-", ".apk", cache)
        try {
            github.download(release, apk, onProgress)
            val installed = installedIdentity() ?: throw InvalidUpdate()
            val archive = packages.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
                ?.identity() ?: throw InvalidUpdate()
            if (!release.acceptsArchive(installed, archive)) throw InvalidUpdate()
            currentCoroutineContext().ensureActive()

            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apk.length())
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
                }
            }
            val sessionId = installer.createSession(params)
            try {
                installer.openSession(sessionId).use { session ->
                    session.openWrite("base.apk", 0, apk.length()).use { output ->
                        apk.inputStream().use { input -> input.copyTo(output) }
                        session.fsync(output)
                    }
                    currentCoroutineContext().ensureActive()
                    val callback = Intent(context, UpdateInstallReceiver::class.java).setAction(INSTALL_CALLBACK)
                    val pending = PendingIntent.getBroadcast(context, sessionId, callback, PendingIntent.FLAG_MUTABLE)
                    onSession(sessionId)
                    session.commit(pending.intentSender)
                }
            } catch (error: Exception) {
                abandonUncommitted(sessionId)
                throw error
            }
        } finally {
            apk.delete()
        }
    }

    fun cleanup() {
        cache.listFiles()?.forEach { it.delete() }
        installer.mySessions
            .filter { it.appPackageName == context.packageName && !it.isCommitted }
            .forEach { abandon(it.sessionId) }
    }

    fun abandon(sessionId: Int): Boolean = runCatching { installer.abandonSession(sessionId) }.isSuccess

    fun abandonUncommitted(sessionId: Int) {
        if (installer.getSessionInfo(sessionId)?.isCommitted == false) abandon(sessionId)
    }

    fun sessionStatus(sessionId: Int, versionCode: Long): InstallSessionStatus =
        installer.getSessionInfo(sessionId)?.let {
            if (it.isCommitted) InstallSessionStatus.Pending else InstallSessionStatus.Uncommitted
        } ?: if ((installedIdentity()?.versionCode ?: 0L) >= versionCode) InstallSessionStatus.Installed
            else InstallSessionStatus.Gone

    @Suppress("DEPRECATION")
    private fun installedIdentity(): ApkIdentity? =
        packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).identity()

    private fun PackageInfo.identity(): ApkIdentity? {
        val signer = signingInfo?.apkContentsSigners?.singleOrNull() ?: return null
        val sha256 = MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).hex()
        return ApkIdentity(packageName, longVersionCode, sha256)
    }

    companion object {
        const val INSTALL_CALLBACK = "eu.emufii.app.update.INSTALL_CALLBACK"
    }
}
