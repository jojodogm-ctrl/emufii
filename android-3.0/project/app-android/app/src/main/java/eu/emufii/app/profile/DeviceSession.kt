package eu.emufii.app.profile

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.coordinatorStorageName
import eu.emufii.app.party.PartyController
import eu.emufii.discord.DiscordSocial
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID

object DeviceSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(DeviceLease(active = false))
    val state = mutable.asStateFlow()
    private val mutableDiscordId = MutableStateFlow<String?>(null)
    val discordId = mutableDiscordId.asStateFlow()
    private var controller: DeviceLeaseController? = null
    private val jobs = mutableListOf<Job>()

    /** Called only with Emufii Online on: the heartbeat carries the device id every 15 s. */
    fun install(context: Context) {
        if (controller != null) return
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(coordinatorStorageName("emufii_device"), Context.MODE_PRIVATE)
        val device = prefs.getString("id", null)?.takeIf { it.matches(Regex("[0-9a-f]{32}")) }
            ?: UUID.randomUUID().toString().replace("-", "").also { value -> prefs.edit { putString("id", value) } }
        CoordinatorClient.deviceId = device
        CoordinatorClient.deviceActive = false
        DiscordSocial.setAccountAccess(false, null)
        mutable.value = DeviceLease(active = false)
        val client = CoordinatorClient()
        val lease = DeviceLeaseController(isConnectionFailure = { it is eu.emufii.app.network.CoordinatorError.Unreachable }) { activate ->
            val profile = ProfileStore(app).profile.value
            val result = client.deviceLease(profile.id, AvatarSync.get(app).ownerKey(), device, Build.MODEL, activate)
            if (ProfileStore(app).profile.value.id == profile.id) result else Result.failure(IllegalStateException("identity changed"))
        }
        controller = lease
        val account = DiscordAccount.get(app)
        jobs += scope.launch {
            combine(lease.state, account.choice) { next, choice ->
                next to next.discordAccountAllowed(choice == DiscordAccount.Choice.DISCORD)
            }.collect { (next, discordId) ->
                if (discordId == null) account.resetSocialGrant()
                val wasActive = mutable.value.active
                CoordinatorClient.deviceActive = next.active
                DiscordSocial.setAccountAccess(next.active, discordId)
                mutableDiscordId.value = discordId
                if (!next.active) DiscordSocial.setPresence(null)
                mutable.value = next
                if (!next.active && wasActive) {
                    PartyController.revoke()
                    DiscordSocial.leaveRoom()
                }
            }
        }
        jobs += scope.launch {
            while (true) {
                delay(15_000)
                lease.heartbeat(eu.emufii.app.notify.AppForeground.visible.value)
            }
        }
    }

    fun activate() { controller?.let { scope.launch { it.activate() } } }

    fun stop(context: Context) {
        DiscordAccount.get(context).apply {
            cancel()
            resetSocialGrant()
        }
        if (controller == null) return
        jobs.forEach { it.cancel() }
        jobs.clear()
        controller = null
        CoordinatorClient.deviceActive = false
        mutable.value = DeviceLease(active = false)
        mutableDiscordId.value = null
        DiscordSocial.setPresence(null)
        DiscordSocial.setAccountAccess(false, null)
        PartyController.revoke()
        DiscordSocial.leaveRoom()
    }

    fun invalidateIdentity() {
        controller?.invalidate()
        CoordinatorClient.deviceActive = false
        mutable.value = DeviceLease(active = false)
        mutableDiscordId.value = null
        DiscordSocial.setAccountAccess(false, null)
        PartyController.revoke()
    }
}
