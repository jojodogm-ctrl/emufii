package eu.emufii.app.wg

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import eu.emufii.app.MainActivity
import eu.emufii.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

// GoBackend's own VpnService never calls startForeground, so the tunnel would die in the background.
class EmufiiWgService : GoBackend.VpnService() {

    companion object {
        private const val TAG = "EmufiiWgService"
        private const val NOTIFICATION_ID = 5919813
        private const val CHANNEL_ID = "emufii_wg_vpn"
        private const val ACTION_START = "eu.emufii.app.wg.START"
        private const val ACTION_STOP = "eu.emufii.app.wg.STOP"
        private const val EXTRA_CODE = "code"
        private const val PRESENCE_MS = 20_000L
        private const val EXTRA_CONFIG = "config"
        private const val EXTRA_IP = "ip"
        private const val EXTRA_HOSTED_PSP = "hosted_psp"
        private const val EXTRA_TUNNEL_GUEST = "tunnel_guest"
        private const val EXTRA_ATTEMPT = "attempt"

        /** WireGuard name rules: [a-zA-Z0-9_=+.-]{1,15}. */
        private const val TUNNEL_NAME = "emufii"

        internal val lifecycle = TunnelLifecycle()
        val state: StateFlow<WgState> = lifecycle.state
        private val operations = Mutex()

        internal fun startIntent(
            ctx: Context, code: String, configText: String, ip: String, hostedPsp: Boolean, attempt: Long, tunnelGuest: Boolean,
        ): Intent =
            Intent(ctx, EmufiiWgService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_ATTEMPT, attempt)
                .putExtra(EXTRA_CODE, code)
                .putExtra(EXTRA_CONFIG, configText)
                .putExtra(EXTRA_IP, ip)
                .putExtra(EXTRA_HOSTED_PSP, hostedPsp)
                .putExtra(EXTRA_TUNNEL_GUEST, tunnelGuest)

        internal fun stopIntent(ctx: Context, attempt: Long? = null): Intent =
            Intent(ctx, EmufiiWgService::class.java).setAction(ACTION_STOP).apply {
                if (attempt != null) putExtra(EXTRA_ATTEMPT, attempt)
            }
    }

    private var backend: Backend? = null
    private var tunnel: SessionTunnel? = null
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private var owner = 0L
    private var latestStart = 0

    /** Keeps Wi-Fi out of power save; idle radio drops packets LDN relies on. */
    private var wifiLock: WifiManager.WifiLock? = null

    private inner class SessionTunnel(val code: String, val ip: String, val attempt: Long) : Tunnel {
        override fun getName(): String = TUNNEL_NAME

        override fun onStateChange(newState: Tunnel.State) {
            Log.d(TAG, "tunnel → $newState")
            when (newState) {
                Tunnel.State.UP -> lifecycle.report(attempt, WgState.Online(code, ip))
                Tunnel.State.DOWN -> lifecycle.report(attempt, WgState.Offline(code))
                else -> Unit
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand action=${intent?.action}")

        latestStart = startId
        if (intent?.action == ACTION_STOP) {
            stopTunnel(intent.getLongExtra(EXTRA_ATTEMPT, owner))
            return START_NOT_STICKY
        }

        val code = intent?.getStringExtra(EXTRA_CODE)
        val configText = intent?.getStringExtra(EXTRA_CONFIG)
        val ip = intent?.getStringExtra(EXTRA_IP)
        val attempt = intent?.getLongExtra(EXTRA_ATTEMPT, 0) ?: 0
        // Restarted with a null intent: nothing to rejoin.
        if (code == null || configText == null || ip == null || attempt <= 0) {
            Log.w(TAG, "started with no configuration, stopping")
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification(getString(R.string.svc_wg_connecting, code)))
        holdWifiAwake()
        presence?.cancel()
        owner = attempt
        lifecycle.starting(attempt, code)

        scope.launch {
            try {
                operations.withLock {
                    if (!lifecycle.active(attempt)) return@launch
                    val b = backend ?: withContext(Dispatchers.IO) { GoBackend(applicationContext) }.also { backend = it }
                    if (!lifecycle.active(attempt)) return@launch
                    val t = SessionTunnel(code, ip, attempt).also { tunnel = it }
                    withContext(Dispatchers.IO) {
                        val config = Config.parse(ByteArrayInputStream(configText.toByteArray()))
                        if (lifecycle.active(attempt)) b.setState(t, Tunnel.State.UP, config)
                    }
                }
                if (!lifecycle.active(attempt)) return@launch
                notify(getString(R.string.svc_wg_online, ip))
                startPresence(
                    attempt, code, intent.getBooleanExtra(EXTRA_HOSTED_PSP, false),
                    intent.getBooleanExtra(EXTRA_TUNNEL_GUEST, false),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "bringing the tunnel up: ${e.message}", e)
                if (lifecycle.report(attempt, WgState.Error(e.message ?: "tunnel failed"))) stopSelfResult(latestStart)
            }
        }

        return START_NOT_STICKY
    }

    private var presence: kotlinx.coroutines.Job? = null

    /**
     * The session screen's heartbeat stalls 25-60 s once the emulator is in front, and the
     * coordinator took the host for gone and closed live games (90 in 48 h, 2026-10-07).
     * The foreground service keeps running, so it carries one too.
     */
    private fun startPresence(attempt: Long, code: String, hostedPsp: Boolean, tunnelGuest: Boolean) {
        presence?.cancel()
        presence = scope.launch(Dispatchers.IO) {
            val client = if (hostedPsp) EmufiiWgManager.hostedPspPresence else eu.emufii.app.network.CoordinatorClient()
            val profiles = eu.emufii.app.profile.ProfileStore(applicationContext)
            while (lifecycle.active(attempt)) {
                val profile = profiles.profile.value
                if (tunnelGuest) EmufiiWgManager.tunnelGuestPresence.pulse(attempt, code, profile.id, profile.name)
                else if (hostedPsp) client.pulseRelaySession(code, profile.id, profile.name)
                else client.heartbeat(code, profile.id, profile.name)
                kotlinx.coroutines.delay(PRESENCE_MS)
            }
        }
    }

    private fun holdWifiAwake() {
        if (wifiLock?.isHeld == true) return
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return
        val lock = runCatching {
            wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, TAG)
        }.getOrNull() ?: return
        // Or a second acquire would need a second release.
        lock.setReferenceCounted(false)
        runCatching { lock.acquire() }
            .onSuccess { Log.d(TAG, "verrou Wi-Fi basse latence pris") }
            .onFailure { Log.w(TAG, "Wi-Fi lock refused", it) }
        wifiLock = lock
    }

    private fun releaseWifi() {
        wifiLock?.let { lock ->
            runCatching { if (lock.isHeld) lock.release() }
                .onFailure { Log.w(TAG, "releasing the Wi-Fi lock", it) }
        }
        wifiLock = null
    }

    private fun stopTunnel(attempt: Long = owner) {
        if (owner == 0L) {
            stopSelfResult(latestStart)
            return
        }
        if (!lifecycle.stop(attempt)) return
        presence?.cancel()
        presence = null
        scope.launch {
            operations.withLock {
                if (!lifecycle.stopping(attempt)) return@launch
                val b = backend
                val t = tunnel
                if (b != null && t != null) withContext(Dispatchers.IO) {
                    runCatching { b.setState(t, Tunnel.State.DOWN, null) }
                        .onFailure { Log.w(TAG, "stopping the tunnel: ${it.message}") }
                }
            }
            if (lifecycle.stopping(attempt)) stopSelfResult(latestStart)
        }
    }

    /** A foreground service survives task removal, so bring the tunnel down here. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.d(TAG, "Emufii swiped away, taking the session tunnel down")
        stopTunnel()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy")
        releaseWifi()
        scope.cancel()
        tunnel = null
        backend = null
        // Required: it resets the static future GoBackend uses to find this service.
        super.onDestroy()
        lifecycle.destroyed(owner)
    }

    private fun notify(text: String) {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.svc_wg_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.svc_wg_channel_desc)
            }
        )
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(getString(R.string.svc_wg_title))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }
}
