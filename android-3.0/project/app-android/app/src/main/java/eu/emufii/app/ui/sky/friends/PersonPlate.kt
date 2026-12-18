package eu.emufii.app.ui.sky.friends

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.compat.LocalCompatDb
import eu.emufii.app.library.Rom
import eu.emufii.app.profile.FriendCode
import eu.emufii.app.social.GameRef
import eu.emufii.app.social.Person
import eu.emufii.app.social.PersonAction
import eu.emufii.app.social.PersonKind
import eu.emufii.app.social.Presence
import eu.emufii.app.social.Source
import eu.emufii.app.ui.components.skeleton
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.screens.session.FramedCover
import eu.emufii.app.ui.screens.session.Tnum

/** One person, grown out of their row: what they are doing, then everything that can be done with them. */
@Composable
internal fun ColumnScope.PersonPlate(
    person: Person,
    face: PersonFace,
    library: List<Rom>,
    live: Boolean,
    onJoin: () -> Unit,
    onRequestJoin: () -> Unit,
    onInvite: () -> Unit,
    onHostPick: () -> Unit,
    onHost: (Rom) -> Unit,
    onRemoveAsk: () -> Unit,
    onRemove: () -> Unit,
    onBackToMain: () -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    NavLanding(face)
    if (face == PersonFace.Main) PersonBanner(person.friendCode)
    PersonHead(person)
    when (face) {
        PersonFace.Main -> MainFace(person, library, live, onJoin, onRequestJoin, onInvite, onHostPick, onRemoveAsk, onAccept, onDecline)
        PersonFace.Games -> GamesFace(person, library, live, onHost)
        PersonFace.Remove -> RemoveFace(person, live, onRemove, onBackToMain)
    }
}

@Composable
private fun PersonHead(person: Person) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().padding(start = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Face(
            person.name, person.avatar, 42.dp, person.presence.takeIf { person.kind == PersonKind.FRIEND },
            frame = person.profileFrame(), animate = true
        )
        Column(Modifier.weight(1f)) {
            Text(person.name, fontSize = 19.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val code = person.friendCode?.let(FriendCode::format)
            Text(
                code ?: stringResource(if (person.discordOnly) R.string.fp_discord_friend else R.string.fp_in_your_party),
                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = secondary, style = Tnum, maxLines = 1
            )
        }
        if (Source.EMUFII in person.sources) SourceChip { c -> Glyphs.pad(this, c) }
        if (Source.DISCORD in person.sources) Box(
            Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)),
            contentAlignment = Alignment.Center
        ) { DiscordMark(secondary, 14.dp) }
    }
}

/** A friend's banner across the plate, fetched when the plate opens; the GIF only from a Spark+ friend, the still until it comes. */
@Composable
private fun PersonBanner(code: String?) {
    if (code == null) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val sync = androidx.compose.runtime.remember { eu.emufii.app.profile.ProfileSync.get(context) }
    val stills by sync.friendBanners.collectAsStateWithLifecycle()
    val gifs by sync.friendAnimatedBanners.collectAsStateWithLifecycle()
    val still = stills[code] ?: return
    val gif = gifs[code]
    val client = androidx.compose.runtime.remember { eu.emufii.app.network.CoordinatorClient() }
    var tried by androidx.compose.runtime.remember(code, still) { androidx.compose.runtime.mutableStateOf(false) }
    val file by androidx.compose.runtime.produceState(sync.cachedFriendBanner(code, gif != null) ?: sync.cachedFriendBanner(code, false), code, still, gif) {
        if (value == null) value = sync.friendBanner(client, code, false)
        tried = true
        if (gif != null) sync.friendBanner(client, code, true)?.let { value = it }
    }
    if (file == null && tried) return
    // The banner exists and its size is known: a placeholder holds its place during the first fetch, the plate does not grow.
    val sheen = eu.emufii.app.ui.components.rememberSkeletonSheen()
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        val height = minOf(maxWidth / 3, BANNER_MAX_HEIGHT)
        val frame = androidx.compose.ui.unit.DpSize(maxWidth, height)
        val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
        androidx.compose.animation.Crossfade(file, label = "person-banner") { shown ->
            if (shown == null) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(height).skeleton(sheen, shape))
            } else {
                eu.emufii.app.ui.sky.BannerArt(shown, frame, Modifier.fillMaxWidth().height(height).clip(shape))
            }
        }
    }
}

private val BANNER_MAX_HEIGHT = 104.dp

@Composable
private fun SourceChip(glyph: androidx.compose.ui.graphics.drawscope.DrawScope.(androidx.compose.ui.graphics.Color) -> Unit) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.size(15.dp)) { glyph(secondary) }
    }
}

@Composable
private fun MainFace(
    person: Person,
    library: List<Rom>,
    live: Boolean,
    onJoin: () -> Unit,
    onRequestJoin: () -> Unit,
    onInvite: () -> Unit,
    onHostPick: () -> Unit,
    onRemoveAsk: () -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    NowWell(person, library)
    val actions = person.actions
    var first = true
    fun lead(): Boolean = first.also { first = false }
    if (PersonAction.ACCEPT in actions) {
        CardLine(acceptLabel(person), Glyphs.check, onAccept, enabled = live, preferred = lead())
    }
    if (PersonAction.DECLINE in actions) {
        CardLine(stringResource(R.string.friend_request_decline), Glyphs.cross, onDecline, enabled = live, plain = true, preferred = lead())
    }
    if (PersonAction.JOIN in actions) {
        CardLine(stringResource(R.string.social_join_named, person.name), Glyphs.play, onJoin, enabled = live, preferred = lead())
    }
    if (PersonAction.REQUEST_TO_JOIN in actions) {
        CardLine(stringResource(R.string.fp_request_join), Glyphs.enter, onRequestJoin, enabled = live, preferred = lead(), sub = stringResource(R.string.fp_request_join_sub))
    }
    if (PersonAction.INVITE_TO_PARTY in actions || person.invited) {
        CardLine(
            stringResource(if (person.invited) R.string.fp_invited else R.string.fp_invite_party),
            Glyphs.people,
            onInvite,
            enabled = live,
            blocked = person.invited,
            preferred = !person.invited && lead(),
        )
    }
    if (PersonAction.HOST_AND_INVITE in actions) {
        CardLine(stringResource(R.string.fp_host_invite), Glyphs.pad, onHostPick, enabled = live, preferred = lead(), value = "")
    }
    if (PersonAction.REMOVE_FRIEND in actions) {
        CardLine(stringResource(R.string.fp_remove_friend), Glyphs.bin, onRemoveAsk, enabled = live, danger = true, preferred = lead())
    }
    if (actions.isEmpty() && !person.invited) {
        Text(
            stringResource(R.string.fp_nothing_to_do),
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(6.dp)
        )
    }
}

@Composable
private fun acceptLabel(person: Person): String = stringResource(
    when (person.kind) {
        PersonKind.SESSION_INVITE -> R.string.fp_accept_join
        PersonKind.PARTY_INVITE -> R.string.fp_accept_party
        else -> R.string.friend_request_accept
    }
)

/** The game they are in, or played last: the cover, whether it is in the library, and if not that it cannot be played. */
@Composable
private fun NowWell(person: Person, library: List<Rom>) {
    val game: GameRef = person.game ?: person.lastGame ?: return
    val rom = gameRom(library, game)
    val live = person.game != null
    val green = presenceInk(Presence.PLAYING)
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().background(wellInk(), RowShape).padding(9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FramedCover(rom, game.title, 56.dp, corner = 6.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                when {
                    person.kind == PersonKind.SESSION_INVITE -> stringResource(R.string.fp_invites_you)
                    person.sessionCode != null -> stringResource(R.string.social_in_a_session)
                    live -> stringResource(R.string.friends_playing_now)
                    else -> stringResource(R.string.social_last_played, agoOf(person.lastPlayedAt ?: 0L) ?: stringResource(R.string.social_recently))
                }.uppercase(),
                fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp, color = if (live) green else secondary
            )
            Text(game.title, fontSize = 15.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val facts = listOfNotNull(
                rom?.console?.label,
                person.players.takeIf { live && it > 0 }?.let { stringResource(R.string.fp_players, it) },
                person.sessionCode?.let { stringResource(R.string.fp_code, it) },
            ).joinToString(" · ")
            if (facts.isNotBlank()) Text(facts, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = secondary, maxLines = 1, style = Tnum)
            Text(
                stringResource(if (rom != null) R.string.social_in_library else R.string.fp_lack_game),
                fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = if (rom != null) green else secondary, maxLines = 1
            )
        }
    }
}

/** Host one of your games and invite them: their game first when you have it, never a game marked broken. */
@Composable
private fun GamesFace(person: Person, library: List<Rom>, live: Boolean, onHost: (Rom) -> Unit) {
    val db = LocalCompatDb.current
    val theirs = gameRom(library, person.game ?: person.lastGame)
    val games = (listOfNotNull(theirs) + library.filter { it != theirs }).filter { !db.isBroken(it) }.take(GAMES_SHOWN)
    Text(
        stringResource(R.string.fp_host_invite_title, person.name).uppercase(),
        fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.9.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f), modifier = Modifier.padding(start = 6.dp, top = 2.dp)
    )
    if (games.isEmpty()) {
        Text(stringResource(R.string.fp_no_games), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(6.dp))
        return
    }
    games.forEachIndexed { i, rom ->
        CardLine(rom.displayName, Glyphs.play, { onHost(rom) }, enabled = live, preferred = i == 0, sub = rom.console.label)
    }
}

@Composable
private fun RemoveFace(person: Person, live: Boolean, onRemove: () -> Unit, onCancel: () -> Unit) {
    Text(
        stringResource(R.string.friends_remove_confirm, person.name),
        fontSize = 15.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 6.dp)
    )
    Text(
        stringResource(R.string.friends_remove_body, person.name),
        fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
    )
    CardLine(stringResource(R.string.friends_cancel), Glyphs.cross, onCancel, enabled = live, plain = true, preferred = true)
    CardLine(stringResource(R.string.friends_remove), Glyphs.bin, onRemove, enabled = live, danger = true)
}

private const val GAMES_SHOWN = 6
