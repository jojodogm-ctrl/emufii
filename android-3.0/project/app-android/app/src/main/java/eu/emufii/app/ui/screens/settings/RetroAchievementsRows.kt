package eu.emufii.app.ui.screens.settings

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import eu.emufii.app.R
import eu.emufii.app.retroachievements.RaCheck
import eu.emufii.app.retroachievements.RaFailure
import eu.emufii.app.retroachievements.RetroAchievements
import kotlinx.coroutines.launch
import java.text.NumberFormat

/** The RetroAchievements account, in the profile: name, Web API key, a check that reads the profile back. */
@Suppress("ComposableNaming")
@Composable
internal fun retroAchievementsRows(host: SettingsHost) {
    val ra = remember(host.context) { RetroAchievements.get(host.context) }
    val account by ra.account.collectAsStateWithLifecycle()
    val check by ra.check.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val brand = stringResource(R.string.ra_brand)
    val notSet = stringResource(R.string.ra_set_not_set)
    val body = stringResource(R.string.ra_set_body)
    val userTitle = stringResource(R.string.ra_set_user)
    val userHint = stringResource(R.string.ra_set_user_hint)
    val keyTitle = stringResource(R.string.ra_set_key)
    val keyHint = stringResource(R.string.ra_set_key_hint)
    Caption(brand)
    SettingLine(
        id = "ra-user",
        label = userTitle,
        glyph = SettingGlyph.User,
        chevron = true,
        value = account.user.ifBlank { notSet },
        body = body,
        onClick = {
            // Typed on the profile's own keyboard face: Back lands on the profile again.
            host.type(SettingsFace.Name, "ra-user", account.user, USER_MAX, Typing(userTitle, userHint, paste = true, check = { null }) {
                ra.setUser(it.trim())
            })
        },
    )
    SettingLine(
        id = "ra-key",
        label = keyTitle,
        glyph = SettingGlyph.Key,
        chevron = true,
        value = ra.maskedKey() ?: notSet,
        tone = if (account.user.isNotBlank() && !account.hasKey) RowTone.WARN else RowTone.NORMAL,
        body = keyHint,
        onClick = {
            host.type(SettingsFace.Name, "ra-key", "", KEY_MAX, Typing(keyTitle, keyHint, paste = true, check = { null }) {
                if (it.isNotBlank()) ra.setKey(it.trim())
            })
        },
    )
    val c = check
    SettingLine(
        id = "ra-test",
        label = stringResource(R.string.ra_set_test),
        glyph = SettingGlyph.Check,
        blocked = !account.ready,
        value = when (c) {
            RaCheck.Idle -> null
            RaCheck.Checking -> stringResource(R.string.ra_set_checking)
            is RaCheck.Ok -> stringResource(R.string.ra_set_ok, c.profile.user, NumberFormat.getIntegerInstance().format(c.profile.points))
            is RaCheck.Failed -> failureLabel(c.failure)
        },
        tone = when (c) {
            is RaCheck.Ok -> RowTone.GOOD
            is RaCheck.Failed -> RowTone.WARN
            else -> RowTone.NORMAL
        },
        leading = (c as? RaCheck.Ok)?.profile?.picture?.let { url ->
            { AsyncImage(url, null, modifier = Modifier.size(28.dp).clip(CircleShape)) }
        },
        body = body,
        onClick = { if (c !is RaCheck.Checking) scope.launch { ra.testConnection() } },
    )
    SettingLine(
        id = "ra-forget",
        label = stringResource(R.string.ra_set_forget),
        glyph = SettingGlyph.Trash,
        tone = RowTone.DANGER,
        // Never blocked: a line that blocks under the cursor sends it to the top of the face, onto Remove photo.
        onClick = { ra.forget() },
    )
}

@Composable
private fun failureLabel(failure: RaFailure): String = when (failure) {
    RaFailure.BadKey -> stringResource(R.string.ra_set_bad_key)
    RaFailure.NoUser -> stringResource(R.string.ra_set_no_user)
    RaFailure.NoAccount -> stringResource(R.string.ra_set_not_set)
    is RaFailure.Server -> stringResource(R.string.ra_set_server, failure.status)
    RaFailure.Offline -> stringResource(R.string.ra_set_offline)
}

private const val USER_MAX = 32
private const val KEY_MAX = 64
