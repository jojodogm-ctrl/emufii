package eu.emufii.app.ui.screens.onboarding

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import eu.emufii.app.R
import eu.emufii.app.notify.SystemNotes
import eu.emufii.app.retroachievements.RaCheck
import eu.emufii.app.retroachievements.RaFailure
import eu.emufii.app.retroachievements.RetroAchievements
import eu.emufii.app.secondscreen.rememberPresentationDisplay
import eu.emufii.app.settings.AppTheme
import eu.emufii.app.settings.Atmosphere
import eu.emufii.app.settings.SoundPack
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.Optional
import eu.emufii.app.ui.components.rememberSkeletonSheen
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.labelRes
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.ink
import kotlinx.coroutines.launch
import java.text.NumberFormat

@Composable
internal fun HomePage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val granted = s.grants.home
    SplitPage(
        s, OnbPage.HOME, pages, OnbGlyph.Home.mark, SkyTone.Teal, stringResource(R.string.onb_home_title),
        later = R.string.onb_home_later,
        left = { AndroidAhead(OnbPage.HOME) },
    ) {
        PermRight(
            s, OnbPage.HOME,
            why = stringResource(R.string.onb_home_why),
            without = stringResource(R.string.onb_home_without),
            stateTone = if (granted) Tone.GOOD else Tone.PLAIN,
            stateLabel = stringResource(if (granted) R.string.onb_home_state_on else R.string.onb_home_state_off),
            actionLabel = stringResource(R.string.onb_home_pick),
            granted = granted,
            onAsk = s.askHome,
            nav = nav,
            later = R.string.onb_home_later,
            notes = listOf(stringResource(R.string.onb_home_note)),
            laterFirst = true,
        )
    }
}

@Composable
internal fun ListenerPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val context = LocalContext.current
    val granted = s.grants.listener
    SplitPage(
        s, OnbPage.LISTENER, pages, OnbGlyph.Inbox.mark, SkyTone.Teal, stringResource(R.string.onb_listener_title),
        later = R.string.onb_listener_later,
        left = {
            AndroidAhead(OnbPage.LISTENER)
            if (!granted) RestrictedNote()
        },
    ) {
        PermRight(
            s, OnbPage.LISTENER,
            why = stringResource(R.string.onb_listener_why),
            without = stringResource(R.string.onb_listener_without),
            stateTone = permTone(granted, false),
            stateLabel = permLabel(granted, false),
            actionLabel = stringResource(R.string.onb_open_android),
            granted = granted,
            onAsk = { s.open(SystemNotes.allowIntent(context)) },
            nav = nav,
            later = R.string.onb_listener_later,
            notes = listOf(stringResource(R.string.onb_listener_note)),
        )
    }
}

@Composable
internal fun BrightnessPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val context = LocalContext.current
    val granted = s.grants.writeSettings
    SplitPage(
        s, OnbPage.BRIGHTNESS, pages, Mark.of(SettingGlyph.Sun), SkyTone.Teal, stringResource(R.string.onb_brightness_title),
        later = R.string.onb_brightness_later,
        left = { AndroidAhead(OnbPage.BRIGHTNESS) },
    ) {
        PermRight(
            s, OnbPage.BRIGHTNESS,
            why = stringResource(R.string.onb_brightness_why),
            without = stringResource(R.string.onb_brightness_without),
            stateTone = permTone(granted, false),
            stateLabel = permLabel(granted, false),
            actionLabel = stringResource(R.string.onb_open_android),
            granted = granted,
            onAsk = { s.open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))) },
            nav = nav,
            later = R.string.onb_brightness_later,
        )
    }
}

@Composable
internal fun LookPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val context = LocalContext.current
    val theme by s.settings.theme.collectAsStateWithLifecycle()
    val atmosphere = remember(context) { Atmosphere.get(context) }
    val pack by atmosphere.soundPack.collectAsStateWithLifecycle()
    val folder by atmosphere.soundFolder.collectAsStateWithLifecycle()
    val music by atmosphere.music.collectAsStateWithLifecycle()
    SplitPage(
        s, OnbPage.LOOK, pages, OnbGlyph.Palette.mark, SkyTone.Teal, stringResource(R.string.onb_look_title),
        later = R.string.onb_look_later,
        left = { BodyText(stringResource(R.string.onb_look_body)) },
    ) {
        val themes = AppTheme.entries
        val themeAt = themes.indexOf(theme).coerceAtLeast(0)
        val themeLabels = themes.map { stringResource(shortThemeLabel(it)) }
        OnbLine(
            stringResource(R.string.settings_theme), Mark.of(SettingGlyph.Theme),
            preferred = s.prefer("theme", true),
            cycle = CardCycle(themeLabels[themeAt], themeAt, themes.size, themeLabels) { step ->
                Sfx.click()
                s.returnTo = "theme"
                s.settings.setTheme(themes[(themeAt + step).mod(themes.size)])
            },
            onClick = null,
        )
        val packs = SoundPack.entries.filter { it != SoundPack.CUSTOM || folder != null }
        val packAt = packs.indexOf(pack).coerceAtLeast(0)
        val packLabels = packs.map { stringResource(it.labelRes) }
        OnbLine(
            stringResource(R.string.atmo_sounds), Mark.of(SettingGlyph.Sound),
            preferred = s.prefer("sounds", false),
            cycle = CardCycle(packLabels[packAt], packAt, packs.size, packLabels) { step ->
                val next = packs[(packAt + step).mod(packs.size)]
                s.returnTo = "sounds"
                atmosphere.setSoundPack(next)
                Sfx.usePack(context, next, folder)
                Sfx.preview()
            },
            onClick = null,
        )
        OnbLine(
            stringResource(R.string.atmo_music), Mark.of(SettingGlyph.Music),
            sub = stringResource(R.string.atmo_music_body),
            toggle = music,
            preferred = s.prefer("music", false),
            onClick = {
                s.returnTo = "music"
                atmosphere.setMusic(!music)
            },
        )
        Optional { SmallNote(stringResource(R.string.onb_look_oled)) }
        PagePrimary(OnbPage.LOOK, s, stringResource(R.string.onb_next), preferred = false) { nav.next() }
    }
}

internal fun shortThemeLabel(theme: AppTheme): Int = when (theme) {
    AppTheme.SYSTEM -> R.string.settings_theme_short_system
    AppTheme.LIGHT -> R.string.settings_theme_short_light
    AppTheme.DARK -> R.string.settings_theme_short_dark
    AppTheme.OLED -> R.string.settings_theme_short_oled
}

@Composable
internal fun SecondPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val on by s.settings.secondScreen.collectAsStateWithLifecycle()
    val playing by s.settings.nowPlaying.collectAsStateWithLifecycle()
    val display by rememberPresentationDisplay()
    SplitPage(
        s, OnbPage.SECOND, pages, OnbGlyph.Screens.mark, SkyTone.Teal, stringResource(R.string.onb_second_title),
        later = R.string.onb_second_later,
        left = { BodyText(stringResource(R.string.onb_second_body)) },
    ) {
        OnbLine(
            stringResource(R.string.onb_second_use), Mark.of(SettingGlyph.Screen),
            sub = display?.name ?: stringResource(R.string.onb_second_use_sub),
            toggle = on,
            preferred = s.prefer("second", true),
            onClick = {
                s.returnTo = "second"
                s.settings.setSecondScreen(!on)
            },
        )
        OnbLine(
            stringResource(R.string.onb_second_playing), Mark.of(SettingGlyph.Gamepad),
            sub = stringResource(R.string.onb_second_playing_sub),
            toggle = playing && on,
            preferred = s.prefer("playing", false),
            onClick = if (on) ({
                s.returnTo = "playing"
                s.settings.setNowPlaying(!playing)
            }) else null,
        )
        PagePrimary(OnbPage.SECOND, s, stringResource(R.string.onb_next), preferred = false) { nav.next() }
    }
}

@Composable
internal fun RaPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val context = LocalContext.current
    val ra = remember(context) { RetroAchievements.get(context) }
    val account by ra.account.collectAsStateWithLifecycle()
    val check by ra.check.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val unset = stringResource(R.string.onb_ra_unset)
    val userTitle = stringResource(R.string.onb_ra_user)
    val userHint = stringResource(R.string.onb_ra_user_hint)
    val keyTitle = stringResource(R.string.onb_ra_key)
    val keyHint = stringResource(R.string.onb_ra_key_hint)
    SplitPage(
        s, OnbPage.RA, pages, OnbGlyph.Trophy.mark, SkyTone.Teal, stringResource(R.string.onb_ra_title),
        later = R.string.onb_ra_later,
        left = { BodyText(stringResource(R.string.onb_ra_body), size = 13.sp) },
    ) {
        val sheen = rememberSkeletonSheen()
        OnbLine(
            userTitle, Mark.of(SettingGlyph.User),
            value = account.user.ifBlank { unset },
            valueInk = if (account.user.isBlank()) accentInk() else MaterialTheme.colorScheme.onSurface,
            preferred = s.prefer("ra-user", true),
            onClick = {
                s.type(OnbTyping("ra-user", userTitle, userHint, paste = true, check = { null }) {
                    ra.setUser(it.trim())
                    true
                }, account.user, USER_MAX)
            },
        )
        OnbLine(
            keyTitle, Mark.of(SettingGlyph.Key),
            sub = keyHint,
            value = ra.maskedKey() ?: unset,
            valueInk = if (account.hasKey) MaterialTheme.colorScheme.onSurface else accentInk(),
            preferred = s.prefer("ra-key", false),
            onClick = {
                s.type(OnbTyping("ra-key", keyTitle, keyHint, paste = true, check = { null }) {
                    if (it.isNotBlank()) ra.setKey(it.trim())
                    true
                }, "", KEY_MAX)
            },
        )
        val c = check
        OnbLine(
            stringResource(R.string.onb_ra_test), Mark.of(SettingGlyph.Check),
            value = when (c) {
                RaCheck.Idle -> null
                RaCheck.Checking -> null
                is RaCheck.Ok -> stringResource(R.string.ra_set_ok, c.profile.user, NumberFormat.getIntegerInstance().format(c.profile.points))
                is RaCheck.Failed -> raFailure(c.failure)
            },
            valueInk = when (c) {
                is RaCheck.Ok -> goodInk()
                is RaCheck.Failed -> warnInk()
                else -> null
            },
            loading = c is RaCheck.Checking,
            sheen = sheen,
            preferred = s.prefer("ra-test", false),
            onClick = if (account.ready) ({
                s.returnTo = "ra-test"
                if (c !is RaCheck.Checking) scope.launch { ra.testConnection() }
            }) else null,
            trailing = (c as? RaCheck.Ok)?.profile?.picture?.let { url ->
                { AsyncImage(url, null, modifier = Modifier.size(24.dp).clip(CircleShape)) }
            },
        )
        if (!account.ready) Optional { SmallNote(stringResource(R.string.onb_ra_without)) }
        PagePrimary(OnbPage.RA, s, stringResource(R.string.onb_next), preferred = false) { nav.next() }
    }
}

@Composable
private fun raFailure(failure: RaFailure): String = when (failure) {
    RaFailure.BadKey -> stringResource(R.string.ra_set_bad_key)
    RaFailure.NoUser -> stringResource(R.string.ra_set_no_user)
    RaFailure.NoAccount -> stringResource(R.string.ra_set_not_set)
    is RaFailure.Server -> stringResource(R.string.ra_set_server, failure.status)
    RaFailure.Offline -> stringResource(R.string.ra_set_offline)
}

@Composable
internal fun DonePage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val listed = pages.filter { it != OnbPage.WELCOME && it != OnbPage.MODE && it != OnbPage.DONE }
    val columns = if (LocalSkyLayout.current.isCompact) 2 else if (listed.size > 12) 4 else 3
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            StepTile(OnbGlyph.Tick.mark, SkyTone.Teal, 46.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.onb_done_title), fontSize = 24.sp, letterSpacing = (-0.4).sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
                BodyText(
                    stringResource(
                        when {
                            s.onlineOnly -> R.string.onb_done_online_only
                            s.online == true -> R.string.onb_done_online
                            else -> R.string.onb_done_offline
                        }
                    )
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            listed.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { page -> RecapCell(s, page, Modifier.weight(1f)) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Legend(OnbGlyph.Tick.mark, goodInk(), stringResource(R.string.onb_done_ready))
            Legend(OnbGlyph.Clock.mark, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.onb_done_later))
            Legend(OnbGlyph.Cross.mark, warnInk(), stringResource(R.string.onb_done_refused))
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SmallNote(stringResource(R.string.onb_done_where), Modifier.weight(1f))
            PagePrimary(OnbPage.DONE, s, stringResource(R.string.onb_finish), large = true) { nav.next() }
        }
    }
}

internal enum class Outcome { READY, LATER, REFUSED }

internal fun outcome(s: OnbState, page: OnbPage): Outcome = when {
    pageDone(s, page) -> Outcome.READY
    page in s.refused -> Outcome.REFUSED
    else -> Outcome.LATER
}

@Composable
private fun RecapCell(s: OnbState, page: OnbPage, modifier: Modifier) {
    val o = outcome(s, page)
    Row(
        modifier.height(28.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)).padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        MarkIcon(pageMark(page), pageTone(page).ink(), 14.dp, stroke = 2.2f)
        Text(stringResource(pageLabel(page)), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        when (o) {
            Outcome.READY -> MarkIcon(OnbGlyph.Tick.mark, goodInk(), 14.dp, stroke = 2.8f)
            Outcome.LATER -> MarkIcon(OnbGlyph.Clock.mark, MaterialTheme.colorScheme.onSurfaceVariant, 13.dp, stroke = 2.4f)
            Outcome.REFUSED -> MarkIcon(OnbGlyph.Cross.mark, warnInk(), 13.dp, stroke = 2.8f)
        }
    }
}

@Composable
private fun Legend(mark: Mark, ink: androidx.compose.ui.graphics.Color, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        MarkIcon(mark, ink, 12.dp, stroke = 2.6f)
        Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun pageLabel(page: OnbPage): Int = when (page) {
    OnbPage.WELCOME -> R.string.onb_welcome_label
    OnbPage.MODE -> R.string.onb_mode_label
    OnbPage.ACCOUNT -> R.string.onb_account_label
    OnbPage.NAME -> R.string.onb_name_label
    OnbPage.FOLDER -> R.string.onb_folder_label
    OnbPage.CONSOLES -> R.string.onb_consoles_label
    OnbPage.ARTWORK -> R.string.onb_artwork_label
    OnbPage.LAUNCH -> R.string.onb_launch_label
    OnbPage.PSP -> R.string.onb_psp_label
    OnbPage.PS2 -> R.string.onb_ps2_label
    OnbPage.VPN -> R.string.onb_vpn_label
    OnbPage.BATTERY -> R.string.onb_battery_label
    OnbPage.FRIENDS -> R.string.onb_friends_label
    OnbPage.MIC -> R.string.onb_mic_label
    OnbPage.OVERLAY -> R.string.onb_overlay_label
    OnbPage.HOME -> R.string.onb_home_label
    OnbPage.LISTENER -> R.string.onb_listener_label
    OnbPage.BRIGHTNESS -> R.string.onb_brightness_label
    OnbPage.LOOK -> R.string.onb_look_label
    OnbPage.SECOND -> R.string.onb_second_label
    OnbPage.RA -> R.string.onb_ra_label
    OnbPage.DONE -> R.string.onb_done_label
}

internal fun pageMark(page: OnbPage): Mark = when (page) {
    OnbPage.WELCOME -> OnbGlyph.Spark.mark
    OnbPage.MODE -> OnbGlyph.Users.mark
    OnbPage.ACCOUNT -> Mark.of(SettingGlyph.Discord)
    OnbPage.NAME -> Mark.of(SettingGlyph.User)
    OnbPage.FOLDER -> Mark.of(SettingGlyph.Folder)
    OnbPage.CONSOLES -> Mark.of(SettingGlyph.Grid)
    OnbPage.ARTWORK -> Mark.of(SettingGlyph.Image)
    OnbPage.LAUNCH -> OnbGlyph.Wand.mark
    OnbPage.PSP -> Mark.of(SettingGlyph.Handheld)
    OnbPage.PS2 -> Mark.of(SettingGlyph.Card)
    OnbPage.VPN -> Mark.of(SettingGlyph.Shield)
    OnbPage.BATTERY -> Mark.of(SettingGlyph.Battery)
    OnbPage.FRIENDS -> Mark.of(SettingGlyph.Bell)
    OnbPage.MIC -> OnbGlyph.Mic.mark
    OnbPage.OVERLAY -> OnbGlyph.Layers.mark
    OnbPage.HOME -> OnbGlyph.Home.mark
    OnbPage.LISTENER -> OnbGlyph.Inbox.mark
    OnbPage.BRIGHTNESS -> Mark.of(SettingGlyph.Sun)
    OnbPage.LOOK -> OnbGlyph.Palette.mark
    OnbPage.SECOND -> OnbGlyph.Screens.mark
    OnbPage.RA -> OnbGlyph.Trophy.mark
    OnbPage.DONE -> OnbGlyph.Tick.mark
}

internal fun pageTone(page: OnbPage): SkyTone = when (page) {
    OnbPage.MODE, OnbPage.ACCOUNT, OnbPage.NAME, OnbPage.PSP, OnbPage.PS2, OnbPage.VPN, OnbPage.BATTERY,
    OnbPage.FRIENDS, OnbPage.MIC, OnbPage.OVERLAY -> SkyTone.Coral
    else -> SkyTone.Teal
}

private const val USER_MAX = 32
private const val KEY_MAX = 64
