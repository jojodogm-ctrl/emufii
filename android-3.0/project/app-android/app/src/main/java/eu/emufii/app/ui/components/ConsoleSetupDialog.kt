package eu.emufii.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.app.library.ConsoleSetup
import eu.emufii.app.profile.ProfileStore
import eu.emufii.app.profile.playerDisplayName
import eu.emufii.app.secondscreen.SecondScreen
import eu.emufii.app.secondscreen.SecondScreenModel
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.onboarding.Mark
import eu.emufii.app.ui.screens.onboarding.OnbLine
import eu.emufii.app.ui.screens.settings.SettingGlyph
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/** The console's first start, once: what [ConsoleSetup] stores, then [confirm] plays or saves. */
@Composable
fun ConsoleSetupDialog(console: Console, confirm: String, onDone: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val profileName = playerDisplayName(remember { ProfileStore(context).profile.value.name })
    var v by remember(console) { mutableStateOf(ConsoleSetup.load(context, console, profileName)) }
    val locale = context.resources.configuration.locales[0]
    val title = stringResource(R.string.console_setup_title, console.label)
    DisposableEffect(title) {
        val token = SecondScreen.putAside(SecondScreenModel.Asking(title = title, detail = "", social = false))
        onDispose { SecondScreen.takeBack(token) }
    }

    SkyDialogFrame(onDismiss = onDismiss, maxWidth = 760.dp) {
        BoxWithConstraints {
            val room = maxWidth
            val wide = room >= 600.dp
            val left = @Composable {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface
                )
                PadDialogText(stringResource(if (console == Console.DS) R.string.console_setup_body_ds else R.string.console_setup_body_dolphin))
                PadDialogText(stringResource(R.string.console_setup_later))
            }
            val buttons = @Composable {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    GhostButton(label = stringResource(R.string.console_setup_cancel), onClick = onDismiss)
                    PrimaryButton(label = confirm, onClick = {
                        ConsoleSetup.save(context, console, v.copy(name = v.name.trim().ifEmpty { profileName.take(ConsoleSetup.NAME_MAX) }))
                        onDone()
                    })
                }
            }
            val settings = @Composable {
                if (console == Console.DS) PadTextField(
                    value = v.name,
                    onValueChange = { v = v.copy(name = it.take(ConsoleSetup.NAME_MAX)) },
                    label = stringResource(R.string.console_setup_name),
                    supportingText = { Text("${v.name.length}/${ConsoleSetup.NAME_MAX}") }
                )
                val tags = ConsoleSetup.languages(console)
                Turn(stringResource(R.string.console_setup_language), SettingGlyph.Globe, ConsoleSetup.languageNames.getValue(tags[v.language]), v.language, tags.size.takeIf { it <= 6 } ?: 0, preferred = true) {
                    v = v.copy(language = (v.language + it).mod(tags.size))
                }
                if (console == Console.DS) {
                    val colours = stringArrayResource(R.array.ds_colours)
                    Turn(stringResource(R.string.console_setup_colour), SettingGlyph.Brush, colours[v.colour], v.colour, 0, swatch = Color(ConsoleSetup.dsColours[v.colour])) {
                        v = v.copy(colour = (v.colour + it).mod(colours.size))
                    }
                    Turn(stringResource(R.string.console_setup_day), SettingGlyph.Clock, v.day.toString(), v.day - 1, 0) {
                        v = v.copy(day = (v.day - 1 + it).mod(31) + 1)
                    }
                    val month = Month.of(v.month).getDisplayName(TextStyle.FULL, locale).replaceFirstChar { it.titlecase(locale) }
                    Turn(stringResource(R.string.console_setup_month), SettingGlyph.Clock, month, v.month - 1, 0) {
                        v = v.copy(month = (v.month - 1 + it).mod(12) + 1)
                    }
                }
                if (console == Console.WII) {
                    val codes = ConsoleSetup.countries.entries.toList()
                    val at = codes.indexOfFirst { it.value == v.country }.coerceAtLeast(0)
                    Turn(stringResource(R.string.console_setup_country), SettingGlyph.Globe, Locale("", codes[at].key).getDisplayCountry(locale), at, 0) {
                        v = v.copy(country = codes[(at + it).mod(codes.size)].value)
                    }
                    Turn(stringResource(R.string.console_setup_screen), SettingGlyph.Screen, if (v.widescreen) "16:9" else "4:3", if (v.widescreen) 0 else 1, 2) {
                        v = v.copy(widescreen = !v.widescreen)
                    }
                }
            }
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                Column(Modifier.width(room * 0.38f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    left()
                    Spacer(Modifier.height(6.dp))
                    buttons()
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { settings() }
            } else Column(Modifier.fadingScroll(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                left()
                settings()
                buttons()
            }
        }
    }
}

@Composable
private fun Turn(label: String, glyph: SettingGlyph, value: String, step: Int, steps: Int, swatch: Color? = null, preferred: Boolean = false, turn: (Int) -> Unit) {
    OnbLine(
        label = label,
        mark = Mark.of(glyph),
        onClick = null,
        preferred = preferred,
        cycle = CardCycle(value, step, steps) { Sfx.click(); turn(it) },
        trailing = swatch?.let { { Box(Modifier.size(18.dp).clip(CircleShape).background(it)) } },
    )
}
