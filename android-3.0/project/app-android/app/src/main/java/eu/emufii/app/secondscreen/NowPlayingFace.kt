package eu.emufii.app.secondscreen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.app.library.NowPlaying
import eu.emufii.app.library.PlayJournal
import eu.emufii.app.library.PlayLog
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.ui.screens.library.HeroBackdrop
import eu.emufii.app.ui.screens.library.HeroLogo
import eu.emufii.app.ui.screens.library.coverTone
import eu.emufii.app.ui.theme.accentUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * DS and 3DS emulators put the touch screen on this display themselves: a face there would cover the game's
 * own bottom screen.
 */
fun NowPlaying.fitsPanel(): Boolean = console != Console.DS && console != Console.THREE_DS

/** The rear panel while the emulator holds the top screen: the game's art, its logo, how long this sitting has run. */
@Composable
fun NowPlayingFace(playing: NowPlaying, sessionCode: String?) {
    val context = LocalContext.current
    val rom by produceState<Rom?>(null, playing.key) {
        value = withContext(Dispatchers.IO) {
            runCatching { RomsRepository.get(context).cachedOrScan() }.getOrDefault(emptyList())
                .firstOrNull { PlayLog.keyOf(it) == playing.key }
        }
    }
    val before by produceState(0L to 0L, playing.key) {
        value = withContext(Dispatchers.IO) {
            val journal = PlayJournal(PlayLog.sessions(), PlayLog.totals(), LocalDate.now(), ZoneId.systemDefault())
            journal.days(1).first().ms to (PlayLog.stats(playing.key)?.totalMs ?: 0L)
        }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(playing.since) {
        while (true) {
            now = System.currentTimeMillis()
            delay(TICK_MS)
        }
    }
    val sitting = (now - playing.since).coerceAtLeast(0L)
    val (today, total) = before
    val accent = rom?.let { coverTone(it) } ?: accentUi()

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        HeroBackdrop(rom, Modifier.fillMaxSize(), floorFrom = 1f)
        val logoWidth = maxWidth * 0.62f
        val logoHeight = maxHeight * 0.34f
        Column(
            Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
                Text(
                    stringResource(R.string.now_playing).uppercase(),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }
            if (rom != null) {
                HeroLogo(rom, maxWidth = logoWidth, maxHeight = logoHeight, fontSize = 40.sp)
            } else {
                Text(
                    playing.name.orEmpty(),
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(44.dp), verticalAlignment = Alignment.Bottom) {
                Stat(stringResource(R.string.now_playing_sitting), clock(sitting), big = true)
                Stat(stringResource(R.string.now_playing_today), clock(today + sitting))
                Stat(stringResource(R.string.now_playing_total), clock(total + sitting))
                if (sessionCode != null) Stat(stringResource(R.string.now_playing_session), sessionCode)
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, big: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            fontSize = if (big) 40.sp else 24.sp,
            fontWeight = FontWeight.Black,
            color = Color.White,
            maxLines = 1
        )
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White.copy(alpha = 0.7f),
            maxLines = 1
        )
    }
}

@Composable
private fun clock(ms: Long): String {
    val minutes = (ms / 60_000L).toInt()
    return if (minutes < 60) stringResource(R.string.play_minutes, minutes)
    else stringResource(R.string.play_hours, minutes / 60, minutes % 60)
}

private const val TICK_MS = 15_000L
