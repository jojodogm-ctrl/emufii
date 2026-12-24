package eu.emufii.app.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.screens.settings.LineToggle
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.drawSettingGlyph

/** The page while the player arranges it: each block is then one stop, and one of them at a time shows its look. */
internal class PageEdit {
    var on by mutableStateOf(false)
        private set

    /** The block whose look is open. */
    var block by mutableStateOf<String?>(null)
        private set

    /** The block the cursor goes back to when its look closes. */
    var last: String? = null
        private set

    /** The block under the cursor, which A would open. */
    var under by mutableStateOf<String?>(null)
        private set

    fun start() {
        last = null
        block = null
        under = null
        on = true
    }

    fun over(id: String, here: Boolean) {
        if (here) under = id else if (under == id) under = null
    }

    fun open(id: String) {
        last = id
        block = id
    }

    /** One step back: out of a block's look, then out of the arranging. */
    fun back() {
        if (block != null) block = null else on = false
    }

    fun end() {
        block = null
        under = null
        on = false
    }
}

/**
 * A block's look, line by line: Left and Right turn a value, A flips a switch, and the block follows at once. A pile
 * has no spine to stand on and a game alone nothing to be spaced from, so those lines are left out.
 */
@Composable
internal fun LookLines(block: PageBlock, live: Boolean, onLook: (BlockLook) -> Unit, modifier: Modifier = Modifier) {
    val look = block.look
    fun set(next: BlockLook) {
        if (next == look) return
        Sfx.click()
        onLook(next)
    }
    val overlap = block !is PageBlock.Piles
    val spacing = if (overlap) look.spacingPercent else look.spacingPercent.coerceAtLeast(0)
    val covers = stringResource(R.string.page_look_covers)
    val spines = stringResource(R.string.page_look_spines)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        CardLine(
            stringResource(R.string.page_look_size), { drawSettingGlyph(SettingGlyph.Scale, it) }, { set(look.sized(1)) }, live,
            preferred = true, plain = true,
            cycle = CardCycle("${look.sizePercent} %", look.sizeAt, BlockLook.SIZES) { set(look.sized(it)) },
        )
        if (block !is PageBlock.Game) CardLine(
            stringResource(R.string.page_look_spacing), { drawSettingGlyph(SettingGlyph.Layout, it) }, { set(look.spaced(1, overlap)) }, live,
            plain = true,
            cycle = CardCycle(
                when {
                    spacing < 0 -> stringResource(R.string.page_look_overlap, -spacing)
                    spacing == 0 -> stringResource(R.string.page_look_touching)
                    else -> stringResource(R.string.page_look_apart, spacing)
                },
                0, 0,
            ) { set(look.spaced(it, overlap)) },
        )
        if (block !is PageBlock.Piles) CardLine(
            stringResource(R.string.page_look_standing), { drawSettingGlyph(SettingGlyph.Shelf, it) }, { set(look.copy(spines = !look.spines)) }, live,
            plain = true,
            cycle = CardCycle(if (look.spines) spines else covers, if (look.spines) 1 else 0, 2, listOf(covers, spines)) { set(look.copy(spines = !look.spines)) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            // A hair wider than its neighbour: Down off the line above goes to the nearer centre, and so to the first of the two.
            CardLine(
                stringResource(R.string.page_look_plate), { drawSettingGlyph(SettingGlyph.Card, it) }, { set(look.copy(plate = !look.plate)) }, live,
                plain = true, modifier = Modifier.weight(1.02f), role = Role.Switch, trailing = { LineToggle(look.plate) },
            )
            CardLine(
                stringResource(R.string.page_look_names), { drawSettingGlyph(SettingGlyph.Text, it) }, { set(look.copy(names = !look.names)) }, live,
                plain = true, modifier = Modifier.weight(1f), role = Role.Switch, trailing = { LineToggle(look.names) },
            )
        }
    }
}
