package eu.emufii.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import eu.emufii.app.BuildConfig
import eu.emufii.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

internal sealed interface AppUpdateState {
    data object Hidden : AppUpdateState
    data object Checking : AppUpdateState
    data class Message(val text: Int) : AppUpdateState
    data class Offer(
        val release: AndroidRelease,
        val message: Int? = null,
        val automatic: Boolean = false
    ) : AppUpdateState {
        fun messageForPermission(allowed: Boolean): Int = when {
            !allowed && message == R.string.self_update_permission_failed -> message
            !allowed -> R.string.self_update_permission
            message != null && message != R.string.self_update_permission_failed -> message
            else -> R.string.self_update_offer
        }
    }
    class Staging(val release: AndroidRelease) : AppUpdateState {
        val percent = MutableStateFlow<Int?>(null)

        fun report(written: Long, total: Long) {
            percent.value = if (total > 0) (written * 100 / total).toInt().coerceIn(0, 100) else null
        }
    }
    data class Confirm(
        val versionName: String,
        val intent: Intent,
        val release: AndroidRelease?
    ) : AppUpdateState
    data class Installing(
        val versionName: String,
        val recovered: Boolean = false,
        val cancelMessage: Int? = null,
        val release: AndroidRelease? = null
    ) : AppUpdateState
}

internal suspend fun monitorInstallSessions(state: StateFlow<AppUpdateState>, reconcile: suspend () -> Unit) {
    state.map { it is AppUpdateState.Installing && it.cancelMessage == null }
        .distinctUntilChanged()
        .collectLatest { installing ->
            if (installing) {
                while (true) {
                    reconcile()
                    delay(5_000)
                }
            }
        }
}

internal class AppUpdates private constructor(
    private val context: Context,
    channel: AndroidUpdateChannel
) {
    val access = if (channel == AndroidUpdateChannel.Preview) PreviewAccess(context) else null
    private val installer = AndroidUpdateInstaller(context, channel) { access?.read() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("app_update", Context.MODE_PRIVATE)
    @Volatile private var pendingInstall = restoredInstall()
    private val mutable = MutableStateFlow<AppUpdateState>(
        pendingInstall?.let { AppUpdateState.Installing(it.versionName, recovered = true) } ?: AppUpdateState.Hidden
    )
    val state = mutable.asStateFlow()
    private val permission = MutableStateFlow(false)
    val canInstall = permission.asStateFlow()
    private val checks = UpdateChecks(scope, SystemClock::elapsedRealtime, installer::findRelease)
    private var firstCheck = true
    private var checking = false
    private var accessChanged = false

    suspend fun monitorForeground(): Unit = coroutineScope {
        refreshPermission()
        if (prefs.getLong(NOTIFIED, 0L) in 1L..BuildConfig.VERSION_CODE.toLong()) {
            UpdateNotification.cancel(context)
            prefs.edit().remove(NOTIFIED).apply()
        }
        if (mutable.value == AppUpdateState.Hidden) reconcileInstall()
        launch { monitorInstallSessions(state) { reconcileInstall() } }
        while (true) {
            check(manual = false)
            delay(UPDATE_INTERVAL)
        }
    }

    suspend fun checkInBackground() {
        val current = mutable.value
        if (pendingInstall != null || !current.canRefresh()) return
        val result = checks.find(background = true) ?: return
        if (mutable.value !== current || pendingInstall != null) return
        result.onSuccess { release ->
            notifyAvailable(release)
            if (current is AppUpdateState.Offer) mutable.value = automaticOffer(release)
        }
    }

    private fun AppUpdateState.canRefresh() =
        this == AppUpdateState.Hidden || (this is AppUpdateState.Offer && automatic)

    private fun automaticOffer(release: AndroidRelease?): AppUpdateState =
        if (release != null && release.identity.versionCode > prefs.getLong(DISMISSED, 0L)) {
            AppUpdateState.Offer(release, automatic = true)
        } else AppUpdateState.Hidden

    private fun notifyAvailable(release: AndroidRelease?) {
        if (release == null) {
            if (prefs.contains(NOTIFIED)) UpdateNotification.cancel(context)
            return
        }
        val version = release.identity.versionCode
        val dismissed = prefs.getLong(DISMISSED, 0L)
        val notified = prefs.getLong(NOTIFIED, 0L)
        if (!shouldNotifyUpdate(version, BuildConfig.VERSION_CODE.toLong(), dismissed, notified)) return
        if (UpdateNotification.post(context, release)) {
            prefs.edit().putLong(NOTIFIED, version).apply()
        }
    }

    fun previewAccessChanged() {
        if (checking) accessChanged = true
        if (access?.saved?.value == true) check()
    }

    fun check(manual: Boolean = true) {
        val current = mutable.value
        if (manual && current is AppUpdateState.Offer && current.automatic) {
            mutable.value = current.copy(automatic = false)
            return
        }
        if (!current.canRefresh()) return
        pendingInstall?.let {
            if (manual) {
                mutable.value = AppUpdateState.Installing(it.versionName, recovered = true)
                scope.launch { reconcileInstall() }
            }
            return
        }
        if (manual) mutable.value = AppUpdateState.Checking
        if (checking) return
        checking = true
        scope.launch {
            if (firstCheck) {
                firstCheck = false
                withContext(Dispatchers.IO) { runCatching { installer.cleanup() } }
            }
            val result = checkNotNull(checks.find(background = false))
            checking = false
            val requested = mutable.value == AppUpdateState.Checking
            if (accessChanged) {
                accessChanged = false
                if (requested) mutable.value = AppUpdateState.Hidden
                if (access?.saved?.value == true) check(manual = requested)
                return@launch
            }
            if (!requested && mutable.value !== current) return@launch
            if (!requested && result.isFailure) return@launch
            val release = result.getOrNull()
            mutable.value = when {
                !requested -> {
                    notifyAvailable(release)
                    automaticOffer(release)
                }
                release != null -> AppUpdateState.Offer(release)
                result.exceptionOrNull() is GitHubAccessRequired -> AppUpdateState.Message(R.string.preview_access_required)
                result.isFailure -> AppUpdateState.Message(R.string.self_update_check_failed)
                else -> AppUpdateState.Message(R.string.self_update_none)
            }
        }
    }

    fun install(activity: ComponentActivity, offer: AppUpdateState.Offer, openSettings: (Intent) -> Unit) {
        if (mutable.value !== offer || !activity.canPresentUpdate()) return
        if (!refreshPermission()) {
            mutable.value = offer.copy(automatic = false)
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null))
            runCatching { openSettings(intent) }
                .onFailure { mutable.value = offer.copy(message = R.string.self_update_permission_failed) }
            return
        }
        val staging = AppUpdateState.Staging(offer.release)
        UpdateNotification.cancel(context)
        mutable.value = staging
        scope.launch {
            try {
                val latest = withContext(Dispatchers.IO) { installer.findRelease() }
                if (latest == null || !latest.sameArtifact(offer.release)) {
                    mutable.value = latest?.let { AppUpdateState.Offer(it, R.string.self_update_changed) }
                        ?: AppUpdateState.Message(R.string.self_update_unavailable)
                    return@launch
                }
                withContext(Dispatchers.IO) { installer.stage(latest, staging::report) { rememberInstall(latest, it) } }
                delay(CALLBACK_TIMEOUT)
                if (mutable.value === staging) {
                    mutable.value = AppUpdateState.Installing(staging.release.versionName, recovered = true)
                    reconcileInstall()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: GitHubAccessRequired) {
                if (mutable.value === staging) mutable.value = AppUpdateState.Message(R.string.preview_access_required)
            } catch (error: InvalidUpdate) {
                if (mutable.value === staging) stageFailed(offer.release, R.string.self_update_rejected)
            } catch (error: Exception) {
                if (mutable.value === staging) stageFailed(offer.release, R.string.self_update_failed)
            }
        }
    }

    fun confirm(activity: ComponentActivity, confirmation: AppUpdateState.Confirm) {
        if (mutable.value !== confirmation || !activity.canPresentUpdate()) return
        if (!refreshPermission()) {
            cancelPendingInstall(confirmation, R.string.self_update_permission_failed)
            return
        }
        mutable.value = AppUpdateState.Installing(confirmation.versionName, release = confirmation.release)
        try {
            activity.startActivity(confirmation.intent)
        } catch (_: Exception) {
            cancelPendingInstall(mutable.value, R.string.self_update_install_failed)
        }
    }

    fun dismiss() {
        when (val current = mutable.value) {
            is AppUpdateState.Offer -> {
                prefs.edit().putLong(DISMISSED, current.release.identity.versionCode).apply()
                UpdateNotification.cancel(context)
                mutable.value = AppUpdateState.Hidden
            }
            is AppUpdateState.Confirm -> cancelPendingInstall(current, R.string.self_update_cancelled)
            is AppUpdateState.Installing -> if (current.recovered) mutable.value = AppUpdateState.Hidden else Unit
            is AppUpdateState.Staging -> Unit
            else -> mutable.value = AppUpdateState.Hidden
        }
    }

    fun onInstallerStatus(intent: Intent) {
        val pending = pendingInstall ?: return
        if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, NO_SESSION) != pending.id) return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val current = mutable.value
                if (current !is AppUpdateState.Staging && (current as? AppUpdateState.Installing)?.recovered != true) return
                val confirmation = intent.confirmationIntent()
                if (confirmation == null) mutable.value = AppUpdateState.Installing(pending.versionName, recovered = true)
                else mutable.value = AppUpdateState.Confirm(pending.versionName, confirmation, pending.release)
            }
            PackageInstaller.STATUS_SUCCESS -> finishInstall()
            PackageInstaller.STATUS_FAILURE_ABORTED -> finishInstall(
                (mutable.value as? AppUpdateState.Installing)?.cancelMessage ?: R.string.self_update_cancelled
            )
            PackageInstaller.STATUS_FAILURE_BLOCKED -> finishInstall(R.string.self_update_install_blocked)
            else -> finishInstall(R.string.self_update_install_failed)
        }
    }

    fun cancelPendingInstall(expected: AppUpdateState, message: Int = R.string.self_update_cancelled) {
        val pending = pendingInstall ?: return
        if (mutable.value !== expected) return
        mutable.value = AppUpdateState.Installing(pending.versionName, cancelMessage = message)
        scope.launch {
            val cancelled = withContext(Dispatchers.IO) { installer.abandon(pending.id) }
            if (pendingInstall !== pending) return@launch
            if (cancelled) finishInstall(message)
            else {
                mutable.value = AppUpdateState.Installing(pending.versionName, recovered = true)
                reconcileInstall()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun Intent.confirmationIntent(): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        else getParcelableExtra(Intent.EXTRA_INTENT)

    fun refreshPermission(): Boolean {
        permission.value = context.packageManager.canRequestPackageInstalls()
        return permission.value
    }

    private fun ComponentActivity.canPresentUpdate(): Boolean =
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !isFinishing && !isDestroyed

    private suspend fun reconcileInstall(message: Int = R.string.self_update_install_failed) {
        val pending = pendingInstall ?: return
        val status = withContext(Dispatchers.IO) {
            runCatching { installer.sessionStatus(pending.id, pending.versionCode) }.getOrNull()
        }
        if (pendingInstall !== pending || (mutable.value as? AppUpdateState.Installing)?.cancelMessage != null) return
        when (status) {
            InstallSessionStatus.Installed -> finishInstall()
            InstallSessionStatus.Gone -> finishInstall(message)
            InstallSessionStatus.Uncommitted -> {
                withContext(Dispatchers.IO) { runCatching { installer.abandonUncommitted(pending.id) } }
                if (pendingInstall === pending && (mutable.value as? AppUpdateState.Installing)?.cancelMessage == null) {
                    finishInstall(message)
                }
            }
            InstallSessionStatus.Pending, null -> Unit
        }
    }

    private suspend fun stageFailed(release: AndroidRelease, message: Int) {
        if (pendingInstall != null) {
            mutable.value = AppUpdateState.Installing(release.versionName, recovered = true)
            reconcileInstall(message)
        } else {
            mutable.value = AppUpdateState.Offer(release, message)
        }
    }

    private fun finishInstall(message: Int? = null) {
        val previous = pendingInstall
        pendingInstall = null
        clearSavedInstall()
        mutable.value = when {
            message == null -> AppUpdateState.Hidden
            previous?.release != null -> AppUpdateState.Offer(previous.release, message)
            else -> AppUpdateState.Message(message)
        }
    }

    private fun rememberInstall(release: AndroidRelease, id: Int) {
        val pending = PendingInstall(id, release.identity.versionCode, release.versionName, release)
        val saved = prefs.edit()
            .putInt(SESSION_ID, pending.id)
            .putLong(SESSION_VERSION, pending.versionCode)
            .putString(SESSION_LABEL, pending.versionName)
            .commit()
        if (!saved) throw IOException("Could not record update session")
        pendingInstall = pending
    }

    private fun clearSavedInstall() {
        prefs.edit().remove(SESSION_ID).remove(SESSION_VERSION).remove(SESSION_LABEL).apply()
    }

    private fun restoredInstall(): PendingInstall? {
        val version = prefs.getLong(SESSION_VERSION, 0)
        if (version in 1L..BuildConfig.VERSION_CODE.toLong()) {
            clearSavedInstall()
            return null
        }
        val id = prefs.getInt(SESSION_ID, NO_SESSION)
        val label = prefs.getString(SESSION_LABEL, null)
        return if (id == NO_SESSION || version <= 0L || label == null) null else PendingInstall(id, version, label)
    }

    private data class PendingInstall(
        val id: Int,
        val versionCode: Long,
        val versionName: String,
        val release: AndroidRelease? = null
    )

    companion object {
        private const val NO_SESSION = -1
        private const val NOTIFIED = "notified_version"
        private const val CALLBACK_TIMEOUT = 30_000L
        private const val DISMISSED = "dismissed_version"
        private const val SESSION_ID = "install_session_id"
        private const val SESSION_VERSION = "install_version_code"
        private const val SESSION_LABEL = "install_version_name"
        @Volatile private var instance: AppUpdates? = null

        fun get(context: Context): AppUpdates? {
            instance?.let { return it }
            val channel = AndroidUpdateChannel.forPackage(context.packageName) ?: return null
            return synchronized(this) {
                instance ?: AppUpdates(context.applicationContext, channel).also { instance = it }
            }
        }
    }
}

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AndroidUpdateInstaller.INSTALL_CALLBACK) AppUpdates.get(context)?.onInstallerStatus(intent)
    }
}
