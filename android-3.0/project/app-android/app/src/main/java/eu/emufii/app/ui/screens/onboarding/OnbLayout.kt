package eu.emufii.app.ui.screens.onboarding

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.ui.components.FitColumn
import eu.emufii.app.ui.components.Optional
import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.library.NameFace
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.theme.hairline

/** The step's mark, its place in the walk and its title: the head of every left half. */
@Composable
internal fun StepHead(s: OnbState, page: OnbPage, pages: List<OnbPage>, mark: Mark, tone: SkyTone, title: String, titleSize: Float = 22f) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        StepTile(mark, tone)
        Column {
            Caps(stringResource(R.string.onb_step_of, pages.indexOf(page) + 1, pages.size))
            if (page.optional) Text(stringResource(R.string.onb_optional), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        title,
        fontSize = titleSize.sp,
        lineHeight = (titleSize * 1.12f).sp,
        letterSpacing = (-0.4).sp,
        fontWeight = FontWeight.Black,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis
    )
}

/** Where a skipped step waits, then the dots: the foot of every left half. */
@Composable
internal fun StepFoot(page: OnbPage, pages: List<OnbPage>, later: Int?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (later != null) LaterLine(later)
        Dots(pages.indexOf(page), pages.size)
    }
}

@Composable
internal fun LaterLine(later: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
        MarkIcon(OnbGlyph.Clock.mark, MaterialTheme.colorScheme.onSurfaceVariant, 13.dp, Modifier.padding(top = 1.dp))
        Text(laterText(later), fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * One plate split in two: what and why on the left, the setting on the right. While a key or a name is typed, the
 * keyboard takes the right half and the page's own stops step aside.
 */
@Composable
internal fun SplitPage(
    s: OnbState,
    page: OnbPage,
    pages: List<OnbPage>,
    mark: Mark,
    tone: SkyTone,
    title: String,
    later: Int?,
    left: @Composable ColumnScope.() -> Unit,
    right: @Composable () -> Unit,
) {
    if (LocalSkyLayout.current.isCompact) {
        // Upright, the halves stack at the plate's full width (side by side they were 230 and 100 dp wide) and scroll
        // together when a short phone cannot hold both.
        Column(Modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 16.dp)) {
            Column(Modifier.weight(1f).fillMaxWidth().fadingScroll()) {
                StepHead(s, page, pages, mark, tone, title)
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    left()
                    if (later != null) LaterLine(later)
                }
                Box(Modifier.padding(vertical = 14.dp).fillMaxWidth().height(1.dp).background(hairline()))
                RightHalf(s, Alignment.TopStart, right)
            }
            Spacer(Modifier.height(8.dp))
            Dots(pages.indexOf(page), pages.size)
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val leftWidth: Dp = (maxWidth * 0.36f).coerceIn(230.dp, 330.dp)
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(leftWidth).fillMaxHeight().padding(start = 22.dp, end = 18.dp, top = 18.dp, bottom = 16.dp)) {
                StepHead(s, page, pages, mark, tone, title)
                Spacer(Modifier.height(10.dp))
                // What does not fit steps aside, notes first: the Android window drawn on the left is never cut.
                BoxWithConstraints(Modifier.weight(1f, fill = true).fillMaxWidth(), contentAlignment = Alignment.TopStart) {
                    val room = maxHeight
                    FitColumn(maxHeight = room, spacing = 9.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) { left() }
                        if (later != null) Optional { LaterLine(later) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Dots(pages.indexOf(page), pages.size)
            }
            Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 18.dp).background(hairline()))
            Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 22.dp, vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                RightHalf(s, Alignment.CenterStart, right)
            }
        }
    }
}

/** The setting's half, or the keyboard in its place while a key or a name is typed. */
@Composable
private fun RightHalf(s: OnbState, alignment: Alignment, right: @Composable () -> Unit) {
    val live = LocalOnbLive.current
    val moving = rememberAnimationsEnabled()
    val typing = s.typing.takeIf { live }
    AnimatedContent(
        targetState = typing,
        transitionSpec = {
            if (!moving) fadeIn(snap()) togetherWith fadeOut(snap())
            else fadeIn(tween(180, 60)) togetherWith fadeOut(tween(110))
        },
        contentKey = { it?.id },
        contentAlignment = alignment,
        label = "onb-typing",
        modifier = Modifier.fillMaxSize()
    ) { t ->
        if (t != null) TypingPane(s, t)
        else CompositionLocalProvider(LocalOnbLive provides (live && s.typing == null)) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = alignment) {
                FitColumn(maxHeight = maxHeight, spacing = 10.dp, modifier = Modifier.fillMaxWidth()) { right() }
            }
        }
    }
}

/** What Android is about to show, drawn under the step's title on both screen modes. */
@Composable
internal fun AndroidAhead(page: OnbPage) {
    val sketch = sketchFor(page) ?: return
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Caps(stringResource(R.string.onb_android_shows))
        Box(Modifier.fadesWhole()) { AndroidSketch(sketch, scale = 0.82f) }
    }
}

@Composable
internal fun RestrictedNote() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) SmallNote(stringResource(R.string.onb_restricted))
}

/**
 * A permission's right half: why, what refusing costs, the page's own lines, then the button and the state. The
 * notes go first when the plate runs short; the button never does.
 */
@Composable
internal fun PermRight(
    s: OnbState,
    page: OnbPage,
    why: String,
    without: String?,
    stateTone: Tone,
    stateLabel: String,
    actionLabel: String,
    granted: Boolean,
    onAsk: () -> Unit,
    nav: OnbNav,
    later: Int?,
    notes: List<String> = emptyList(),
    extra: (@Composable () -> Unit)? = null,
    laterFirst: Boolean = false,
    extraIndent: Boolean = true,
) {
    val refused = page in s.refused && !granted
    Fact(OnbGlyph.Spark.mark, stringResource(R.string.onb_why), why, accentInk(), accentInk().copy(alpha = 0.13f))
    if (without != null) Fact(
        OnbGlyph.Cross.mark,
        stringResource(R.string.onb_if_refused),
        without,
        if (refused) warnInk() else MaterialTheme.colorScheme.onSurfaceVariant,
        if (refused) warnInk().copy(alpha = 0.14f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    )
    extra?.let { Box(Modifier.padding(start = if (extraIndent) 32.dp else 0.dp)) { it() } }
    notes.forEach { note -> Optional { SmallNote(note, Modifier.padding(start = 32.dp)) } }
    val next = stringResource(R.string.onb_next)
    // Wraps rather than cuts: upright, the state pill had no room left beside the two buttons.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        PagePrimary(page, s, if (granted) next else actionLabel, preferred = !laterFirst || granted, publish = !laterFirst || granted, sizedFor = listOf(next, actionLabel)) {
            if (granted) nav.next() else {
                s.returnTo = PRIMARY_ID
                onAsk()
            }
        }
        if (laterFirst && !granted) LaterFirst(page, s, nav)
        else if (touchLater(page, granted, laterFirst)) OnbButton(stringResource(R.string.onb_later), nav.skip, kind = ButtonKind.GHOST)
        StatePill(stateTone, stateLabel)
    }
    if (refused && later != null) SmallNote(laterText(later), warn = true)
}

/** A skippable permission page must be leavable by touch too, not only with the pad's X: a visible "Later". */
internal fun touchLater(page: OnbPage, granted: Boolean, laterFirst: Boolean): Boolean =
    !granted && !laterFirst && page.skippable

@Composable
internal fun TypingPane(s: OnbState, t: OnbTyping) {
    val clipboard = LocalClipboardManager.current
    val problem = t.check(s.entry.text)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        NameFace(
            entry = s.entry,
            enabled = true,
            onDone = { s.saveTyping() },
            title = t.title,
            hint = problem ?: t.hint,
            hintInk = if (problem != null) warnInk() else MaterialTheme.colorScheme.onSurfaceVariant,
            beforeKeys = {
                if (t.paste) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.weight(1f)) {
                        OnbLine(stringResource(R.string.settings_entry_paste), Mark.of(SettingGlyph.List), onClick = { clipboard.getText()?.text?.let { s.entry.paste(it) } })
                    }
                    Box(Modifier.weight(1f)) {
                        OnbLine(stringResource(R.string.settings_entry_clear), Mark.of(SettingGlyph.Trash), onClick = { s.entry.clear() })
                    }
                }
            },
            footer = false,
            masked = t.masked,
        )
    }
}

internal const val LATER_ID = "later"
