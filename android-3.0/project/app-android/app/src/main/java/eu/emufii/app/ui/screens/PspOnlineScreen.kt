package eu.emufii.app.ui.screens

import eu.emufii.app.ui.components.fadingScroll
import androidx.compose.foundation.layout.PaddingValues
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.SkyButton
import eu.emufii.app.ui.sky.SkyButtonKind
import eu.emufii.app.ui.sky.SkyPlate
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.color
import eu.emufii.app.ui.theme.PanelShape
import eu.emufii.app.ui.sounded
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
import eu.emufii.app.ui.ActionShape
import eu.emufii.app.ui.controlRing
import eu.emufii.app.ui.LocalRingTone
import eu.emufii.app.ui.RingTone
import eu.emufii.app.ui.components.RomArtwork
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import eu.emufii.app.R
import eu.emufii.app.azahar.LaunchResult
import eu.emufii.app.library.Rom
import eu.emufii.app.psp.PpssppLauncher
import eu.emufii.app.ui.components.EmufiiScaffold
import eu.emufii.app.ui.components.SectionHeader
import eu.emufii.app.ui.components.SoftCard
import eu.emufii.app.ui.components.rememberPhysicalGameLaunch
import eu.emufii.app.ui.components.padEntry
import eu.emufii.app.ui.theme.Coral
import eu.emufii.app.ui.theme.GoodDark
import eu.emufii.app.ui.theme.GoodLight
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.Teal

@Composable
private fun good() = if (LocalEmufiiDarkTheme.current) GoodDark else GoodLight

/** PPSSPP's network settings are unreachable from a running game, so the emulator opens first, the game second. */
@Composable
fun PspOnlineScreen(
    rom: Rom,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ppsspp = remember { PpssppLauncher(context) }
    var status by remember { mutableStateOf<String?>(null) }
    val physicalLaunch = rememberPhysicalGameLaunch()

    var opened by remember(rom.uri) { mutableStateOf(false) }

    fun report(result: LaunchResult, onSuccess: () -> Unit = {}) {
        status = when (result) {
            LaunchResult.Success -> { onSuccess(); null }
            LaunchResult.NotInstalled -> context.getString(R.string.err_not_installed, "PPSSPP")
            is LaunchResult.Error -> context.getString(R.string.err_generic, result.message)
            is LaunchResult.NoNetplayUi -> null
        }
    }

    eu.emufii.app.ui.nav.NavBack { onBack() }
    Box(modifier.fillMaxSize()) {
    eu.emufii.app.ui.screens.session.SocialFrame(onBack = onBack, title = stringResource(R.string.psp_online_title)) { topPadding ->
        val layout = LocalSkyLayout.current
        val sideways = layout.isLandscape
        // Turned between landscape and upright, the other layout is built: the cursor lands on its preferred pill again.
        eu.emufii.app.ui.nav.NavLanding(sideways)
        val game = @Composable { m: Modifier ->
            Column(
                modifier = m,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                eu.emufii.app.ui.screens.session.FramedCover(rom, rom.displayName, if (layout.heightCompact) 96.dp else 130.dp)
                Text(
                    rom.displayName,
                    style = MaterialTheme.typography.titleMedium,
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
                Text(
                    stringResource(R.string.psp_online_what_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
        val steps = @Composable { m: Modifier ->
            Column(modifier = m, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(stringResource(R.string.psp_online_steps_title))
                NumberedStep(1, stringResource(R.string.psp_online_step_1))
                NumberedStep(2, stringResource(R.string.psp_online_step_2))
                NumberedStep(3, stringResource(R.string.psp_online_step_3))
                NumberedStep(4, stringResource(R.string.psp_online_step_4))
            }
        }
        val actions = @Composable {
            eu.emufii.app.ui.screens.session.Pill(
                label = stringResource(
                    if (opened) R.string.psp_online_open_again else R.string.psp_online_open_settings
                ),
                onClick = { report(ppsspp.openPublicSettings(rom)) { opened = true } },
                tone = if (opened) eu.emufii.app.ui.screens.session.Tone.Ghost else eu.emufii.app.ui.screens.session.Tone.Teal,
                preferred = !opened,
                modifier = Modifier.fillMaxWidth()
            )
            eu.emufii.app.ui.screens.session.Pill(
                label = stringResource(R.string.psp_online_launch_game),
                onClick = { physicalLaunch.inserted(rom) {
                    if (opened) {
                        val result = ppsspp.launchPublicGame(rom)
                        report(result)
                        result == LaunchResult.Success
                    } else false
                } },
                // Launching the game first lands in an ad hoc lobby still pointing at the previous server.
                enabled = opened,
                preferred = opened,
                tone = eu.emufii.app.ui.screens.session.Tone.Teal,
                modifier = Modifier.fillMaxWidth()
            )
            status?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        if (sideways) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = layout.gutter, end = layout.gutter, top = topPadding, bottom = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                SkyPlate(
                    modifier = Modifier.widthIn(max = 820.dp),
                    shape = PanelShape,
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        game(Modifier.width(190.dp).fadingScroll())
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            steps(Modifier.fillMaxWidth().weight(1f, fill = false).fadingScroll())
                            actions()
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .fadingScroll()
                    .padding(start = layout.gutter, end = layout.gutter, top = topPadding, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                SkyPlate(
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                    shape = PanelShape,
                    contentPadding = PaddingValues(20.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        game(Modifier.fillMaxWidth())
                        steps(Modifier.fillMaxWidth())
                        actions()
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun NumberedStep(number: Int, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(SkyTone.Teal.color().copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                number.toString(),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = SkyTone.Teal.color()
            )
        }
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = LocalContentColor.current.copy(alpha = 0.88f)
        )
    }
}
