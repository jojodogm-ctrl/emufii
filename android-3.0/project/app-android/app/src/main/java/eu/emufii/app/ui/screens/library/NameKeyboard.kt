package eu.emufii.app.ui.screens.library

import android.view.KeyEvent

import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setText
import androidx.compose.ui.text.AnnotatedString
import eu.emufii.app.ui.nav.navTarget
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi

internal enum class KeyLayer { Letters, Symbols, Accents }

/** A name being typed with the pad: held by the library screen, whose shortcuts (B, X, Y, Start) act on it. */
@Stable
internal class NameEntry {
    var text by mutableStateOf("")
        private set
    var shift by mutableStateOf(false)
    var layer by mutableStateOf(KeyLayer.Letters)

    private var limit = NAME_MAX

    fun start(name: String, max: Int = NAME_MAX) {
        limit = max
        text = name.take(max)
        shift = false
        layer = KeyLayer.Letters
    }

    fun replace(value: String) {
        text = value.take(limit)
    }

    fun type(key: String) {
        if (text.length >= limit) return
        text += if (shift) key.uppercase() else key
        shift = false
    }

    /** False once there is nothing left to erase: B then leaves. */
    fun paste(clip: String) {
        text = (text + clip.trim()).take(limit)
        shift = false
    }

    fun clear() {
        text = ""
    }

    fun erase(): Boolean {
        if (text.isEmpty()) return false
        text = text.dropLast(1)
        return true
    }
}

/** The name as typed so far, with a blinking caret. */
@Composable
internal fun NameLine(text: String, size: TextUnit, modifier: Modifier = Modifier,
    ink: Color = MaterialTheme.colorScheme.onSurface, caretInk: Color = accentUi()) {
    val blink = rememberInfiniteTransition(label = "name-caret")
    val caret by blink.animateFloat(1f, 0f, infiniteRepeatable(tween(CARET_MS), RepeatMode.Reverse), label = "name-caret-alpha")
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            fontSize = size,
            fontWeight = FontWeight.Black,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.StartEllipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Box(
            Modifier
                .padding(start = 2.dp)
                .width(2.5.dp)
                .height(with(androidx.compose.ui.platform.LocalDensity.current) { size.toDp() * 1.1f })
                .graphicsLayer { alpha = caret }
                .background(caretInk)
        )
    }
}

private val KeyLayer.rows get() = when (this) {
    KeyLayer.Letters -> LETTERS
    KeyLayer.Symbols -> SYMBOLS
    KeyLayer.Accents -> ACCENTS
}

@Composable
private fun Modifier.nameInput(entry: NameEntry, enabled: Boolean, hint: String): Modifier {
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val type: (KeyEvent) -> Boolean = { key ->
        val character = key.unicodeChar
        when {
            !enabled || key.action != KeyEvent.ACTION_DOWN || key.isCtrlPressed || key.isMetaPressed -> false
            key.keyCode == KeyEvent.KEYCODE_DEL -> { entry.erase(); true }
            character > 0 && Character.isValidCodePoint(character) && !Character.isISOControl(character) -> {
                entry.replace(entry.text + String(Character.toChars(character)))
                true
            }
            else -> false
        }
    }
    return this.onPreviewKeyEvent { type(it.nativeKeyEvent) }
        .navTarget(preferred = true, enabled = enabled, focusable = true, shape = shape, onTextKey = type)
        .semantics {
            contentDescription = hint
            editableText = AnnotatedString(entry.text)
            if (enabled) setText { entry.replace(it.text); true }
        }
}

/** The name face of the game card: the line being typed over an AZERTY keyboard, a layer for figures and one for accents. */
@Composable
internal fun NameFace(
    entry: NameEntry,
    enabled: Boolean,
    onDone: () -> Unit,
    title: String? = stringResource(R.string.edit_name),
    hint: String = stringResource(R.string.card_name_hint),
    hintInk: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    beforeKeys: @Composable () -> Unit = {},
    footer: Boolean = true,
    masked: Boolean = false,
    editable: Boolean = false,
) {
    if (title != null) Text(
        title.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 0.9.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        modifier = Modifier.padding(start = 6.dp, top = 2.dp)
    )
    Box(
        Modifier.fillMaxWidth().then(if (editable) Modifier.nameInput(entry, enabled, hint) else Modifier)
            .background(wellInk(), RoundedCornerShape(PopupTokens.itemCorner)).padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        NameLine(if (masked) "•".repeat(entry.text.length) else entry.text, 17.sp)
    }
    Text(
        hint,
        fontSize = 11.5.sp, lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold,
        color = hintInk,
        modifier = Modifier.padding(start = 6.dp)
    )
    beforeKeys()
    val rows = entry.layer.rows
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = editable && maxWidth < 260.dp * LocalDensity.current.fontScale
        Column(Modifier.fillMaxWidth().padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(KEY_GAP)) {
            if (narrow) {
                rows.flatten().chunked(7).forEach { line ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                        line.forEach { CharKey(it, entry, enabled) }
                        repeat(7 - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                    Key(stringResource(R.string.card_key_shift), enabled, 1f, lit = entry.shift) { entry.shift = !entry.shift }
                    Key("⌫", enabled, 1f, name = stringResource(R.string.card_key_erase)) { entry.erase() }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                    rows[0].forEachIndexed { i, c -> CharKey(c, entry, enabled, preferred = i == 0 && !editable) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                    rows[1].forEach { c -> CharKey(c, entry, enabled) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                    Key(stringResource(R.string.card_key_shift), enabled, lit = entry.shift, weight = 1f) { entry.shift = !entry.shift }
                    rows[2].forEach { c -> CharKey(c, entry, enabled) }
                    Key("⌫", enabled, weight = 1f, name = stringResource(R.string.card_key_erase)) { entry.erase() }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                Key(if (entry.layer == KeyLayer.Symbols) "abc" else "123", enabled, weight = 1f) {
                    entry.layer = if (entry.layer == KeyLayer.Symbols) KeyLayer.Letters else KeyLayer.Symbols
                }
                Key(if (entry.layer == KeyLayer.Accents) "abc" else "é", enabled, weight = 1f) {
                    entry.layer = if (entry.layer == KeyLayer.Accents) KeyLayer.Letters else KeyLayer.Accents
                }
                Key(stringResource(R.string.card_key_space), enabled, weight = 6f) { entry.type(" ") }
                CharKey('.', entry, enabled)
                Key("OK", enabled, weight = 1f, action = true, onClick = onDone)
            }
        }
    }
    if (footer) PopupFooter(
        "A" to stringResource(R.string.card_key_type),
        "B" to stringResource(R.string.card_key_erase),
        "Y" to stringResource(R.string.card_key_shift),
        "X" to stringResource(R.string.card_key_cancel),
        "Start" to "OK",
    )
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.CharKey(c: Char, entry: NameEntry, enabled: Boolean, preferred: Boolean = false) {
    val shown = if (entry.shift) c.uppercaseChar() else c
    Key(shown.toString(), enabled, weight = 1f, preferred = preferred) { entry.type(c.toString()) }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Key(
    label: String,
    enabled: Boolean,
    weight: Float,
    preferred: Boolean = false,
    lit: Boolean = false,
    action: Boolean = false,
    name: String? = null,
    onClick: () -> Unit,
) {
    val fill = when {
        action -> accentUi()
        lit -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
        else -> wellInk()
    }
    val ink = if (action) onAccentUi() else MaterialTheme.colorScheme.onSurface
    Box(
        Modifier
            .weight(weight)
            .heightIn(min = KEY_HEIGHT)
            .then(if (name != null) Modifier.semantics { contentDescription = name } else Modifier)
            .skyTap(RoundedCornerShape(8.dp), enabled = enabled, preferred = preferred, name = name, onClick = onClick)
            .background(fill),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = if (label.length > 1) 12.sp else 15.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1)
    }
}

private val LETTERS = listOf("azertyuiop".toList(), "qsdfghjklm".toList(), "wxcvbn'-".toList())
private val SYMBOLS = listOf("1234567890".toList(), "&!?,;:()+/".toList(), "#@%*_\"=°".toList())
private val ACCENTS = listOf("éèêëàâäùûü".toList(), "ôöîïçñœæßÿ".toList(), "’«»–…¡¿&".toList())

private const val NAME_MAX = 80
private const val CARET_MS = 520
private val KEY_HEIGHT: Dp = 34.dp
private val KEY_GAP: Dp = 5.dp
