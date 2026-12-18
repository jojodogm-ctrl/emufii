package eu.emufii.app.ui.screens

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.ui.components.Leaving
import eu.emufii.app.ui.components.PadDialog
import eu.emufii.app.profile.DiscordAccount
import eu.emufii.app.profile.FriendStore
import eu.emufii.app.profile.ProfileStore
import eu.emufii.app.ui.components.accented
import eu.emufii.app.ui.dialogIn
import eu.emufii.app.ui.screens.onboarding.StepMark
import eu.emufii.app.ui.screens.onboarding.obCard
import eu.emufii.app.ui.sky.LocalShellPadding
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.SkyGhostButton
import eu.emufii.app.ui.sky.SkyPrimaryButton
import eu.emufii.app.ui.theme.Coral
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.Teal

/** After the onboarding, once: Discord, which carries one friend code across devices, or no account. */
@Composable
fun AccountScreen(profileStore: ProfileStore, friendStore: FriendStore, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val account = remember { DiscordAccount.get(context) }
    val step by account.step.collectAsStateWithLifecycle()
    val layout = LocalSkyLayout.current
    val short = layout.heightCompact

    BackHandler(enabled = step is DiscordAccount.Step.Waiting || step is DiscordAccount.Step.Starting) { account.cancel() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(LocalShellPadding.current)
            .padding(horizontal = layout.gutter, vertical = if (short) 10.dp else 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .dialogIn()
                .obCard()
                .padding(horizontal = 26.dp, vertical = if (short) 18.dp else 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (short) 10.dp else 16.dp)
        ) {
            DiscordSignIn(
                step = step,
                onDiscord = { account.start(profileStore, friendStore) },
                onCancel = { account.cancel() },
                guest = { SkyGhostButton(label = stringResource(R.string.account_guest), onClick = { account.continueAsGuest() }, fillWidth = true) },
            )
        }
    }
}

@Composable
internal fun DiscordSignInDialog(account: DiscordAccount, onDiscord: () -> Unit) {
    val live by account.step.collectAsStateWithLifecycle()
    Leaving(live.takeIf { it != DiscordAccount.Step.Idle }) { step ->
        PadDialog(
            title = stringResource(R.string.settings_discord),
            onDismiss = { if (step is DiscordAccount.Step.Failed) account.dismissFailure() else account.cancel() },
            dismissOnOutside = false,
            actions = {},
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                DiscordSignIn(step, onDiscord, account::cancel)
            }
        }
    }
}

/**
 * The sign-in itself, for the start screen and the profile: the choice, then the code the browser asks for. The
 * browser opens on its own with the code on the clipboard; the page refuses the account without it.
 */
@Composable
internal fun DiscordSignIn(
    step: DiscordAccount.Step,
    onDiscord: () -> Unit,
    onCancel: () -> Unit,
    guest: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val dark = LocalEmufiiDarkTheme.current
    val accent = if (dark) Teal.darkBright else Teal.deep
    val waiting = step as? DiscordAccount.Step.Waiting
    LaunchedEffect(waiting) {
        if (waiting != null && DiscordAccount.get(context).takeBrowserTurn(waiting)) openDiscord(context, waiting)
    }

    StepMark(size = 64.dp) { ink -> DiscordGlyph(ink, 32.dp) }
    Text(
        stringResource(if (waiting != null) R.string.account_code_title else R.string.account_title),
        fontSize = 28.sp,
        lineHeight = 31.sp,
        fontWeight = FontWeight.Black,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center
    )
    Text(
        accented(stringResource(if (waiting != null) R.string.account_code_body else R.string.account_body), accent),
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
    if (waiting != null) {
        ConfirmCode(waiting.code, cell = 52.dp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), color = accent, strokeWidth = 2.dp)
            Text(stringResource(R.string.account_waiting), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(stringResource(R.string.account_code_copied), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        SkyPrimaryButton(label = stringResource(R.string.account_open_browser), onClick = { openDiscord(context, waiting) }, large = true, fillWidth = true, preferred = true)
        SkyGhostButton(label = stringResource(R.string.friends_cancel), onClick = onCancel, fillWidth = true)
        return
    }
    (step as? DiscordAccount.Step.Failed)?.let { failed ->
        Text(
            stringResource(failureText(failed.failure)),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = if (dark) Coral.darkBright else Coral.deep,
            textAlign = TextAlign.Center
        )
    }
    Spacer(Modifier.height(4.dp))
    val starting = step is DiscordAccount.Step.Starting
    SkyPrimaryButton(
        label = stringResource(if (starting) R.string.account_starting else R.string.account_discord),
        onClick = onDiscord,
        enabled = !starting,
        large = true,
        fillWidth = true,
        preferred = true,
        icon = { ink -> DiscordGlyph(ink, 20.dp) }
    )
    guest?.invoke()
    Text(stringResource(R.string.account_note), fontSize = 12.5.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

@Composable
internal fun ConfirmCode(code: String, cell: Dp) {
    val label = stringResource(R.string.account_code_label, code.toList().joinToString(" "))
    Row(Modifier.semantics { contentDescription = label }, horizontalArrangement = Arrangement.spacedBy(cell * 0.18f)) {
        for (c in code) {
            Box(
                Modifier
                    .size(cell, cell * 1.18f)
                    .clip(RoundedCornerShape(cell * 0.26f))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    c.toString(),
                    fontSize = (cell.value * 0.56f).sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
internal fun DiscordGlyph(color: Color, size: Dp) {
    val path = remember { PathParser().parsePathString(DISCORD_PATH).toPath() }
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawPath(path, color) }
    }
}

internal fun failureText(failure: DiscordAccount.Failure): Int = when (failure) {
    DiscordAccount.Failure.UNAVAILABLE -> R.string.account_failed_unavailable
    DiscordAccount.Failure.MISCONFIGURED -> R.string.discord_server_config
    DiscordAccount.Failure.UNREACHABLE -> R.string.account_failed_unreachable
    DiscordAccount.Failure.TIMEOUT -> R.string.account_failed_timeout
    DiscordAccount.Failure.EXPIRED -> R.string.account_failed_expired
    DiscordAccount.Failure.REFUSED -> R.string.account_failed_refused
}

internal fun openDiscord(context: Context, waiting: DiscordAccount.Step.Waiting) {
    if (waiting.code.isNotEmpty()) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Emufii", waiting.code))
    }
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(waiting.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        eu.emufii.app.ui.notify.Notices.error(context.getString(R.string.account_no_browser))
    }
}

internal const val DISCORD_PATH =
    "M20.32 4.37a19.8 19.8 0 0 0-4.89-1.52.07.07 0 0 0-.08.04c-.21.38-.44.87-.61 1.25a18.27 18.27 0 0 0-5.49 0 12.64 12.64 0 0 0-.62-1.25.08.08 0 0 0-.08-.04 19.74 19.74 0 0 0-4.89 1.52.07.07 0 0 0-.03.03C.53 9.05-.32 13.58.1 18.06a.08.08 0 0 0 .03.06 19.9 19.9 0 0 0 5.99 3.03.08.08 0 0 0 .08-.03c.46-.63.87-1.3 1.23-1.99a.08.08 0 0 0-.04-.11 13.1 13.1 0 0 1-1.87-.89.08.08 0 0 1-.01-.13c.13-.09.25-.19.37-.29a.07.07 0 0 1 .08-.01c3.93 1.79 8.18 1.79 12.06 0a.07.07 0 0 1 .08.01c.12.1.24.2.37.29a.08.08 0 0 1-.01.13c-.6.35-1.22.65-1.87.89a.08.08 0 0 0-.04.11c.36.7.77 1.36 1.22 1.99a.08.08 0 0 0 .08.03 19.84 19.84 0 0 0 6-3.03.08.08 0 0 0 .03-.06c.5-5.18-.84-9.67-3.55-13.66a.06.06 0 0 0-.03-.03zM8.02 15.33c-1.18 0-2.16-1.09-2.16-2.42 0-1.33.96-2.42 2.16-2.42 1.21 0 2.18 1.1 2.16 2.42 0 1.33-.96 2.42-2.16 2.42zm7.97 0c-1.18 0-2.15-1.09-2.15-2.42 0-1.33.95-2.42 2.15-2.42 1.21 0 2.18 1.1 2.16 2.42 0 1.33-.95 2.42-2.16 2.42z"
