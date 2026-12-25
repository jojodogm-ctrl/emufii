package eu.emufii.app.ui.screens.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import eu.emufii.app.settings.EmufiiOnline
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.RelayRegions
import eu.emufii.app.profile.ProfileSync
import eu.emufii.app.profile.ServerProfile
import eu.emufii.app.network.SparkProfile
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.regionName
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.discord.DiscordSocial
import kotlin.math.roundToInt

/** Everything that only matters to play with others: the account, the server, friends, and the emulators' network setup. */
@Composable
internal fun OnlineFace(host: SettingsHost, back: () -> Unit) {
    val context = LocalContext.current
    val store = host.settingsStore
    val online by EmufiiOnline.enabled.collectAsStateWithLifecycle()
    var refused by remember { mutableStateOf<Int?>(null) }
    FaceHeader(stringResource(R.string.emufii_online), stringResource(R.string.settings_sub_online), back)
    SettingLine(
        id = "online-switch",
        label = stringResource(R.string.emufii_online),
        glyph = SettingGlyph.Online,
        first = true,
        toggle = online,
        sub = refused?.let { stringResource(it) },
        tone = if (refused != null) RowTone.WARN else RowTone.NORMAL,
        body = stringResource(if (online) R.string.online_switch_body_on else R.string.online_switch_body_off),
        onClick = {
            if (online) {
                refused = when (EmufiiOnline.busy()) {
                    EmufiiOnline.Busy.SESSION -> R.string.online_off_refused_session
                    EmufiiOnline.Busy.WFC -> R.string.online_off_refused_wfc
                    null -> null
                }
                if (refused == null) host.nav.open(SettingsFace.OnlineOff, "online-switch")
            } else if (EmufiiOnline.needsOnlinePages(context)) {
                store.setOnboardingOnlineOnlyRequested(true)
            } else {
                EmufiiOnline.set(context, true)
            }
        },
    )
    // One wrapper always there: the face's 5 dp gap above it never comes and goes with the folding parts.
    Column {
        AnimatedVisibility(!online, enter = FOLD_IN, exit = FOLD_OUT) { PlateNote(stringResource(R.string.online_off_plate)) }
        AnimatedVisibility(online, enter = FOLD_IN, exit = FOLD_OUT) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { OnlineLines(host) }
        }
    }
}

private val FOLD_IN = expandVertically(tween(220)) + fadeIn(tween(160, delayMillis = 60))
private val FOLD_OUT = shrinkVertically(tween(220)) + fadeOut(tween(90))

@Composable
private fun OnlineLines(host: SettingsHost) {
    val context = LocalContext.current
    val store = host.settingsStore
    val linked by host.discord.linked.collectAsStateWithLifecycle()
    val grant by host.discord.socialGrant.collectAsStateWithLifecycle()
    val server by remember { ProfileSync.get(context) }.server.collectAsStateWithLifecycle()
    val me = (server as? ServerProfile.Known)?.me
    val share by store.shareLastGame.collectAsStateWithLifecycle()
    val notifyFriends by store.notifyFriends.collectAsStateWithLifecycle()
    val ready = stringResource(R.string.settings_pill_ready)
    val todo = stringResource(R.string.settings_pill_todo)
    val photo = host.profile.avatarFile
    val seen: @Composable () -> Unit = { SeenByOthers(name = host.name, photo = photo) }
    val discordBody = stringResource(R.string.settings_discord_body)
    SettingLine(
        id = "discord",
        label = stringResource(R.string.settings_discord),
        glyph = SettingGlyph.Discord,
        chevron = true,
        value = linked?.let { stringResource(R.string.settings_discord_signed_in, it.name) } ?: stringResource(R.string.settings_discord_sign_in),
        body = if (DiscordSocial.bundled) discordBody else
            "$discordBody\n\n${stringResource(R.string.onb_consoles_missing, "Discord Social SDK")}\n${stringResource(R.string.credit_network_2)}",
        onClick = { if (linked == null) host.discordSignIn() else host.nav.open(SettingsFace.SignOut, "discord") },
    )
    if (linked != null && grant.requiresConsent(server)) SettingLine(
        id = "discord-consent",
        label = stringResource(R.string.spark_relink),
        glyph = SettingGlyph.Discord,
        chevron = true,
        body = stringResource(if (me?.relink == true) R.string.spark_how_relink else R.string.fp_discord_consent_note),
        onClick = host.discordSignIn,
    )
    if (me != null && !me.relink) SparkLine(me, linked != null)
    ServerLine()
    Caption(stringResource(R.string.friends_title))
    SettingLine(
        id = "share",
        label = stringResource(R.string.settings_share_last_game),
        glyph = SettingGlyph.Eye,
        toggle = share,
        onClick = { store.setShareLastGame(!share) },
        body = stringResource(R.string.set_sub_share) + "\n" + stringResource(R.string.profile_photo_note),
        preview = seen,
    )
    SettingLine(
        id = "notify-friends",
        label = stringResource(R.string.settings_notify_friends_row),
        glyph = SettingGlyph.Bell,
        toggle = notifyFriends,
        onClick = { store.setNotifyFriends(!notifyFriends) },
        body = stringResource(R.string.set_sub_notify_friends) + "\n" + stringResource(R.string.settings_notifications_note),
    )
    val overlay = Settings.canDrawOverlays(context)
    if (eu.emufii.app.party.PartyVoice.available) SettingLine(
        id = "party-overlay",
        label = stringResource(R.string.settings_party_overlay),
        glyph = SettingGlyph.Screen,
        chevron = true,
        value = stringResource(if (overlay) R.string.settings_overlay_allowed else R.string.settings_overlay_blocked),
        tone = if (overlay) RowTone.GOOD else RowTone.WARN,
        body = stringResource(R.string.set_body_party_overlay),
        onClick = {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        },
    )
    val discreet by host.settingsStore.discreetBubbles.collectAsStateWithLifecycle()
    SettingLine(
        id = "discreet-bubbles",
        label = stringResource(R.string.settings_bubbles_discreet),
        glyph = SettingGlyph.Eye,
        toggle = discreet,
        onClick = { host.settingsStore.setDiscreetBubbles(!discreet) },
        body = stringResource(R.string.settings_bubbles_discreet_body),
    )
    Caption(stringResource(R.string.settings_sec_online_games))
    val hideIncompatible by store.hideIncompatible.collectAsStateWithLifecycle()
    SettingLine(
        id = "incompatible",
        label = stringResource(R.string.settings_incompatible_title),
        glyph = SettingGlyph.Ban,
        toggle = !hideIncompatible,
        onClick = { store.setHideIncompatible(!hideIncompatible) },
        sub = pluralStringResource(R.plurals.settings_incompatible_count, host.incompatibleCount, host.incompatibleCount),
        body = stringResource(R.string.settings_incompatible_note),
    )
    val hiddenConsoles by store.hiddenConsoles.collectAsStateWithLifecycle()
    val pspShown = Console.PSP !in hiddenConsoles
    val ps2Shown = Console.PS2 !in hiddenConsoles
    if (pspShown || ps2Shown) Caption(stringResource(R.string.settings_sec_emulators))
    RoomEmulatorSetupRows(host, pspShown, ps2Shown)
}

@Composable
internal fun RoomEmulatorSetupRows(host: SettingsHost, pspShown: Boolean, ps2Shown: Boolean) {
    val ready = stringResource(R.string.settings_pill_ready)
    val todo = stringResource(R.string.settings_pill_todo)
    val ppsspp = host.ppsspp
    if (pspShown) SettingLine(
        id = "ppsspp",
        label = stringResource(R.string.settings_row_ppsspp_config),
        glyph = SettingGlyph.Handheld,
        chevron = true,
        onClick = ppsspp::pick,
        sub = host.ppssppRoot ?: stringResource(R.string.set_sub_ppsspp),
        value = ppsspp.error?.let { stringResource(it) } ?: if (host.ppssppReady) ready else todo,
        tone = when {
            ppsspp.error != null -> RowTone.WARN
            host.ppssppReady -> RowTone.GOOD
            else -> RowTone.WARN
        },
        body = stringResource(R.string.settings_ppsspp_step3) + "\n" + stringResource(R.string.settings_ppsspp_caveat),
        steps = listOf(
            RowStep(stringResource(R.string.settings_ppsspp_step1), host.ppssppReady),
            RowStep(stringResource(R.string.settings_ppsspp_step2), host.ppssppReady),
        ),
    )
    if (!ps2Shown) return
    val ps2 = host.ps2
    val receipt = ps2.receipt
    SettingLine(
        id = "ps2",
        label = stringResource(R.string.settings_row_ps2_profile),
        glyph = SettingGlyph.Card,
        onClick = { if (!ps2.busy) ps2.prepare() },
        sub = receipt?.cardName ?: stringResource(R.string.set_sub_ps2),
        value = when {
            ps2.busy -> stringResource(R.string.settings_pill_working)
            ps2.error != null -> stringResource(R.string.settings_pill_failed)
            host.ps2Ready -> ready
            else -> todo
        },
        tone = when {
            ps2.busy -> RowTone.NORMAL
            ps2.error != null -> RowTone.WARN
            host.ps2Ready -> RowTone.GOOD
            else -> RowTone.WARN
        },
        body = ps2.error ?: stringResource(R.string.settings_ps2_step3),
        steps = listOf(
            RowStep(stringResource(R.string.settings_ps2_step1), host.ps2Ready),
            RowStep(stringResource(R.string.settings_ps2_step2), host.ps2Ready),
        ),
        preview = receipt?.let { r ->
            {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Fact(stringResource(R.string.settings_ps2_fact_card), r.cardName)
                    Fact(stringResource(R.string.settings_ps2_fact_source), r.sourceCardName ?: stringResource(R.string.settings_ps2_profile_new_card))
                    Fact(stringResource(R.string.settings_ps2_fact_bios), r.biosName ?: stringResource(R.string.settings_ps2_profile_default_bios))
                    Fact(stringResource(R.string.settings_ps2_fact_console), r.consoleIdHex)
                }
            }
        },
    )
    SettingLine(
        id = "ps2-folder",
        label = stringResource(R.string.hint_ps2_profile_change_folder),
        glyph = SettingGlyph.Folder,
        chevron = true,
        blocked = ps2.rootUri == null,
        onClick = ps2::changeFolder,
    )
}

/** Spark+ as the coordinator last said; nothing from one that does not know it. */
@Composable
private fun SparkLine(me: SparkProfile, linked: Boolean) {
    val context = LocalContext.current
    SettingLine(
        id = "spark",
        label = stringResource(R.string.spark_title),
        glyph = SettingGlyph.Heart,
        chevron = true,
        value = stringResource(if (me.spark) R.string.spark_value_active else R.string.spark_value_inactive),
        body = stringResource(
            when {
                me.spark -> R.string.spark_active_sub
                linked -> R.string.spark_body
                else -> R.string.spark_how_discord
            }
        ),
        onClick = { eu.emufii.app.ui.components.openKofi(context) },
    )
}

/** The rail lamp's server choice, turned here with ◀ ▶: Automatic, then each region with its round-trip. */
@Composable
private fun ServerLine() {
    val options by RelayRegions.options.collectAsStateWithLifecycle()
    val manual by RelayRegions.manual.collectAsStateWithLifecycle()
    val auto by RelayRegions.auto.collectAsStateWithLifecycle()
    val client = remember { CoordinatorClient() }
    LaunchedEffect(Unit) { RelayRegions.refresh(client) }
    val automatic = stringResource(R.string.relay_auto)
    val labels = listOf(automatic) + options.map { o ->
        regionName(o.region) + (o.rttMs?.let { " · " + stringResource(R.string.relay_rtt, it.roundToInt()) } ?: "")
    }
    val ids = listOf<String?>(null) + options.map { it.region.id }
    // A choice missing from the list is not the one in use (RelayRegions.resolved falls back to auto): it reads as Automatic.
    val at = ids.indexOf(manual).takeIf { it >= 0 } ?: 0
    val now = options.firstOrNull { it.region.id == auto }?.let { regionName(it.region) }
    SettingLine(
        id = "server",
        label = stringResource(R.string.relay_title),
        glyph = SettingGlyph.Globe,
        cycle = CardCycle(labels[at], at, labels.size.takeIf { it <= SERVER_DOTS } ?: 0, labels) { step ->
            Sfx.click()
            RelayRegions.setManual(ids[(at + step).mod(ids.size)])
        },
        options = labels,
        sub = if (at == 0 && now != null) stringResource(R.string.relay_auto_now, now) else null,
        body = stringResource(R.string.settings_server_body),
    )
}

private const val SERVER_DOTS = 6
