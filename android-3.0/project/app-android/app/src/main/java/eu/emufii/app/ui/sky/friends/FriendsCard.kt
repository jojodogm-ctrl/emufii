package eu.emufii.app.ui.sky.friends

import eu.emufii.app.ui.theme.themeColor

import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.components.scrollFade
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.profile.FriendCode
import eu.emufii.app.social.DiscordPrompt
import eu.emufii.app.social.FriendsUi
import eu.emufii.app.social.Group
import eu.emufii.app.social.PartyHeader
import eu.emufii.app.social.Person
import eu.emufii.app.social.PersonAction
import eu.emufii.app.social.PersonKind
import eu.emufii.app.social.Presence
import eu.emufii.app.social.Source
import eu.emufii.app.party.VoiceMode
import eu.emufii.discord.DiscordSocial
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.ringWindow
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.NameEntry
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.screens.session.FramedCover
import eu.emufii.app.ui.screens.session.Tnum
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Where the cursor lands on the list plate: on opening, and when a second plate folds back. */
internal enum class Spot { Party, Search, Add, List, Empty }

/** What the second plate shows; a person is kept as they were when it opened, so it never re-renders on its way out. */
internal sealed interface Second {
    data class Of(val person: Person) : Second
    data object Table : Second
    data object Add : Second
    data object Search : Second
}

internal val Second?.isKeyboard: Boolean get() = this == Second.Add || this == Second.Search

internal enum class PersonFace { Main, Games, Remove }

internal data class ListRow(val person: Person, val group: Group)

@Stable
internal class FriendsScene {
    var second by mutableStateOf<Second?>(null)
        private set
    /** The face the second plate draws, kept while it folds away. */
    var shown by mutableStateOf<Second?>(null)
        private set
    var anchor by mutableStateOf<Rect?>(null)
        private set
    var personFace by mutableStateOf(PersonFace.Main)
    var selectedKey by mutableStateOf<String?>(null)
    var lastIndex = 0
    var landSpot by mutableStateOf(Spot.List)
        private set
    var landTick by mutableIntStateOf(0)
        private set
    var query by mutableStateOf("")
    var frozen: List<Pair<String, Group>> = emptyList()
    var returnSpot = Spot.List
    val typing = NameEntry()
    var headRect: Rect? = null
    /** A new second plate, even of the same kind as the one still folding away: its faces land afresh. */
    var openTick by mutableIntStateOf(0)
        private set

    val typingFace: Boolean get() = second.isKeyboard

    fun open(face: Second, from: Rect?, back: Spot) {
        anchor = from
        personFace = PersonFace.Main
        returnSpot = back
        when (face) {
            Second.Add -> typing.start("", CODE_MAX)
            Second.Search -> typing.start(query, SEARCH_MAX)
            else -> Unit
        }
        second = face
        shown = face
        openTick++
    }

    fun close(land: Spot = returnSpot) {
        second = null
        land(land)
    }

    fun finishSearch() = close(if (frozen.isEmpty()) Spot.Search else Spot.List)

    fun back(dismiss: () -> Unit) {
        when {
            second is Second.Of && personFace != PersonFace.Main -> personFace = PersonFace.Main
            second == Second.Search -> finishSearch()
            second != null -> close()
            else -> dismiss()
        }
    }

    fun land(spot: Spot) {
        landSpot = spot
        landTick++
    }

    fun say(text: String, kind: eu.emufii.app.ui.notify.NoticeKind = eu.emufii.app.ui.notify.NoticeKind.SUCCESS, key: String = "friends") {
        eu.emufii.app.ui.notify.Notices.post(eu.emufii.app.ui.notify.Notice(text, kind = kind, key = key))
    }

    /** Opening again starts afresh: the order frozen under the cursor and the faces of the last visit are dropped. */
    fun reset(spot: Spot, key: String?) {
        second = null
        shown = null
        frozen = emptyList()
        selectedKey = key
        lastIndex = 0
        land(spot)
    }
}

private const val CODE_MAX = 20
private const val SEARCH_MAX = 30
private val SEARCH_KEY = 30.dp

/**
 * The rows in the order they are shown. While the cursor is in the list the order is frozen: people keep their place and
 * their group, new ones appear after their neighbour, and the fresh order is applied once the cursor leaves.
 */
internal fun arrange(fresh: List<ListRow>, frozen: List<Pair<String, Group>>, freeze: Boolean): List<ListRow> {
    if (!freeze || frozen.isEmpty()) return fresh
    val byKey = fresh.associateBy { it.person.key }
    val result = frozen.mapNotNull { (key, group) -> byKey[key]?.let { ListRow(it.person, group) } }.toMutableList()
    val placed = result.mapTo(HashSet()) { it.person.key }
    fresh.forEachIndexed { i, row ->
        if (row.person.key in placed) return@forEachIndexed
        val before = fresh.getOrNull(i - 1)?.person?.key
        val at = before?.let { key -> result.indexOfFirst { it.person.key == key } }?.takeIf { it >= 0 }?.plus(1) ?: 0
        result.add(at, row)
        placed += row.person.key
    }
    return result
}

internal fun matches(person: Person, query: String): Boolean {
    val words = query.trim().lowercase().split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return true
    val hay = listOfNotNull(person.name, person.friendCode, person.game?.title, person.lastGame?.title).joinToString(" ").lowercase()
    return words.all { it in hay }
}

/** A request answered becomes a friend row under another key: the cursor goes with them. */
internal fun aliasOf(key: String): String? = when {
    key.startsWith("req:") -> "f:" + key.removePrefix("req:")
    else -> null
}

internal class PeopleOwner(private val state: LazyListState, private val scope: CoroutineScope) : NavOwner() {
    var count = 0
    var selected by mutableIntStateOf(0)
    var onSelect: (Int) -> Unit = {}
    var onActivate: () -> Unit = {}
    var marginPx = 0f

    override fun move(dir: NavDir): Boolean {
        if (dir == NavDir.Left || dir == NavDir.Right) return false
        val next = selected + if (dir == NavDir.Up) -1 else 1
        if (next !in 0 until count) return false
        jump(next)
        return true
    }

    fun jump(index: Int) {
        selected = index
        onSelect(index)
        scope.launch { reveal(index) }
    }

    private suspend fun reveal(index: Int) {
        if (index == 0) {
            state.animateScrollToItem(0)
            return
        }
        var info = state.layoutInfo
        var item = info.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null) {
            val ahead = index > (info.visibleItemsInfo.lastOrNull()?.index ?: 0)
            state.scrollToItem(index)
            info = state.layoutInfo
            item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
            if (ahead) state.scrollBy(item.offset + item.size - (info.viewportEndOffset - marginPx))
            else state.scrollBy(-marginPx)
            return
        }
        val start = info.viewportStartOffset + marginPx
        val end = info.viewportEndOffset - marginPx
        val delta = when {
            item.offset < start -> item.offset - start
            item.offset + item.size > end -> item.offset + item.size - end
            else -> 0f
        }
        if (delta != 0f) state.animateScrollBy(delta)
    }

    override fun origin(): Rect? {
        itemRect(selected)?.let { return it }
        val box = containerBounds() ?: return null
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == selected } ?: return null
        val at = item.offset - state.layoutInfo.viewportStartOffset
        return Rect(box.left, box.top + at, box.right, box.top + at + item.size)
    }

    override fun enter(from: Rect?, dir: NavDir?) {
        if (count == 0) return
        if (dir == NavDir.Down) {
            if (selected != 0) jump(0)
            return
        }
        if (dir == NavDir.Up) {
            if (selected != count - 1) jump(count - 1)
            return
        }
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.isEmpty() || visible.any { it.index == selected } || from == null) return
        val box = containerBounds() ?: return
        val nearest = visible.minBy { abs(box.top + it.offset + it.size / 2f - from.center.y) }
        jump(nearest.index)
    }

    override val cursorKey: Any get() = selected

    override fun activate(): Boolean {
        onActivate()
        return true
    }
}

/** The list plate's content: title, the party's head (or the way to make one), then everyone in groups. */
@Composable
internal fun ColumnScope.FriendsCard(
    scene: FriendsScene,
    ui: FriendsUi,
    rows: List<ListRow>,
    owner: PeopleOwner,
    listState: LazyListState,
    library: List<Rom>,
    live: Boolean,
    loading: Boolean,
    talk: State<Float>,
    headIn: () -> Float,
    listIn: () -> Float,
    onHead: (Rect?) -> Unit,
    onCreate: () -> Unit,
    onLinkDiscord: () -> Unit,
    onCopyCode: () -> Unit,
    onShare: () -> Unit,
    onSearch: (Rect?) -> Unit,
    onAdd: (Rect?) -> Unit,
    onMic: () -> Unit,
    onSound: () -> Unit,
    onOpen: (Person, Rect?) -> Unit,
    onAccept: (Person) -> Unit,
    onDecline: (Person) -> Unit,
    behind: Boolean,
    backLabel: String,
    maxHeader: Dp?,
) {
    val spot = scene.landSpot
    val tick = scene.landTick
    val party = ui.party
    val friends = ui.people.count { it.kind == PersonKind.FRIEND }
    val empty = !loading && rows.isEmpty() && scene.query.isBlank()
    val body = when {
        empty -> Modifier.weight(1f).fadingScroll()
        maxHeader != null -> Modifier.heightIn(max = maxHeader).fadingScroll()
        else -> Modifier
    }
    Column(
        body.fillMaxWidth().graphicsLayer {
            val c = headIn()
            alpha = c
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            translationY = (1f - c) * 10.dp.toPx()
        },
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TitleRow(friends, ui, scene.query, live, spot, onSearch, onAdd)
        if (party != null) {
            PartyHead(party, live, spot == Spot.Party, tick, talk, scene, onHead, onMic, onSound)
            ui.discord.prompt?.let { DiscordLine(it, live, onLinkDiscord) }
        } else if (!loading) {
            CreateWell(false, live, spot == Spot.Party, tick, onCreate)
            ui.discord.prompt?.let { DiscordLine(it, live, onLinkDiscord) }
            CodeField(ui.myFriendCode, live, onCopyCode)
        }
        if (empty) NobodyYet(live, spot == Spot.Empty, onAdd, onShare)
    }
    if (!empty) Box(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .padding(top = 4.dp)
            .graphicsLayer {
                val c = listIn()
                alpha = c
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                translationY = (1f - c) * 10.dp.toPx()
            }
    ) {
        when {
            loading -> Unit
            rows.isNotEmpty() -> PeopleList(scene, rows, owner, listState, library, live, spot == Spot.List, tick, onOpen, onAccept, onDecline)
            else -> Text(
                stringResource(R.string.social_nobody_matches, scene.query.trim()),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp)
            )
        }
    }
    Spacer(Modifier.height(eu.emufii.app.ui.nav.RING_ROOM))
    FooterSlot(ui, rows, owner, behind, backLabel)
}

@Composable
private fun TitleRow(friends: Int, ui: FriendsUi, query: String, live: Boolean, spot: Spot, onSearch: (Rect?) -> Unit, onAdd: (Rect?) -> Unit) {
    var at by remember { mutableStateOf<Rect?>(null) }
    var addAt by remember { mutableStateOf<Rect?>(null) }
    val searching = query.isNotBlank()
    val search = stringResource(R.string.social_search_friends)
    val add = stringResource(R.string.friends_add)
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(stringResource(R.string.friends_title), fontSize = 17.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        Box(Modifier.size(3.dp).clip(CircleShape).background(themeColor("sky.friends.background", 0xFF6F6884)))
        Text("$friends", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, style = Tnum)
        if (!searching && ui.discord.linked && !ui.discord.available) {
            val ink = MaterialTheme.colorScheme.onSurfaceVariant
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)
            ) {
                DiscordMark(ink, 12.dp)
                Text(stringResource(R.string.discord_friends), fontSize = 11.sp, color = ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(
                    if (DiscordSocial.bundled) stringResource(R.string.settings_state_off)
                    else stringResource(R.string.onb_consoles_missing, "SDK"),
                    modifier = Modifier.clip(CircleShape).background(ink.copy(alpha = 0.1f)).padding(horizontal = 6.dp, vertical = 2.dp),
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1
                )
            }
        } else if (!searching) Spacer(Modifier.weight(1f))
        if (ui.discord.linked && ui.discord.available) {
            Row(
                Modifier.clip(CircleShape).background(accentUi().copy(alpha = 0.12f)).padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DiscordMark(accentUi(), 12.dp)
                Text(stringResource(R.string.fp_linked), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = accentUi())
            }
        }
        Row(
            Modifier
                .height(SEARCH_KEY)
                .then(if (searching) Modifier.weight(1f) else Modifier.width(SEARCH_KEY))
                .onGloballyPositioned { at = it.boundsInRoot() }
                .semantics { contentDescription = search }
                .skyTap(CircleShape, enabled = live, preferred = spot == Spot.Search, name = search.takeUnless { searching }) { onSearch(at) }
                .background(wellInk())
                .padding(horizontal = if (searching) 10.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
        ) {
            Canvas(Modifier.size(14.dp)) { Glyphs.lens(this, themeColor("sky.friends.search-glyph", 0xFF8C86A0)) }
            if (searching) {
                Text(query.trim(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
        }
        // X's plate for a finger: with a list, nothing else on the plate leads to it.
        Box(
            Modifier
                .size(SEARCH_KEY)
                .onGloballyPositioned { addAt = it.boundsInRoot() }
                .semantics { contentDescription = add }
                .skyTap(CircleShape, enabled = live, preferred = spot == Spot.Add, name = add) { onAdd(addAt) }
                .background(wellInk()),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(15.dp)) { Glyphs.personPlus(this, themeColor("sky.friends.add-glyph", 0xFF8C86A0)) }
        }
    }
}

@Composable
private fun PartyHead(
    party: PartyHeader,
    live: Boolean,
    preferred: Boolean,
    tick: Int,
    talk: State<Float>,
    scene: FriendsScene,
    onHead: (Rect?) -> Unit,
    onMic: () -> Unit,
    onSound: () -> Unit,
) {
    val shape = RowShape
    val green = presenceInk(Presence.PLAYING)
    val talking = party.members.filter { it.speaking }
    val sub = listOfNotNull(
        when (party.voice?.mode) {
            null -> stringResource(R.string.fp_no_voice)
            VoiceMode.DISCORD -> stringResource(R.string.bubbles_on_discord)
            VoiceMode.NONE -> stringResource(R.string.bubbles_no_voice)
            VoiceMode.EMUFII -> null
        },
        talking.firstOrNull()?.let { stringResource(R.string.fp_talking, it.name) },
        party.games.firstOrNull()?.let { stringResource(R.string.fp_proposed, it.title) },
    ).joinToString(" · ").ifBlank { party.members.filter { !it.isMe }.joinToString(", ") { it.name }.ifBlank { stringResource(R.string.fp_party_alone) } }
    run {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .onGloballyPositioned { scene.headRect = it.boundsInRoot() }
                .skyTap(shape, enabled = live, preferred = preferred, ringMax = 6.dp) { onHead(scene.headRect) }
                .background(wellInk())
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.width((30 + 22 * (party.members.take(3).size - 1).coerceAtLeast(0)).dp)) {
                party.members.take(3).forEachIndexed { i, m ->
                    // The first heads on top: each one's voice badge sits on the next one's side.
                    SeatFace(m, 30.dp, talk, Modifier.offset(x = (22 * i).dp).zIndex(3f - i))
                }
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        if (party.voice == null) stringResource(R.string.fp_party) else stringResource(R.string.fp_your_party),
                        fontSize = 14.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1
                    )
                    Text("· ${party.members.size} / $PARTY_MAX", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, style = Tnum)
                }
                // Who is talking changes by the second: the line crosses into the next one instead of jumping.
                val lit = talking.isNotEmpty() || party.games.isNotEmpty()
                androidx.compose.animation.Crossfade(sub to lit, animationSpec = tween(SUB_SWAP_MS), label = "party-sub") { (line, on) ->
                    Text(line, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = if (on) green else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val voice = party.voice
            if (voice != null && voice.inPartyCall) {
                RoundKey(lit = !voice.micMuted, onClick = onMic) { c -> (if (voice.micMuted) Glyphs.micOff else Glyphs.mic)(this, c) }
                RoundKey(lit = false, onClick = onSound) { c -> (if (voice.soundMuted) Glyphs.phonesOff else Glyphs.phones)(this, c) }
            }
        }
    }
}

internal const val PARTY_MAX = 16
private const val SUB_SWAP_MS = 200

@Composable
private fun DiscordLine(prompt: DiscordPrompt, live: Boolean, onLink: () -> Unit) {
    val (label, detail) = when (prompt) {
        DiscordPrompt.LINK -> R.string.discord_link to R.string.fp_link_discord_sub
        DiscordPrompt.AUTHORIZE -> R.string.fp_discord_authorize to R.string.fp_discord_consent_note
        DiscordPrompt.ACTIVATE_DEVICE -> R.string.device_use_here to R.string.fp_discord_device_note
        DiscordPrompt.RETRY -> R.string.fp_discord_reconnect to R.string.fp_discord_lost
        DiscordPrompt.CONNECTING -> R.string.discord_social_title to R.string.fp_discord_connecting
        DiscordPrompt.SERVER_UNSUPPORTED -> R.string.discord_social_title to R.string.fp_discord_server_note
        DiscordPrompt.SERVER_MISCONFIGURED -> R.string.discord_social_title to R.string.discord_server_config
        DiscordPrompt.OFFLINE -> R.string.discord_social_title to R.string.online_flow_off
    }
    CardLine(stringResource(label), Glyphs.people, onLink, enabled = live, blocked = !prompt.actionable,
        sub = stringResource(detail), value = if (prompt.actionable) "" else null)
}

@Composable
private fun CreateWell(voice: Boolean, live: Boolean, preferred: Boolean, tick: Int, onCreate: () -> Unit) {
    run {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .skyTap(RowShape, enabled = live, preferred = preferred, ringMax = 6.dp, onClick = onCreate)
                .background(wellInk())
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val on = onAccentUi()
            Box(Modifier.size(34.dp).clip(CircleShape).background(accentUi()), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(16.dp)) { Glyphs.plus(this, on) }
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.fp_create_party), fontSize = 14.5.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    stringResource(if (voice) R.string.fp_create_party_sub else R.string.fp_create_party_sub_quiet),
                    fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodeField(code: String, live: Boolean, onCopy: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 38.dp)
            .skyTap(RowShape, enabled = live && code.isNotBlank(), onClick = onCopy)
            .background(wellInk())
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.social_your_code).uppercase(), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (code.isNotBlank()) Text(FriendCode.format(code), fontSize = 14.sp, fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface, style = Tnum)
        }
        Canvas(Modifier.size(15.dp)) { Glyphs.copy(this, themeColor("sky.friends.copy-glyph", 0xFF8C86A0)) }
    }
}

@Composable
private fun PeopleList(
    scene: FriendsScene,
    rows: List<ListRow>,
    owner: PeopleOwner,
    listState: LazyListState,
    library: List<Rom>,
    live: Boolean,
    preferred: Boolean,
    tick: Int,
    onOpen: (Person, Rect?) -> Unit,
    onAccept: (Person) -> Unit,
    onDecline: (Person) -> Unit,
) {
    val counts = remember(rows) { rows.groupingBy { it.group }.eachCount() }
    val cursorOn = owner.focused
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = eu.emufii.app.ui.nav.RING_ROOM, bottom = 6.dp + eu.emufii.app.ui.nav.RING_ROOM),
        modifier = Modifier
            .fillMaxWidth()
            .ringWindow()
            .scrollFade(listState)
            .navTarget(owner = owner, preferred = preferred, enabled = live, shape = RowShape)
    ) {
        itemsIndexed(rows, key = { _, r -> r.person.key }) { i, row ->
            Column(Modifier.fillMaxWidth()) {
                if (i == 0 || rows[i - 1].group != row.group) {
                    GroupCaption(groupLabel(row.group), counts[row.group] ?: 0, live = row.group == Group.PLAYING, discord = row.group == Group.DISCORD)
                }
                PersonRow(
                    row.person,
                    inDiscordGroup = row.group == Group.DISCORD,
                    cursor = cursorOn && owner.selected == i,
                    well = row.group == Group.FOR_YOU,
                    library = library,
                    modifier = Modifier.navItem(owner, i),
                    onTap = {
                        owner.jump(i)
                        onOpen(row.person, owner.itemRect(i))
                    },
                    onAccept = { onAccept(row.person) },
                    onDecline = { onDecline(row.person) },
                )
            }
        }
    }
}

@Composable
internal fun groupLabel(group: Group): String = stringResource(
    when (group) {
        Group.FOR_YOU -> R.string.fp_group_for_you
        Group.IN_YOUR_PARTY -> R.string.fp_group_party
        Group.PLAYING -> R.string.fp_group_playing
        Group.ONLINE -> R.string.fp_group_online
        Group.AWAY -> R.string.fp_group_away
        Group.DISCORD -> R.string.fp_group_discord
    }
)

@Composable
private fun PersonRow(
    p: Person,
    inDiscordGroup: Boolean,
    cursor: Boolean,
    well: Boolean,
    library: List<Rom>,
    modifier: Modifier,
    onTap: () -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val green = presenceInk(Presence.PLAYING)
    val accent = accentUi()
    Row(
        modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .clip(RowShape)
            .then(if (well) Modifier.background(wellInk()) else Modifier)
            .then(touchOnly(onTap))
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Face(p.name, p.avatar, 34.dp, p.presence.takeIf { p.kind == PersonKind.FRIEND }, frame = p.profileFrame())
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(p.name, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                // A friend who is both shows both marks; in the Discord group its caption says it already.
                if (Source.EMUFII in p.sources && Source.DISCORD in p.sources) Canvas(Modifier.size(12.dp)) { Glyphs.pad(this, secondary.copy(alpha = 0.8f)) }
                if (Source.DISCORD in p.sources && !inDiscordGroup) DiscordMark(secondary.copy(alpha = 0.8f), 12.dp)
            }
            Text(
                personLine(p),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (p.presence == Presence.PLAYING && p.kind == PersonKind.FRIEND) green else secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        when {
            PersonAction.ACCEPT in p.actions -> {
                RoundKey(lit = true, onClick = onAccept, size = 28.dp) { c -> Glyphs.check(this, c) }
                RoundKey(lit = false, onClick = onDecline, size = 28.dp) { c -> Glyphs.cross(this, c) }
            }
            p.invited -> Text(stringResource(R.string.fp_invited), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = accent)
            else -> {
                val rom = if (p.presence == Presence.PLAYING) gameRom(library, p.game) else null
                val invite = PersonAction.INVITE_TO_PARTY in p.actions
                if (rom != null || invite) InviteOrGame(cursor && invite, invite, rom)
            }
        }
    }
}

/** The game a friend plays and the invite hint share the row's end: the cursor crosses one into the other. */
@Composable
private fun InviteOrGame(hinted: Boolean, invite: Boolean, rom: Rom?) {
    val moving = eu.emufii.app.ui.rememberAnimationsEnabled()
    val k by androidx.compose.animation.core.animateFloatAsState(
        if (hinted) 1f else 0f,
        if (moving) tween(HINT_SWAP_MS, easing = androidx.compose.animation.core.LinearEasing) else androidx.compose.animation.core.snap(),
        label = "invite-or-game"
    )
    Box(contentAlignment = Alignment.CenterEnd) {
        if (rom != null) Box(Modifier.graphicsLayer { alpha = 1f - k }) { FramedCover(rom, rom.displayName, 34.dp, corner = 5.dp) }
        if (invite) Box(Modifier.graphicsLayer { alpha = k }) { RowHint("Y", stringResource(R.string.fp_invite)) }
    }
}

private const val HINT_SWAP_MS = 180

@Composable
private fun NobodyYet(live: Boolean, preferred: Boolean, onAdd: (Rect?) -> Unit, onShare: () -> Unit) {
    var at by remember { mutableStateOf<Rect?>(null) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.friends_none_body),
            fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Box(Modifier.onGloballyPositioned { at = it.boundsInRoot() }) {
            CardLine(stringResource(R.string.friends_add), Glyphs.personPlus, { onAdd(at) }, enabled = live, preferred = preferred)
        }
        CardLine(stringResource(R.string.friends_share), Glyphs.share, onShare, enabled = live)
    }
}

/** The key hints: nothing above them moves. */
@Composable
private fun FooterSlot(ui: FriendsUi, rows: List<ListRow>, owner: PeopleOwner, behind: Boolean, backLabel: String) {
    // Dimmed under a second plate, the hints stay as they were: the cursor leaving the list and coming back rewrote
    // them, and the centred row shifted with every change.
    val kept = remember { arrayOfNulls<List<Pair<String, String>>>(1) }
    Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
        val person = rows.getOrNull(owner.selected)?.person?.takeIf { owner.focused }
        val invite = person != null && PersonAction.INVITE_TO_PARTY in person.actions && !person.invited
        val fresh = buildList {
            add("A" to stringResource(if (person != null) R.string.fp_hint_open else R.string.panel_hint_choose))
            if (invite) add("Y" to stringResource(R.string.fp_invite))
            if (ui.party?.voice?.inPartyCall == true) add("L3" to stringResource(R.string.fp_hint_mic)) else add("X" to stringResource(R.string.fp_hint_add))
            add("B" to backLabel)
        }
        val hints = kept[0]?.takeIf { behind } ?: fresh.also { kept[0] = it }
        PopupFooter(*hints.toTypedArray(), labelColor = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun rememberRowMargin(): Float = with(LocalDensity.current) { (ROW_HEIGHT * 0.8f).toPx() }
