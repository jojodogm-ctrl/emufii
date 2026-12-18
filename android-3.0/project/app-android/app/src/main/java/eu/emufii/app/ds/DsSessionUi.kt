package eu.emufii.app.ds

import android.widget.FrameLayout
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.profile.AvatarSync
import eu.emufii.app.profile.Profile
import eu.emufii.app.secondscreen.PanelStep
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.copyToClipboard
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.screens.library.coverTone
import eu.emufii.app.ui.screens.session.Seats
import eu.emufii.app.ui.screens.session.Seat
import eu.emufii.app.ui.components.ownFrame
import eu.emufii.app.profile.playerDisplayName
import eu.emufii.dshle.DsRuntimeUiState
import eu.emufii.dshle.DsRuntimePlayer
import eu.emufii.dshle.DsRuntimeAction
import com.mpds.online.R as HleResources
import java.io.File
import eu.emufii.app.ui.screens.session.SessionCard
import eu.emufii.app.ui.screens.session.SessionCardModel
import eu.emufii.app.ui.screens.session.SessionFace
import eu.emufii.app.ui.screens.session.SessionFacts
import eu.emufii.app.ui.screens.session.SessionInvite
import eu.emufii.app.ui.screens.session.SessionNotice
import eu.emufii.app.ui.screens.session.SessionNoticeCard
import eu.emufii.app.ui.screens.session.SessionRoom
import eu.emufii.app.ui.screens.session.invitableFriends
import kotlinx.coroutines.launch

/** The DS room as every other console's session: the same art, facts, seats and plate. */
@Composable
internal fun DsSessionScreen(
    session: DsSessionView,
    profile: Profile,
    leaving: Boolean,
    onLaunch: () -> Unit,
    onLeave: () -> Unit,
    preparing: Boolean = false,
    runtime: DsRuntimeUiState? = null,
    onRuntimeAction: ((DsRuntimeAction) -> Unit)? = null,
    panelWindow: FrameLayout? = null,
) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val client=remember { CoordinatorClient() }
    val rom = remember(session.rom) { session.rom?.toRom() }
    val pictures by AvatarSync.get(context).memberFiles.collectAsStateWithLifecycle()
    LaunchedEffect(session.members) { AvatarSync.get(context).syncMembers(client,session.code,session.members) }
    var status by remember(session.code) {
        mutableStateOf(if (session.spec.mode != DsTier.SILVER || session.error != null) null else
            SessionNotice(context.getString(R.string.ds_silver_cartridge_only), SessionNotice.Kind.INFO))
    }
    var face by androidx.compose.runtime.saveable.rememberSaveable(session.code) { mutableStateOf(SessionFace.Main) }
    val back={ face=if(face==SessionFace.Main)SessionFace.Leave else SessionFace.Main }
    NavBack(onBack=back)
    BackHandler(onBack=back)
    val copy={
        copyToClipboard(context,"Emufii",session.code)
        status=SessionNotice(context.getString(R.string.common_copied,session.code),SessionNotice.Kind.INFO)
    }
    val invite=SessionInvite({ invitableFriends(context,client,profile.id) }) { code,name ->
        scope.launch {
            status=client.inviteFriend(profile.id,code,session.code,profile.name).fold(
                onSuccess={ SessionNotice(context.getString(R.string.session_invite_sent,name),SessionNotice.Kind.INFO) },
                onFailure={ SessionNotice(context.getString(R.string.session_invite_failed),SessionNotice.Kind.ERROR) })
        }
    }
    NavShortcut(NavKey.X,enabled=face==SessionFace.Main) { Sfx.click(); copy() }
    NavShortcut(NavKey.Y,enabled=face==SessionFace.Main) { Sfx.click(); face=SessionFace.Invite }
    val loading = preparing || session.launching
    val step = if (runtime == null || runtime.host) PanelStep(
        label = stringResource(when {
            runtime != null -> R.string.ds_player_start
            loading && session.hasHleLobby -> R.string.ds_player_preparing
            loading -> R.string.ds_hle_starting
            session.runtimeActive -> R.string.ds_player_resume
            session.silverEnded && session.host -> R.string.ds_silver_rematch
            session.silverEnded -> R.string.ds_silver_leave_for_rematch
            session.hasHleLobby -> R.string.ds_player_prepare
            else -> R.string.session_launch_emulation
        }),
        done = false,
        enabled = !leaving && !loading && (session.error == null || session.silverEnded) && (runtime?.actionEnabled ?: true),
        onPress = if (session.silverEnded && !session.host) onLeave else onLaunch,
        busy = loading,
    ) else null
    val steps = if (runtime?.choosingSave == true && onRuntimeAction != null) {
        listOf(
            PanelStep(stringResource(HleResources.string.hle_room_save_file), done = false, enabled = !leaving,
                onPress = { onRuntimeAction(DsRuntimeAction.ChooseSave) }),
            PanelStep(stringResource(HleResources.string.hle_room_save_skip), done = false, enabled = !leaving,
                onPress = { onRuntimeAction(DsRuntimeAction.SkipSave) }),
        )
    } else listOfNotNull(step)
    val model=SessionCardModel(
        code=session.code,
        isHost=session.host,
        steps=steps,
        copyCode=copy,
        invite=invite,
        guide=null,
        connection=null,
        open={ face=it },
        leave={ if(!leaving) { face=SessionFace.Main; onLeave() } },
        status = if (runtime != null || loading && session.error == null) {
            {
                if (runtime != null) HleRoomStatus(runtime)
                else DsLaunchProgress(stringResource(HleResources.string.hle_room_checking))
            }
        } else null,
        returnToRoom=onRuntimeAction?.takeUnless { leaving }?.let { action -> { action(DsRuntimeAction.ReturnToRoom) } },
        launchTag="ds-player-start".takeIf { runtime != null && !runtime.choosingSave },
        leaveMessage=if (session.host) R.string.ds_player_close_confirm else R.string.ds_player_leave_confirm,
    )
    SessionNoticeCard(status?:session.error?.let { SessionNotice(it,SessionNotice.Kind.WARNING) },onGone={ status=null },closable=status!=null)
    val role=stringResource(if(session.host)R.string.sessions_hosting else R.string.sessions_joined)
    SessionRoom(
        rom=rom,
        title=session.title,
        facts={
            val connection = runtime?.let { stringResource(R.string.ds_player_members, it.players.count { player -> player.connected }, it.expectedPlayers) }
            val mode = if (session.hasHleLobby) stringResource(
                if (session.spec.guestBoot == "download-play") R.string.ds_hle_download_short else R.string.ds_hle_cartridge_short
            ) else Console.DS.label
            SessionFacts(listOfNotNull(role, mode, connection), region = null, ping = null)
        },
        seats={ size ->
            if (runtime != null && runtime.players.isNotEmpty()) HleRoomSeats(runtime, session, profile, pictures, size)
            else Seats(you=profile.name,yourPicture=profile.avatarFile,others=session.members.filter { it.id!=session.me&&it.id!=profile.id },
                pictures=pictures,hostName=null,arrivedId=null,onInvite=null,face=size,center=true)
        },
        card={ compact,maxHeight -> SessionCard(model,face,rom?.let { coverTone(it) },compact=compact,maxHeight=maxHeight) },
        panelWindow=panelWindow,
        reserveLauncherSpace=runtime == null,
    )
}

@Composable
private fun HleRoomStatus(runtime: DsRuntimeUiState) {
    if (!runtime.choosingSave && runtime.preparing) {
        DsLaunchProgress(runtime.message)
        return
    }
    Text(
        if (runtime.choosingSave) stringResource(HleResources.string.hle_room_save_choice)
        else runtime.message.ifBlank { stringResource(R.string.ds_player_preparing) },
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("ds-player-status"),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

internal fun DsSessionView.memberFor(player: DsRuntimePlayer) = members.singleOrNull {
    it.host == (player.seat == 1) && DsSessionManager.nativeName(it.name, spec).trimEnd() == player.name
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HleRoomSeats(
    runtime: DsRuntimeUiState,
    session: DsSessionView,
    profile: Profile,
    pictures: Map<String, File>,
    size: androidx.compose.ui.unit.Dp,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (player in runtime.players.sortedWith(compareBy({ it.seat != runtime.playerSeat }, { it.seat }))) key(player.seat) {
            val own = player.seat == runtime.playerSeat
            val member = session.memberFor(player)
            Seat(
                name = playerDisplayName(if (own) profile.name else member?.name ?: player.name),
                picture = if (own) profile.avatarFile else pictures[member?.id],
                line = stringResource(when {
                    !player.connected -> R.string.ds_player_disconnected
                    own -> R.string.session_you
                    player.seat == 1 -> R.string.finder_host
                    else -> R.string.ds_player_connected
                }),
                me = own,
                arrived = false,
                face = size,
                frame = if (own) ownFrame() else member?.frame,
            )
        }
    }
}
