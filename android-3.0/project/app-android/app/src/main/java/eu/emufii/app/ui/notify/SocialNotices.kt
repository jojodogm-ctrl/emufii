package eu.emufii.app.ui.notify

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import eu.emufii.app.R
import eu.emufii.app.network.PartyInvite
import eu.emufii.app.network.SessionInvite
import eu.emufii.app.notify.FriendEvent
import eu.emufii.app.profile.FriendCode
import eu.emufii.app.ui.FriendsPopup
import eu.emufii.discord.DiscordInvite
import eu.emufii.discord.DiscordInviteKind
import java.io.File

/** A friend came online or started a game: a finger on it opens the friends popup. */
fun friendNotice(context: Context, event: FriendEvent, picture: File?): Notice {
    val name = event.name ?: context.getString(R.string.notify_friend_unnamed)
    val who = NoticeLead.Person(name, picture)
    return when (event) {
        is FriendEvent.CameOnline -> Notice(
            title = name, text = context.getString(R.string.alert_friend_online), kind = NoticeKind.SOCIAL,
            key = "friend:${event.code}", lead = who, onTap = { FriendsPopup.show() },
        )
        is FriendEvent.StartedPlaying -> Notice(
            title = name,
            text = event.game?.let { context.getString(R.string.alert_friend_playing, it) } ?: context.getString(R.string.alert_friend_in_game),
            kind = NoticeKind.SOCIAL,
            key = "friend:${event.code}",
            lead = event.game?.let { NoticeLead.Game(it, null, who) } ?: who,
            onTap = { FriendsPopup.show() },
        )
    }
}

/** Someone's message to this player, with the person's face: a request accepted, a party invite while busy. */
fun socialNotice(text: String, who: String?, picture: File? = null, key: String? = null, onTap: (() -> Unit)? = { FriendsPopup.show() }) =
    Notice(text = text, kind = NoticeKind.SOCIAL, key = key, lead = who?.let { NoticeLead.Person(it, picture) }, onTap = onTap)

@Composable
fun SessionInviteNotice(invite: SessionInvite, picture: File?, onJoin: () -> Unit, onIgnore: () -> Unit) {
    val name = invite.name?.takeIf { it.isNotBlank() } ?: FriendCode.format(invite.from)
    val who = NoticeLead.Person(name, picture)
    StandingNotice(
        Notice(
            kicker = stringResource(R.string.invite_title),
            title = name,
            text = invite.romTitle?.let { stringResource(R.string.fp_invites_game, it) } ?: stringResource(R.string.fp_invites_session),
            kind = NoticeKind.SOCIAL,
            key = "sinv:${invite.from}:${invite.code}",
            lead = invite.romTitle?.let { NoticeLead.Game(it, invite.romTitleId, who) } ?: who,
            actions = listOf(
                NoticeAction(stringResource(R.string.invite_ignore), run = onIgnore),
                NoticeAction(stringResource(R.string.invite_join), primary = true, run = onJoin),
            ),
            onBack = onIgnore,
        )
    )
}

@Composable
fun PartyInviteNotice(invite: PartyInvite, picture: File?, joining: Boolean, error: String?, onJoin: () -> Unit, onIgnore: () -> Unit) {
    val name = invite.name?.takeIf { it.isNotBlank() } ?: FriendCode.format(invite.from)
    val line = stringResource(R.string.fp_invites_party, invite.party?.takeIf { it.isNotBlank() } ?: stringResource(R.string.fp_party))
    StandingNotice(
        Notice(
            kicker = stringResource(R.string.voice_room_title),
            title = name,
            text = if (error != null) "$line\n$error" else line,
            kind = if (error != null) NoticeKind.ERROR else NoticeKind.SOCIAL,
            key = "pinv:${invite.code}",
            lead = NoticeLead.Person(name, picture),
            actions = if (joining) listOf(NoticeAction(stringResource(R.string.voice_room_joining), primary = true, enabled = false) {})
            else listOf(
                NoticeAction(stringResource(R.string.invite_ignore), run = onIgnore),
                NoticeAction(stringResource(R.string.voice_room_accept), primary = true, run = onJoin),
            ),
            onBack = { if (!joining) onIgnore() },
        )
    )
}

@Composable
fun DiscordInviteNotice(invite: DiscordInvite, picture: File?, onAccept: () -> Unit, onLater: () -> Unit) {
    StandingNotice(
        Notice(
            kicker = "Discord",
            title = invite.senderName,
            text = stringResource(if (invite.kind == DiscordInviteKind.JOIN_REQUEST) R.string.fp_discord_join_request else R.string.fp_discord_invite),
            kind = NoticeKind.SOCIAL,
            key = "dinv:${invite.id}",
            lead = NoticeLead.Person(invite.senderName, picture, discord = true),
            actions = listOf(
                NoticeAction(stringResource(R.string.bubbles_later), run = onLater),
                NoticeAction(stringResource(R.string.bubbles_accept), primary = true, run = onAccept),
            ),
            onBack = onLater,
        )
    )
}
