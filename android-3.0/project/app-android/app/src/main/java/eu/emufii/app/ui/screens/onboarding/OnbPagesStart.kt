package eu.emufii.app.ui.screens.onboarding

import android.app.Activity
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.profile.DiscordAccount
import eu.emufii.app.profile.Profile
import eu.emufii.app.settings.AppLanguage
import eu.emufii.app.settings.AppTheme
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.components.Avatar
import eu.emufii.app.ui.components.Optional
import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.components.rememberSkeletonSheen
import eu.emufii.app.ui.components.skeleton
import eu.emufii.app.ui.components.skeletonStage
import eu.emufii.app.ui.controlRing
import eu.emufii.app.ui.screens.ConfirmCode
import eu.emufii.app.ui.screens.DiscordGlyph
import eu.emufii.app.ui.screens.failureText
import eu.emufii.app.ui.screens.openDiscord
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.ink
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.CardShape
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.hairline
import eu.emufii.app.ui.theme.plate
import eu.emufii.app.ui.theme.Lift
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState

@Composable
internal fun WelcomePage(s: OnbState, nav: OnbNav) {
    val language by s.settings.language.collectAsStateWithLifecycle()
    val theme by s.settings.theme.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val moving = eu.emufii.app.ui.rememberAnimationsEnabled()
    val upright = LocalSkyLayout.current.isCompact
    // Scrolls once taller than the plate: the Thor's room less a few dp (a 3-button bar, a small 16:9 at a lower
    // density) squeezed Start to 30 dp and cut its label.
    Column(
        Modifier.fillMaxSize().fadingScroll().padding(horizontal = 32.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            LogoMark(64.dp)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.onb_welcome_title), fontSize = 30.sp, lineHeight = 33.sp, letterSpacing = (-0.5).sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
                BodyText(stringResource(R.string.onb_welcome_body), size = 15.sp)
            }
        }
        Spacer(Modifier.height(20.dp))
        val inside = if (eu.emufii.app.ds.DsCatalog.enabled &&
            (eu.emufii.dshle.DsHleRuntime.supported || eu.emufii.dsnemul.DsNemulRuntime.supported)
        ) stringResource(R.string.onb_welcome_inside_ds, stringResource(R.string.console_sheet_mode).lowercase())
        else stringResource(R.string.onb_welcome_inside)
        if (upright) Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            WelcomePoint(OnbGlyph.Box.mark, inside, Modifier.fillMaxWidth())
            WelcomePoint(Mark.of(SettingGlyph.Gamepad), stringResource(R.string.onb_welcome_outside), Modifier.fillMaxWidth())
        } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            WelcomePoint(OnbGlyph.Box.mark, inside, Modifier.weight(1f))
            WelcomePoint(Mark.of(SettingGlyph.Gamepad), stringResource(R.string.onb_welcome_outside), Modifier.weight(1f))
        }
        Spacer(Modifier.height(22.dp))
        ChoiceRow(stringResource(R.string.onb_welcome_language), upright) {
            AppLanguage.entries.forEach { option ->
                val label = when (option) {
                    AppLanguage.SYSTEM -> stringResource(R.string.onb_lang_system)
                    AppLanguage.FRENCH -> "Français"
                    AppLanguage.ENGLISH -> "English"
                }
                Segment(label, option == language, s.prefer("lang-${option.name}", false)) {
                    if (option == language) return@Segment
                    s.returnTo = "lang-${option.name}"
                    // Android 12 has no per-app language: there the activity restarts on the stored tag.
                    val activity = context as? Activity
                    if (activity != null) eu.emufii.app.ui.ScreenFade.language(activity, moving, s.settings, option)
                    else s.settings.setLanguage(option)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        ChoiceRow(stringResource(R.string.onb_welcome_theme), upright) {
            AppTheme.entries.forEach { option ->
                Segment(stringResource(shortThemeLabel(option)), option == theme, s.prefer("theme-${option.name}", false)) {
                    if (option == theme) return@Segment
                    s.returnTo = "theme-${option.name}"
                    s.settings.setTheme(option)
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            PagePrimary(OnbPage.WELCOME, s, stringResource(R.string.onb_start), large = true) { nav.next() }
        }
    }
}

@Composable
private fun ChoiceRow(label: String, upright: Boolean, segments: @Composable RowScope.() -> Unit) {
    // Upright, the label goes above: beside it, four choices had 55 dp each.
    if (upright) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Caps(label)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = segments)
    } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Caps(label, Modifier.width(78.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), content = segments)
    }
}

@Composable
private fun WelcomePoint(mark: Mark, text: String, modifier: Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(18.dp)).background(wellInk()).padding(horizontal = 14.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StepTile(mark, SkyTone.Teal, 36.dp)
        BodyText(text, size = 13.5.sp)
    }
}

/** One choice of a row, a small plate of its own: the low tint at rest, lifted on the page's plate once chosen. */
@Composable
private fun RowScope.Segment(label: String, on: Boolean, preferred: Boolean, onClick: () -> Unit) {
    val live = LocalOnbLive.current
    val dark = LocalEmufiiDarkTheme.current
    val oled = LocalEmufiiOledTheme.current
    val shape = RoundedCornerShape(14.dp)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val rest = MaterialTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.07f else 0.06f)
    val lifted by animateFloatAsState(if (on) 1f else 0f, Motion.tint(), label = "onb-segment")
    Box(
        Modifier
            .weight(1f)
            .heightIn(min = 42.dp)
            .controlRing(shape, width = ONB_RING, ringMax = ONB_RING, enabled = live, preferred = preferred)
            .then(
                if (on) Modifier.chosenPlate(shape, Lift.card, pressed)
                else Modifier.clip(shape).background(rest)
            )
            .tap(interactionSource = source, indication = null, enabled = live, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val ink = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.onSurface, lifted)
        Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1)
    }
}

@Composable
internal fun ModePage(s: OnbState, nav: OnbNav) {
    val live = LocalOnbLive.current
    val label = stringResource(R.string.onb_next)
    val chosen = s.online
    val latest = androidx.compose.runtime.rememberUpdatedState(chosen)
    if (live) SideEffect { s.publish(OnbPage.MODE, label, chosen != null, latest) { latest.value?.let(nav.chooseMode) } }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            StepTile(OnbGlyph.Users.mark, SkyTone.Coral, 42.dp)
            Column {
                Text(stringResource(R.string.onb_mode_title), fontSize = 21.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
                BodyText(stringResource(R.string.onb_mode_body), size = 13.5.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        val online = @Composable { plate: Modifier ->
            ModePlate(
                s, online = true, tone = SkyTone.Coral, mark = OnbGlyph.Users.mark,
                title = stringResource(R.string.onb_mode_online), sub = stringResource(R.string.onb_mode_online_sub),
                points = listOf(stringResource(R.string.onb_mode_online_1), stringResource(R.string.onb_mode_online_2), stringResource(R.string.onb_mode_online_3)),
                asks = stringResource(R.string.onb_mode_online_asks), nav = nav, modifier = plate,
            )
        }
        val offline = @Composable { plate: Modifier ->
            ModePlate(
                s, online = false, tone = SkyTone.Teal, mark = Mark.of(SettingGlyph.Shelf),
                title = stringResource(R.string.onb_mode_offline), sub = stringResource(R.string.onb_mode_offline_sub),
                points = listOf(stringResource(R.string.onb_mode_offline_1), stringResource(R.string.onb_mode_offline_2), stringResource(R.string.onb_mode_offline_3)),
                asks = stringResource(R.string.onb_mode_offline_asks), nav = nav, modifier = plate,
            )
        }
        if (LocalSkyLayout.current.isCompact) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                online(Modifier.fillMaxWidth())
                offline(Modifier.fillMaxWidth())
            }
        } else Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            // A taller window centres the plates at little more than the Thor's height: stretched, they stood two thirds empty.
            Row(Modifier.fillMaxWidth().heightIn(max = MODE_TALLEST).fillMaxHeight().padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                online(Modifier.weight(1f).fillMaxHeight())
                offline(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun ModePlate(s: OnbState, online: Boolean, tone: SkyTone, mark: Mark, title: String, sub: String, points: List<String>, asks: String, nav: OnbNav, modifier: Modifier) {
    val live = LocalOnbLive.current
    val dark = LocalEmufiiDarkTheme.current
    val oled = LocalEmufiiOledTheme.current
    val chosen = s.online == online
    val id = if (online) "mode-online" else "mode-offline"
    val ink = tone.ink()
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Column(
        modifier
            .controlRing(CardShape, width = ONB_RING, ringMax = ONB_RING, enabled = live, preferred = s.prefer(id, if (s.online == null) online else chosen))
            .plate(CardShape, dark, oled, lift = Lift.card, pressed = pressed)
            .then(if (chosen) Modifier.background(ink.copy(alpha = 0.1f)).border(1.5.dp, ink.copy(alpha = 0.6f), CardShape) else Modifier)
            .tap(interactionSource = source, indication = null, enabled = live, role = Role.RadioButton) { nav.chooseMode(online) }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            StepTile(mark, tone, 40.dp)
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (chosen) StatePill(if (online) Tone.BAD else Tone.GOOD, stringResource(R.string.onb_mode_chosen))
        }
        points.forEach { point ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MarkIcon(OnbGlyph.Tick.mark, ink, 14.dp, stroke = 2.6f)
                BodyText(point, size = 13.5.sp)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(hairline()))
        SmallNote(asks)
    }
}

@Composable
internal fun AccountPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val context = LocalContext.current
    val account = remember { DiscordAccount.get(context) }
    val step by account.step.collectAsStateWithLifecycle()
    val choice by account.choice.collectAsStateWithLifecycle()
    val linked by account.linked.collectAsStateWithLifecycle()
    val profile by s.profileStore.profile.collectAsStateWithLifecycle()
    val waiting = step as? DiscordAccount.Step.Waiting
    val live = LocalOnbLive.current
    LaunchedEffect(waiting, live) {
        if (live && waiting != null && account.takeBrowserTurn(waiting)) openDiscord(context, waiting)
    }
    // Back from the browser the buttons under the cursor are gone, replaced by Continue: the ring lands on it.
    val phase = when {
        waiting != null || step is DiscordAccount.Step.Starting -> 1
        choice == DiscordAccount.Choice.DISCORD && linked != null -> 2
        else -> 0
    }
    val seen = remember { intArrayOf(-1) }
    LaunchedEffect(phase, live) {
        if (live && seen[0] != -1 && seen[0] != phase) s.landing++
        if (live) seen[0] = phase
    }
    SplitPage(
        s, OnbPage.ACCOUNT, pages, Mark.of(SettingGlyph.Discord), SkyTone.Coral,
        stringResource(if (waiting != null || step is DiscordAccount.Step.Starting) R.string.onb_account_wait_title else R.string.onb_account_title),
        later = R.string.onb_account_later,
        left = { BodyText(stringResource(R.string.onb_account_body)) },
    ) {
        val sheen = rememberSkeletonSheen()
        when {
            waiting != null || step is DiscordAccount.Step.Starting -> {
                BodyText(stringResource(R.string.onb_account_wait_body))
                if (waiting != null && waiting.code.isNotEmpty()) ConfirmCode(waiting.code, cell = 44.dp)
                else Row(Modifier.skeletonStage(sheen), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(4) { Box(Modifier.size(44.dp, 52.dp).skeleton(sheen, RoundedCornerShape(11.dp))) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).skeleton(sheen))
                    SmallNote(stringResource(R.string.onb_account_waiting))
                }
                SmallNote(stringResource(R.string.onb_account_copied))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PagePrimary(OnbPage.ACCOUNT, s, stringResource(R.string.onb_account_reopen), enabled = waiting != null) { waiting?.let { openDiscord(context, it) } }
                    OnbButton(stringResource(R.string.onb_cancel), { account.cancel() }, kind = ButtonKind.GHOST)
                }
            }
            choice == DiscordAccount.Choice.DISCORD && linked != null -> {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(wellInk()).padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Avatar(name = profile.name, imageFile = profile.avatarFile, size = 44.dp)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.onb_account_signed, linked?.name.orEmpty()), fontSize = 15.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        SmallNote(stringResource(R.string.onb_account_signed_sub))
                    }
                    StatePill(Tone.GOOD, stringResource(R.string.onb_account_state_in))
                }
                PagePrimary(OnbPage.ACCOUNT, s, stringResource(R.string.onb_next)) { nav.next() }
            }
            else -> {
                (step as? DiscordAccount.Step.Failed)?.let { SmallNote(stringResource(failureText(it.failure)), warn = true) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    PagePrimary(
                        OnbPage.ACCOUNT, s, stringResource(R.string.onb_account_discord), kind = ButtonKind.SOCIAL,
                        icon = { DiscordGlyph(it, 18.dp) },
                    ) { account.start(s.profileStore, s.friendStore) }
                    OnbButton(stringResource(R.string.onb_account_guest), {
                        account.continueAsGuest()
                        nav.next()
                    }, kind = ButtonKind.GHOST)
                }
                if (choice == DiscordAccount.Choice.GUEST) StatePill(Tone.PLAIN, stringResource(R.string.onb_account_state_guest))
                Optional { SmallNote(stringResource(R.string.onb_account_note)) }
                Optional { SmallNote(stringResource(R.string.onb_account_guest_note)) }
            }
        }
    }
}

@Composable
internal fun NamePage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val profile by s.profileStore.profile.collectAsStateWithLifecycle()
    val name = profile.name
    val valid = name.trim().length >= Profile.MIN_NAME_LENGTH
    val short = stringResource(R.string.onb_name_short, Profile.MIN_NAME_LENGTH)
    val range = stringResource(R.string.onb_name_range, Profile.MIN_NAME_LENGTH, Profile.MAX_NAME_LENGTH)
    val field = stringResource(R.string.onb_name_field)
    SplitPage(
        s, OnbPage.NAME, pages, Mark.of(SettingGlyph.User), SkyTone.Coral, stringResource(R.string.onb_name_title),
        later = R.string.onb_name_later,
        left = { BodyText(stringResource(R.string.onb_name_body)) },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(name = name, imageFile = profile.avatarFile, size = 72.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OnbLine(
                    label = field,
                    mark = Mark.of(SettingGlyph.Pen),
                    value = name,
                    valueInk = MaterialTheme.colorScheme.onSurface,
                    preferred = s.prefer("name", !valid),
                    onClick = {
                        s.type(OnbTyping("name", field, range, paste = false, check = { if (it.trim().length < Profile.MIN_NAME_LENGTH) short else null }) {
                            s.profileStore.setName(it.trim())
                            true
                        }, name, Profile.MAX_NAME_LENGTH)
                    },
                )
                OnbLine(
                    label = stringResource(R.string.onb_name_photo),
                    mark = Mark.of(SettingGlyph.Photo),
                    preferred = s.prefer("photo", false),
                    onClick = {
                        s.returnTo = "photo"
                        s.pictures?.pickPhoto()
                    },
                )
            }
        }
        if (!valid) SmallNote(short, warn = true)
        Optional { SmallNote(stringResource(R.string.onb_name_photo_note)) }
        PagePrimary(OnbPage.NAME, s, stringResource(R.string.onb_next), enabled = valid, preferred = valid) { nav.next() }
    }
}

private val MODE_TALLEST = 320.dp
