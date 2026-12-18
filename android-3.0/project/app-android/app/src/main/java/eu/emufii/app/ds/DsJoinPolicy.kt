package eu.emufii.app.ds

import com.mpds.online.DsLinkEditions
import eu.emufii.app.R
import eu.emufii.app.network.OpenSession
import eu.emufii.app.network.RemoteSession
import org.json.JSONObject

internal enum class SessionJoinRoute { LEGACY, HLE, REFUSE }
internal enum class FinderJoinStatus { ALLOWED, STARTING, INCOMPATIBLE }

internal object DsJoinPolicy {
    fun route(transport: String?, spec: DsSessionSpec?, metadataPresent: Boolean): SessionJoinRoute = when {
        transport in setOf("ds-hle", "ds-local") ->
            if (spec != null && spec.transport == transport) SessionJoinRoute.HLE else SessionJoinRoute.REFUSE
        metadataPresent || spec != null -> SessionJoinRoute.REFUSE
        transport == null || transport == "wireguard" -> SessionJoinRoute.LEGACY
        else -> SessionJoinRoute.REFUSE
    }

    fun route(remote: RemoteSession): SessionJoinRoute = route(remote.transport, remote.ds, remote.dsMetadataPresent)

    fun requireLegacy(remote: RemoteSession) {
        require(route(remote) == SessionJoinRoute.LEGACY) { "Le transport de cette session est incompatible." }
    }

    suspend fun dispatch(fetch: suspend () -> Result<RemoteSession>,
        legacy: suspend (RemoteSession) -> Unit, hle: suspend (RemoteSession) -> Unit) {
        val remote = fetch().getOrThrow()
        when (route(remote)) {
            SessionJoinRoute.LEGACY -> legacy(remote)
            SessionJoinRoute.HLE -> hle(remote)
            SessionJoinRoute.REFUSE -> error("Le transport de cette session est incompatible.")
        }
    }

    fun configured(spec: DsSessionSpec?, runtime: JSONObject?, localProfileAdmitted: Boolean): Boolean {
        if (spec == null || !localProfileAdmitted || runtime?.opt("availability") != "configured") return false
        if (spec.mode == DsTier.SILVER) {
            val service = runtime.optJSONObject("service") ?: return false
            if (service.opt("protocol") != eu.emufii.dsnemul.NemulRoundRequest.WIRE_PROTOCOL ||
                spec.runtimeVersion != eu.emufii.dsnemul.NemulRoundRequest.RUNTIME_VERSION) return false
        }
        val descriptor = JSONObject(runtime.toString()).apply {
            remove("availability"); remove("ready"); remove("service")
        }
        return DsSessionSpec.parse(spec.transport, descriptor) == spec
    }

    fun finderStatus(session: OpenSession, localProfileAdmitted: Boolean): FinderJoinStatus =
        when (route(session.transport, session.ds, session.dsMetadataPresent)) {
            SessionJoinRoute.HLE -> if (configured(session.ds, session.dsRuntime, localProfileAdmitted))
                FinderJoinStatus.ALLOWED else FinderJoinStatus.INCOMPATIBLE
            SessionJoinRoute.LEGACY -> if (session.ready) FinderJoinStatus.ALLOWED else FinderJoinStatus.STARTING
            SessionJoinRoute.REFUSE -> FinderJoinStatus.INCOMPATIBLE
        }

    fun partner(spec: DsSessionSpec?): DsLinkEditions.Edition? {
        if (spec == null || spec.tier != DsTier.GOLD || spec.gameId != "experimental" || spec.guestBoot != "cartridge" ||
            spec.sdkAdapter != "auto" || spec.players != 2 || spec.instanceCount != 1) return null
        return DsLinkEditions.partner(spec.romSha256, spec.romBytes)
    }

    suspend fun <T> guestCartridge(profile: DsRuntimeProfile, spec: DsSessionSpec, rom: T?,
        isDs: (T) -> Boolean, sha256: suspend (T) -> String,
        message: (Int) -> String = { "Incompatible DS session." }): T? {
        require(DsCatalog.valid(spec, DsCatalog.Registry(mapOf(profile.romSha256 to mapOf(profile.guestBoot to profile)), false))) {
            message(R.string.ds_hle_incompatible)
        }
        val cartridge = requireNotNull(rom) { message(R.string.ds_player_local_required) }
        require(isDs(cartridge)) { message(R.string.ds_player_local_required) }
        val localSha = sha256(cartridge)
        require(localSha == spec.romSha256 || localSha == partner(spec)?.sha256) { message(R.string.flow_ds_rom_differs) }
        return cartridge
    }
}
