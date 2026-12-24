package eu.emufii.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.color
import eu.emufii.app.ui.sky.fadedOff
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.plateColors

/**
 * The code keypad: every key is a stop of its own, so the pad, a finger and the rear panel's virtual cursor
 * all reach it the same way. [onErase] adds a wide key after Z: a finger has no B button.
 */
@Composable
fun EmufiiCodeKeyboard(
    onKey: (Char) -> Unit,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    onErase: (() -> Unit)? = null,
    eraseLabel: String? = null,
    canErase: Boolean = true,
    /** The landing key gets the page's `preferred` mark. */
    preferred: Boolean = false,
    /** Kept for the old rear-panel face; it only tints that key. */
    pilotCursor: Pair<Int, Int>? = null,
    /** Height over width; the rear panel is short on width and long on room, so its keys stand taller. */
    keyAspect: Float = KEY_ASPECT,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val keyWidth = (maxWidth - KEY_GAP * (CODE_COLUMNS - 1)) / CODE_COLUMNS
        val roomPerRow = (maxHeight - KEY_GAP * (CODE_ROWS.size - 1)) / CODE_ROWS.size
        val keyHeight = minOf(keyWidth * keyAspect, roomPerRow).coerceAtLeast(MIN_KEY)

        Column(
            verticalArrangement = Arrangement.spacedBy(KEY_GAP),
            modifier = Modifier.width(keyWidth * CODE_COLUMNS + KEY_GAP * (CODE_COLUMNS - 1))
        ) {
            CODE_ROWS.forEachIndexed { rowIndex, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(KEY_GAP), modifier = Modifier.fillMaxWidth()) {
                    val erasing = onErase != null && rowIndex == ERASE_ROW
                    val margin = if (erasing) 0f else (CODE_COLUMNS - row.size) / 2f
                    if (margin > 0f) Spacer(Modifier.weight(margin).height(keyHeight))
                    row.forEachIndexed { keyIndex, label ->
                        Key(
                            label = label,
                            onClick = { onKey(label.first()) },
                            height = keyHeight,
                            lit = pilotCursor == rowIndex to keyIndex,
                            preferred = preferred && rowIndex == 0 && keyIndex == 0,
                        )
                    }
                    if (erasing) {
                        Key(
                            label = "⌫",
                            onClick = { onErase?.invoke() },
                            height = keyHeight,
                            weight = (CODE_COLUMNS - row.size).toFloat(),
                            enabled = canErase,
                            spoken = eraseLabel,
                            quiet = true,
                        )
                    } else if (margin > 0f) Spacer(Modifier.weight(margin).height(keyHeight))
                }
            }
        }
    }
}

@Composable
private fun RowScope.Key(
    label: String,
    onClick: () -> Unit,
    height: Dp,
    lit: Boolean = false,
    preferred: Boolean = false,
    weight: Float = 1f,
    enabled: Boolean = true,
    spoken: String? = null,
    quiet: Boolean = false,
) {
    val dark = LocalEmufiiDarkTheme.current
    val oled = LocalEmufiiOledTheme.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val coral = SkyTone.Coral.color()
    val face = when {
        pressed || lit -> coral.copy(alpha = if (dark) 0.30f else 0.20f)
        quiet -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
        else -> plateColors(dark, oled).first()
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .weight(weight)
            .height(height)
            .skyTap(KeyShape, enabled = enabled, preferred = preferred, interaction = interaction, name = spoken, onClick = onClick)
            .background(face)
            .fadedOff(enabled, 0.4f)
            .then(if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier)
    ) {
        Text(
            label,
            fontSize = when {
                height < 40.dp -> 15.sp
                height < 48.dp -> 18.sp
                else -> 21.sp
            },
            fontWeight = FontWeight.ExtraBold,
            color = if (quiet) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false
        )
    }
}

internal val CODE_ROWS = listOf(
    listOf("A", "B", "C", "D", "E", "F", "G", "H", "I", "J"),
    listOf("K", "L", "M", "N", "O", "P", "Q", "R", "S", "T"),
    listOf("U", "V", "W", "X", "Y", "Z"),
    listOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9"),
)

private const val ERASE_ROW = 2
private const val CODE_COLUMNS = 10
internal const val KEY_ASPECT = 0.86f
private val KEY_GAP = 5.dp
private val MIN_KEY = 30.dp
private val KeyShape = RoundedCornerShape(10.dp)
