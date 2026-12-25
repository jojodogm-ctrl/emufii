package eu.emufii.dshle

import android.content.Context
import android.content.Intent
import eu.emufii.video.EXTRA_VIDEO_GAME
import android.os.Build
import android.net.Uri
import com.mpds.online.HleGameActivity
import com.mpds.online.RoomEngine
import com.mpds.online.BuildConfig
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Embedded GOLD entry point. The authenticated protocol owns all routes. */
object DsHleRuntime {
    enum class LaunchResult { Started, AlreadyRunning, InvalidRequest, UnsupportedDevice, Failed }

    private val running = MutableStateFlow(false)
    private var closer:(()->Unit)?=null
    private var closeRequested=false
    val active: StateFlow<Boolean> = running.asStateFlow()
    @androidx.annotation.VisibleForTesting fun hasEngineLease(): Boolean = RoomEngine.hasReservedLease()
    private var uiFactory: ((androidx.activity.ComponentActivity, DsRuntimeControls) -> android.view.View)? = null
    private var uiKeys: ((android.view.KeyEvent, android.view.View) -> Boolean)? = null
    private var uiContext: (Context) -> Context = { it }
    internal var useSecondScreen: (Context) -> Boolean = { true }
        private set
    fun installUi(factory: (androidx.activity.ComponentActivity, DsRuntimeControls) -> android.view.View,
        keys: (android.view.KeyEvent, android.view.View) -> Boolean = { _, _ -> false },
        context: (Context) -> Context = { it }, secondScreen: (Context) -> Boolean = { true }) {
        uiFactory = factory
        uiKeys = keys
        uiContext = context
        useSecondScreen = secondScreen
    }
    internal fun localeContext(context: Context): Context = uiContext(context)
    internal fun dispatchUiKey(activity: androidx.activity.ComponentActivity, event: android.view.KeyEvent): Boolean =
        uiKeys?.invoke(event, activity.window.decorView) ?: false
    internal fun createUi(activity: androidx.activity.ComponentActivity, controls: DsRuntimeControls): android.view.View =
        requireNotNull(uiFactory) { "The application DS interface is unavailable" }(activity, controls)
    val testEnvironment:Boolean get()=BuildConfig.TEST_HLE
    val multiplayerEnabled: Boolean get() = BuildConfig.DS_MULTIPLAYER
    val supported: Boolean get() = multiplayerEnabled && Build.VERSION.SDK_INT>=33 && GuestRequest.supports(Build.SUPPORTED_ABIS.toList(), BuildConfig.X86_64_TEST_RUNTIME)
    fun acceptsEndpoints(directoryUrl:String,gatewayUrl:String):Boolean =
        directoryUrl==BuildConfig.DIRECTORY_ENDPOINT&&gatewayUrl==BuildConfig.GATEWAY_ENDPOINT

    internal const val EXTRA_ROOM = "eu.emufii.dshle.room"
    internal const val EXTRA_NAME = "eu.emufii.dshle.name"
    internal const val EXTRA_HOST = "eu.emufii.dshle.host"
    internal const val EXTRA_GUEST = "eu.emufii.dshle.guest"
    /** The guest's own cartridge (library content/file Uri); the host never sends ROM bytes. */
    internal const val EXTRA_ROM = "eu.emufii.dshle.rom"

    /** Application-owned directory requests. Endpoint selection and private
     * member credentials remain in the application; the native token is scoped
     * to the admitted seat. Calls run on the room worker, never the UI thread. */
    fun interface GuestAccess : java.io.Closeable {
        /** The signed coordinator confirms that this native round no longer exists. */
        class RoundRetired : Exception("ds-hle-round-retired")
        fun post(roomCode:String,operation:String,nativeToken:String?,body:ByteArray):ByteArray
        fun validateLaunch(romSha:String,guestBoot:String,sdkAdapter:String,players:Int) {}
        override fun close() {}
    }
    internal data class GuestRegistration(val access: GuestAccess, val title: String, val sessionCode: String, val players: Int)
    private val guests=mutableMapOf<String,GuestRegistration>()
    @Synchronized internal fun takeGuest(id:String?)=id?.let(guests::remove)

    data class HostRequest(val roomCode:String,val playerName:String,val romUri:Uri,
        val game:String,val players:Int,val guestBoot:String="cartridge",val sdkAdapter:String="auto",
        val title:String="Nintendo DS")
    /** Two independently signed epochs: persistent lobby and one inner game.
     * Invitations are in seat order, including P1. No URLs select an endpoint. */
    data class HostPlan(val generation:Long,val lobbyInvitations:List<String>,val gameInvitations:List<String>)
    interface HostAccess {
        /** Blocking worker calls, bounded/cancellable by the application's adapter. */
        fun prepare(romSha256:String,romBytes:Long):HostPlan
        fun gatewayTicket(generation:Long,room:String,seat:Int,role:String,expiresAtUnixMs:Long):String
        /** Publish only after the native host has installed real server carriers. */
        fun publish(generation:Long)
        fun close()
    }
    internal data class HostRegistration(val request:HostRequest,val access:HostAccess)
    private val hosts=mutableMapOf<String,HostRegistration>()
    @Synchronized internal fun takeHost(id:String?)=id?.let(hosts::remove)

    @Synchronized
    fun openHost(context:Context,request:HostRequest,access:HostAccess,activityOptions:android.os.Bundle?=null,
                 videoGame:String?=null):LaunchResult {
        val parsed=GuestRequest.parse("0000",request.playerName) ?: return LaunchResult.InvalidRequest
        val hostCode=request.roomCode.trim().uppercase(java.util.Locale.ROOT)
        if(request.roomCode.any {it.code>127}||!Regex("[A-Z0-9-]{3,16}").matches(hostCode))return LaunchResult.InvalidRequest
        if(request.game !in (setOf("mkds","dkr") + if(BuildConfig.SDK_BLOCKS)setOf("experimental")else emptySet()) || request.players !in 2..when(request.game){"dkr"->2;else->8} ||
            request.romUri.scheme !in setOf("content","file"))return LaunchResult.InvalidRequest
        if(!com.mpds.online.RoomHlePolicy.valid(request.sdkAdapter,request.guestBoot,request.players))return LaunchResult.InvalidRequest
        if(!supported)return LaunchResult.UnsupportedDevice
        if(running.value)return LaunchResult.AlreadyRunning
        val id=UUID.randomUUID().toString()
        hosts[id]=HostRegistration(request.copy(roomCode=hostCode,playerName=parsed.playerName),access)
        closer=null;closeRequested=false;running.value=true
        return try {
            context.startActivity(Intent(context,HleGameActivity::class.java).apply {
                putExtra(EXTRA_ROOM,hostCode);putExtra(EXTRA_NAME,parsed.playerName);putExtra(EXTRA_HOST,id)
                putExtra(EXTRA_VIDEO_GAME,videoGame)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            },activityOptions);LaunchResult.Started
        } catch(_:Exception){hosts.remove(id);running.value=false;LaunchResult.Failed}
    }

    @Synchronized
    fun openGuest(context: Context, roomCode: String, playerName: String, access:GuestAccess?=null,
                  romUri:Uri?=null, title:String="Nintendo DS", sessionCode:String=roomCode, players:Int=2,
                  activityOptions:android.os.Bundle?=null, videoGame:String?=null): LaunchResult {
        if(access==null)return LaunchResult.InvalidRequest
        val request = GuestRequest.parse(roomCode, playerName) ?: return LaunchResult.InvalidRequest
        if (!supported) return LaunchResult.UnsupportedDevice
        if (running.value) return LaunchResult.AlreadyRunning
        val id=access.let {UUID.randomUUID().toString().also {id->guests[id]=GuestRegistration(it,title.take(200),sessionCode.take(16),players.coerceIn(2,8))}}
        closer=null;closeRequested=false;running.value = true
        return try {
            context.startActivity(Intent(context, HleGameActivity::class.java).apply {
                putExtra(EXTRA_ROOM, request.roomCode)
                putExtra(EXTRA_NAME, request.playerName)
                putExtra(EXTRA_VIDEO_GAME, videoGame)
                if(id!=null)putExtra(EXTRA_GUEST,id)
                if(romUri!=null&&romUri.scheme in setOf("content","file"))putExtra(EXTRA_ROM,romUri.toString())
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            },activityOptions)
            LaunchResult.Started
        } catch (_: Exception) {
            if(id!=null)guests.remove(id)
            running.value = false
            LaunchResult.Failed
        }
    }

    @Synchronized
    internal fun opened() { running.value = true }

    @Synchronized
    fun resume(context: Context): Boolean {
        if (!running.value || closeRequested) return false
        return runCatching {
            context.startActivity(Intent(context, HleGameActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            true
        }.getOrDefault(false)
    }

    /** Application/session shutdown: the activity retires the real native lease.
     * active remains true until the process death/cleanup has been confirmed. */
    @Synchronized
    fun requestClose():Boolean {
        if(!running.value)return false
        closeRequested=true;closer?.invoke();return true
    }
    @Synchronized
    internal fun attachCloser(action:()->Unit) {
        closer=action;if(closeRequested)action()
    }

    /** Called only after the asynchronous round lease has been retired. */
    @Synchronized
    internal fun retired(owner: (() -> Unit)?): Boolean {
        if(closer!==owner || RoomEngine.hasReservedLease())return false
        running.value = false;closer=null;closeRequested=false
        return true
    }
}
