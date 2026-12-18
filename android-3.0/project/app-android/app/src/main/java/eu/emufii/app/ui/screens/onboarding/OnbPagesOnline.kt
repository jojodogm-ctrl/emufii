package eu.emufii.app.ui.screens.onboarding

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.RelayRegions
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.regionName
import eu.emufii.app.ui.components.rememberSkeletonSheen
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.sky.SkyTone
import kotlin.math.roundToInt

@Composable
internal fun VpnPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val granted = s.grants.vpn
    SplitPage(
        s, OnbPage.VPN, pages, Mark.of(SettingGlyph.Shield), SkyTone.Coral, stringResource(R.string.onb_vpn_title),
        later = R.string.onb_vpn_later,
        left = { AndroidAhead(OnbPage.VPN) },
    ) {
        PermRight(
            s, OnbPage.VPN,
            why = stringResource(R.string.onb_vpn_why),
            without = stringResource(R.string.onb_vpn_without),
            stateTone = permTone(granted, OnbPage.VPN in s.refused),
            stateLabel = permLabel(granted, OnbPage.VPN in s.refused),
            actionLabel = stringResource(R.string.onb_allow),
            granted = granted,
            onAsk = s.askVpn,
            nav = nav,
            later = R.string.onb_vpn_later,
            notes = listOf(stringResource(R.string.onb_vpn_once), stringResource(R.string.onb_vpn_note)),
            extra = { ServerLine(s) },
        )
    }
}

/** Automatic, then each region with its round-trip; the figures are measured here, the first thing Online asks of the network. */
@Composable
private fun ServerLine(s: OnbState) {
    val options by RelayRegions.options.collectAsStateWithLifecycle()
    val manual by RelayRegions.manual.collectAsStateWithLifecycle()
    val auto by RelayRegions.auto.collectAsStateWithLifecycle()
    val client = remember { CoordinatorClient() }
    LaunchedEffect(Unit) { runCatching { RelayRegions.refresh(client) } }
    val sheen = rememberSkeletonSheen()
    val automatic = stringResource(R.string.relay_auto)
    val labels = listOf(automatic) + options.map { o ->
        regionName(o.region) + (o.rttMs?.let { " · " + stringResource(R.string.relay_rtt, it.roundToInt()) } ?: "")
    }
    val ids = listOf<String?>(null) + options.map { it.region.id }
    val at = ids.indexOf(manual).takeIf { it >= 0 } ?: 0
    val now = options.firstOrNull { it.region.id == auto }?.let { regionName(it.region) }
    OnbLine(
        label = stringResource(R.string.onb_vpn_server),
        mark = Mark.of(SettingGlyph.Globe),
        sub = if (at == 0 && now != null) stringResource(R.string.relay_auto_now, now) else stringResource(R.string.onb_vpn_server_sub),
        loading = options.isEmpty(),
        sheen = sheen,
        preferred = s.prefer("server", false),
        cycle = if (options.isEmpty()) null else CardCycle(labels[at], at, labels.size.takeIf { it <= 6 } ?: 0, labels) { step ->
            Sfx.click()
            s.returnTo = "server"
            RelayRegions.setManual(ids[(at + step).mod(ids.size)])
        },
        onClick = null,
    )
}

@Composable
internal fun BatteryPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val granted = s.grants.battery
    SplitPage(
        s, OnbPage.BATTERY, pages, Mark.of(SettingGlyph.Battery), SkyTone.Coral, stringResource(R.string.onb_battery_title),
        later = R.string.onb_battery_later,
        left = { AndroidAhead(OnbPage.BATTERY) },
    ) {
        PermRight(
            s, OnbPage.BATTERY,
            why = stringResource(R.string.onb_battery_why),
            without = stringResource(R.string.onb_battery_without),
            stateTone = permTone(granted, OnbPage.BATTERY in s.refused),
            stateLabel = permLabel(granted, OnbPage.BATTERY in s.refused),
            actionLabel = stringResource(R.string.onb_allow),
            granted = granted,
            onAsk = s.askBattery,
            nav = nav,
            later = R.string.onb_battery_later,
            notes = listOf(stringResource(R.string.onb_battery_note)),
        )
    }
}

@Composable
internal fun FriendsPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val granted = s.grants.notifications
    val blocked = notificationsBlocked(s)
    val notify by s.settings.notifyFriends.collectAsStateWithLifecycle()
    val share by s.settings.shareLastGame.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val linked by remember { eu.emufii.app.profile.DiscordAccount.get(context) }.linked.collectAsStateWithLifecycle()
    // Friends and voice come with the account's sign-in: the lease woken here lets them connect during the tour.
    LaunchedEffect(linked != null) { if (linked != null) eu.emufii.app.profile.DeviceSession.activate() }
    SplitPage(
        s, OnbPage.FRIENDS, pages, Mark.of(SettingGlyph.Bell), SkyTone.Coral, stringResource(R.string.onb_friends_title),
        later = R.string.onb_friends_later,
        left = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !blocked) AndroidAhead(OnbPage.FRIENDS)
            else BodyText(stringResource(if (granted) R.string.onb_friends_tunnel else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) R.string.onb_friends_android12 else R.string.onb_friends_blocked), size = 13.sp)
        },
    ) {
        PermRight(
            s, OnbPage.FRIENDS,
            why = stringResource(R.string.onb_friends_why),
            without = null,
            extraIndent = false,
            stateTone = when {
                granted -> Tone.GOOD
                blocked -> Tone.WARN
                else -> Tone.PLAIN
            },
            stateLabel = stringResource(
                when {
                    granted -> R.string.onb_friends_state_on
                    blocked -> R.string.onb_friends_state_blocked
                    else -> R.string.onb_friends_state_ask
                }
            ),
            actionLabel = stringResource(if (blocked) R.string.onb_open_android else R.string.onb_allow),
            granted = granted,
            onAsk = s.askNotifications,
            nav = nav,
            later = R.string.onb_friends_later,
            extra = {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    OnbLine(
                        stringResource(R.string.onb_friends_notify), Mark.of(SettingGlyph.Bell),
                        toggle = notify, preferred = s.prefer("notify", false),
                        onClick = {
                            s.returnTo = "notify"
                            s.settings.setNotifyFriends(!notify)
                        },
                    )
                    OnbLine(
                        stringResource(R.string.onb_friends_share), Mark.of(SettingGlyph.Eye),
                        toggle = share, preferred = s.prefer("share", false),
                        onClick = {
                            s.returnTo = "share"
                            s.settings.setShareLastGame(!share)
                        },
                    )
                }
            },
        )
    }
}

@Composable
internal fun MicPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val granted = s.grants.mic
    SplitPage(
        s, OnbPage.MIC, pages, OnbGlyph.Mic.mark, SkyTone.Coral, stringResource(R.string.onb_mic_title),
        later = R.string.onb_mic_later,
        left = { AndroidAhead(OnbPage.MIC) },
    ) {
        PermRight(
            s, OnbPage.MIC,
            why = stringResource(R.string.onb_mic_why),
            without = stringResource(R.string.onb_mic_without),
            stateTone = permTone(granted, OnbPage.MIC in s.refused),
            stateLabel = permLabel(granted, OnbPage.MIC in s.refused),
            actionLabel = stringResource(R.string.onb_allow),
            granted = granted,
            onAsk = s.askMic,
            nav = nav,
            later = R.string.onb_mic_later,
        )
    }
}

@Composable
internal fun OverlayPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val context = LocalContext.current
    val granted = s.grants.overlay
    SplitPage(
        s, OnbPage.OVERLAY, pages, OnbGlyph.Layers.mark, SkyTone.Coral, stringResource(R.string.onb_overlay_title),
        later = R.string.onb_overlay_later,
        left = { AndroidAhead(OnbPage.OVERLAY) },
    ) {
        PermRight(
            s, OnbPage.OVERLAY,
            why = stringResource(R.string.onb_overlay_why),
            without = stringResource(R.string.onb_overlay_without),
            stateTone = permTone(granted, false),
            stateLabel = permLabel(granted, false),
            actionLabel = stringResource(R.string.onb_open_android),
            granted = granted,
            onAsk = { s.open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) },
            nav = nav,
            later = R.string.onb_overlay_later,
        )
    }
}

internal fun permTone(granted: Boolean, refused: Boolean): Tone = when {
    granted -> Tone.GOOD
    refused -> Tone.WARN
    else -> Tone.PLAIN
}

@Composable
internal fun permLabel(granted: Boolean, refused: Boolean): String = stringResource(
    when {
        granted -> R.string.onb_state_allowed
        refused -> R.string.onb_state_refused
        else -> R.string.onb_state_ask
    }
)

