package eu.emufii.app.ui.screens

import eu.emufii.app.ui.components.fadingScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.SkyButton
import eu.emufii.app.ui.sky.SkyButtonKind
import eu.emufii.app.ui.sky.SkyPlate
import eu.emufii.app.ui.theme.PanelShape
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.azahar.LaunchResult
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.ActionShape
import eu.emufii.app.ui.LocalRingTone
import eu.emufii.app.ui.RingTone
import eu.emufii.app.ui.components.EmufiiScaffold
import eu.emufii.app.ui.components.RomArtwork
import eu.emufii.app.ui.components.SoftCard
import eu.emufii.app.ui.components.rememberPhysicalGameLaunch
import eu.emufii.app.ui.components.padEntry
import eu.emufii.app.ui.controlRing
import eu.emufii.app.ui.sounded
import eu.emufii.app.ui.theme.GoodDark
import eu.emufii.app.ui.theme.GoodLight
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.wfc.MelonDs
import eu.emufii.app.wfc.WfcManager
import eu.emufii.app.wfc.WfcState

@Composable
private fun good() = if (LocalEmufiiDarkTheme.current) GoodDark else GoodLight


@Composable
fun WfcScreen(
    rom: Rom,
    onRequestTunnelSlot: (proceed: () -> Unit) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val melon = remember { MelonDs(context) }
    val state by WfcManager.state.collectAsStateWithLifecycle()
    var status by remember { mutableStateOf<String?>(null) }
    val physicalLaunch = rememberPhysicalGameLaunch()

    fun launch() {
        physicalLaunch.inserted(rom, eu.emufii.app.library.LaunchMode.WFC) {
            WfcManager.start(context)
            val result = melon.launchGame(rom.uri)
            when (result) {
                LaunchResult.Success -> status = context.getString(R.string.wfc_launched)
                LaunchResult.NotInstalled -> status = context.getString(R.string.wfc_not_installed)
                is LaunchResult.NoNetplayUi -> status = context.getString(R.string.wfc_not_installed)
                is LaunchResult.Error -> status = result.message
            }
            result == LaunchResult.Success
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            launch()
        } else {
            status = context.getString(R.string.wfc_no_vpn)
        }
    }

    val leave = {
        WfcManager.stop(context)
        onBack()
    }

    eu.emufii.app.ui.nav.NavBack { leave() }
    androidx.activity.compose.BackHandler { leave() }
    Box(modifier.fillMaxSize()) {
    eu.emufii.app.ui.screens.session.SocialFrame(onBack = leave, title = stringResource(R.string.wfc_title)) { topPadding ->
        val layout = LocalSkyLayout.current
        val sideways = layout.isLandscape
        // Turned between landscape and upright, the other layout is built: the cursor lands on its preferred pill again.
        eu.emufii.app.ui.nav.NavLanding(sideways)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .fadingScroll()
                .padding(top = topPadding, start = layout.gutter, end = layout.gutter, bottom = 16.dp),
            contentAlignment = Alignment.Center
        ) {
        SkyPlate(
            modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
            shape = PanelShape,
            contentPadding = PaddingValues(if (layout.heightCompact) 18.dp else 24.dp)
        ) {
            val game = @Composable { m: Modifier ->
                Column(
                    modifier = m,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    eu.emufii.app.ui.screens.session.FramedCover(rom, rom.displayName, if (layout.heightCompact) 110.dp else 150.dp)
                    Text(
                        rom.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        stringResource(R.string.launch_mode_online, rom.console.label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            val controls = @Composable { m: Modifier ->
                Column(modifier = m, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(R.string.wfc_card_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            stringResource(R.string.wfc_card_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    WfcStateChip(state)

                    val active = state is WfcState.Active || state is WfcState.Unreachable
                    eu.emufii.app.ui.screens.session.Pill(
                        label = stringResource(if (active) R.string.wfc_stop else R.string.wfc_launch),
                        onClick = {
                            if (active) {
                                leave()
                            } else {
                                onRequestTunnelSlot {
                                    val intent = WfcManager.prepare(context)
                                    if (intent != null) {
                                        consent.launch(intent)
                                    } else {
                                        launch()
                                    }
                                }
                            }
                        },
                        tone = if (active) eu.emufii.app.ui.screens.session.Tone.Danger else eu.emufii.app.ui.screens.session.Tone.Teal,
                        big = true,
                        preferred = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    status?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (sideways) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    game(Modifier.width(190.dp))
                    controls(Modifier.weight(1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    game(Modifier.fillMaxWidth())
                    controls(Modifier.fillMaxWidth())
                }
            }
        }
        }
    }
    }
}

@Composable
private fun appLabel(packageName: String): String {
    val pm = LocalContext.current.packageManager
    return remember(packageName) {
        runCatching {
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        }.getOrDefault(packageName)
    }
}

@Composable
private fun WfcStateChip(state: WfcState) {
    val error = state is WfcState.Unreachable || state is WfcState.Error
    val running = state is WfcState.Active
    val tint = when {
        error -> MaterialTheme.colorScheme.error
        running -> good()
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .clip(PillShape)
            .background(tint.copy(alpha = 0.16f))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(tint))
        Text(
            when (val s = state) {
                WfcState.Idle -> stringResource(R.string.wfc_state_idle)
                is WfcState.Active -> stringResource(R.string.wfc_state_active, appLabel(s.scopedTo))
                is WfcState.Unreachable -> stringResource(R.string.wfc_state_unreachable)
                WfcState.Stopping -> stringResource(R.string.wfc_state_stopping)
                is WfcState.Error -> stringResource(R.string.wfc_state_error, s.message)
            },
            style = MaterialTheme.typography.labelMedium,
            color = if (error) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurface
        )
    }
}
