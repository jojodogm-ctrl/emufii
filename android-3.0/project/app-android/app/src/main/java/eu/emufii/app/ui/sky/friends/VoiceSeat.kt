package eu.emufii.app.ui.sky.friends

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import eu.emufii.app.party.VoiceMode
import eu.emufii.app.social.PartyMemberUi
import eu.emufii.app.social.Presence
import eu.emufii.app.ui.screens.library.errorTone
import eu.emufii.app.ui.screens.library.plateInk

/** A party member's face as the overlay's bubbles draw it: faded outside the party's call, a badge saying where they talk. */
@Composable
internal fun SeatFace(member: PartyMemberUi, size: Dp, talk: State<Float>, modifier: Modifier = Modifier, presence: Presence? = null) {
    val away = member.voice != VoiceMode.EMUFII
    Box(modifier.size(size)) {
        Face(
            member.name, member.avatar, size, presence, talk.takeIf { member.speaking },
            if (away) Modifier.graphicsLayer { alpha = AWAY_ALPHA } else Modifier, frame = member.frame
        )
        if (away || member.micMuted) {
            val badge = (size.value * 0.46f).coerceIn(13f, 18f).dp
            val secondary = MaterialTheme.colorScheme.onSurfaceVariant
            val muted = errorTone()
            // Top right: the bottom right corner is the presence dot's.
            Box(
                Modifier.align(Alignment.TopEnd).graphicsLayer { translationX = 3.dp.toPx(); translationY = -3.dp.toPx() }
                    .size(badge).clip(CircleShape).background(plateInk()),
                contentAlignment = Alignment.Center
            ) {
                when {
                    member.voice == VoiceMode.DISCORD -> DiscordMark(secondary, badge * 0.62f)
                    member.voice == VoiceMode.NONE -> Canvas(Modifier.size(badge * 0.62f)) { Glyphs.phonesOff(this, secondary) }
                    else -> Canvas(Modifier.size(badge * 0.62f)) { Glyphs.micOff(this, muted) }
                }
            }
        }
    }
}

private const val AWAY_ALPHA = 0.55f
