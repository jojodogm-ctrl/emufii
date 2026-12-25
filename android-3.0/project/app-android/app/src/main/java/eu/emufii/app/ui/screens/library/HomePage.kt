package eu.emufii.app.ui.screens.library

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import eu.emufii.app.ui.nav.NavDir
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** How a block draws its games. Every part is the player's to set, block by block. */
internal data class BlockLook(
    /** The cases beside the home row's: 1 is the same size. */
    val size: Float = 1f,
    /** The gap between two cases, in case widths. Below zero they overlap by as much. */
    val spacing: Float = SPACING,
    /** Stood on their spines, like books on a shelf. */
    val spines: Boolean = false,
    val plate: Boolean = true,
    val names: Boolean = true,
) {
    /** From one case's edge to the next one's, for cases [width] wide: never less than a strip of each shows. */
    fun step(width: Float): Float = width * (1f + spacing.coerceIn(SPACING_MIN, SPACING_MAX))

    fun fitted(): BlockLook = copy(
        size = if (size.isFinite()) size.coerceIn(SIZE_MIN, SIZE_MAX) else 1f,
        spacing = if (spacing.isFinite()) spacing.coerceIn(SPACING_MIN, SPACING_MAX) else SPACING,
    )

    /** The size in hundredths, on the step a pad moves it by. */
    val sizePercent: Int get() = snapped(size, SIZE_STEP)

    /** Which of the [SIZES] it is, from the smallest. */
    val sizeAt: Int get() = (sizePercent - Math.round(SIZE_MIN * 100f)) / SIZE_STEP

    /** The spacing in hundredths of a case's width, on the step a pad moves it by: below zero, the overlap. */
    val spacingPercent: Int get() = snapped(spacing, SPACING_STEP)

    /** [by] steps bigger, or smaller below zero, stopping at either end. */
    fun sized(by: Int): BlockLook = copy(size = (sizePercent + by * SIZE_STEP) / 100f).fitted()

    /** [by] steps further apart, or closer below zero, stopping at either end: edge to edge is one, without [overlap]. */
    fun spaced(by: Int, overlap: Boolean = true): BlockLook =
        copy(spacing = ((spacingPercent + by * SPACING_STEP) / 100f).coerceAtLeast(if (overlap) SPACING_MIN else 0f)).fitted()

    private fun snapped(value: Float, step: Int): Int = Math.round(value * 100f / step) * step

    companion object {
        const val SIZE_MIN = 0.4f
        const val SIZE_MAX = 1.6f
        const val SIZE_STEP = 10
        val SIZES: Int = (Math.round(SIZE_MAX * 100f) - Math.round(SIZE_MIN * 100f)) / SIZE_STEP + 1
        const val SPACING = 0.1f
        const val SPACING_MIN = -0.85f
        const val SPACING_MAX = 1f
        const val SPACING_STEP = 5
    }
}

/** A block of the page under the home row. [span] is how many of the page's columns it takes. */
internal sealed interface PageBlock {
    val id: String
    val span: Int
    val look: BlockLook

    fun looking(look: BlockLook): PageBlock

    fun spanning(span: Int): PageBlock

    /** Piles side by side: the ones named, in that order, or every pile the shelf stands when none is. */
    data class Piles(
        override val id: String,
        val piles: List<PileId> = emptyList(),
        override val span: Int = HomePage.COLUMNS,
        override val look: BlockLook = BlockLook(),
    ) : PageBlock {
        override fun looking(look: BlockLook) = copy(look = look)
        override fun spanning(span: Int) = copy(span = span)
    }

    /** A row of games that scrolls sideways: a pile's, or every game's. [recent], the ones played last come first. */
    data class Shelf(
        override val id: String,
        val source: PileId? = null,
        val recent: Boolean = false,
        override val span: Int = HomePage.COLUMNS,
        override val look: BlockLook = BlockLook(),
    ) : PageBlock {
        override fun looking(look: BlockLook) = copy(look = look)
        override fun spanning(span: Int) = copy(span = span)
    }

    /** One game on its own, by the key its settings follow: read through [pinned], which finds it again in a group. */
    data class Game(
        override val id: String,
        val game: String,
        override val span: Int = 1,
        override val look: BlockLook = BlockLook(),
    ) : PageBlock {
        override fun looking(look: BlockLook) = copy(look = look)
        override fun spanning(span: Int) = copy(span = span)
    }

    data class Apps(
        override val id: String,
        override val span: Int = HomePage.COLUMNS,
        override val look: BlockLook = BlockLook(),
    ) : PageBlock {
        override fun looking(look: BlockLook) = copy(look = look)
        override fun spanning(span: Int) = copy(span = span)
    }

    data class App(
        override val id: String,
        val app: String,
        override val span: Int = 1,
        override val look: BlockLook = BlockLook(),
    ) : PageBlock {
        override fun looking(look: BlockLook) = copy(look = look)
        override fun spanning(span: Int) = copy(span = span)
    }

    /** A picture of the asset bank on its own, by its id there. It starts [game], named as in [Game], or nothing. */
    data class Picture(
        override val id: String,
        val asset: String,
        val game: String? = null,
        override val span: Int = 1,
        override val look: BlockLook = BlockLook(),
    ) : PageBlock {
        override fun looking(look: BlockLook) = copy(look = look)
        override fun spanning(span: Int) = copy(span = span)
    }

    /** Emufii's own pages, each as a round key: the [pages] named, or every one when none is. */
    data class Shortcuts(
        override val id: String,
        val pages: List<String> = emptyList(),
        override val span: Int = 3,
        override val look: BlockLook = BlockLook(),
    ) : PageBlock {
        override fun looking(look: BlockLook) = copy(look = look)
        override fun spanning(span: Int) = copy(span = span)

        fun holds(page: String): Boolean = pages.isEmpty() || page in pages

        fun toggled(page: String, all: List<String>): Shortcuts {
            val held = pages.ifEmpty { all }
            val next = if (page in held) held - page else held + page
            return if (next.isEmpty()) this else copy(pages = if (next.containsAll(all)) emptyList() else next)
        }
    }
}

internal data class PageSlot(val block: PageBlock, val line: Int, val at: Float, val wide: Float)

/**
 * The entry a pinned [key] names: the game whose key it is, else the one that now stands for the dump it was. The page
 * is not rewritten when dumps group, so a game that leaves its group is found under its own key again.
 */
internal fun <T> pinned(entries: List<T>, key: String, own: (T) -> String, dumps: (T) -> List<String>): T? =
    entries.firstOrNull { own(it) == key } ?: entries.firstOrNull { key in dumps(it) }

internal fun List<eu.emufii.app.library.Rom>.pinned(key: String): eu.emufii.app.library.Rom? =
    pinned(this, key, { it.preferenceKey }) { rom -> rom.versions.map { it.preferenceKey } }

/** The page under the home row: the player's blocks, first to last. With none, the home row is the whole library. */
internal data class HomePage(val blocks: List<PageBlock>) {
    /** The blocks line by line: a line takes them until its columns are full. */
    fun lines(): List<List<PageBlock>> {
        val lines = ArrayList<MutableList<PageBlock>>()
        var room = 0
        for (block in blocks) {
            val span = block.columns
            if (span > room) {
                lines += ArrayList<PageBlock>()
                room = COLUMNS
            }
            lines.last() += block
            room -= span
        }
        return lines
    }

    /**
     * Where the [shown] blocks stand. Each keeps the line it has among all of them, so the page is the one its owner
     * arranged: the columns of a block left out go to its neighbours, and a line that shows nothing takes no room. A
     * line its owner left short keeps its gap.
     */
    fun slots(shown: (PageBlock) -> Boolean = { true }): List<PageSlot> {
        val slots = ArrayList<PageSlot>()
        var at = 0
        for (line in lines()) {
            val stands = line.filter(shown)
            if (stands.isEmpty()) continue
            val stretch = line.sumOf { it.columns } / stands.sumOf { it.columns }.toFloat()
            var from = 0f
            for (block in stands) {
                slots += PageSlot(block, at, from, block.columns * stretch)
                from += block.columns * stretch
            }
            at++
        }
        return slots
    }

    /** The page with block [id] replaced by what [change] makes of it. */
    fun changed(id: String, change: (PageBlock) -> PageBlock): HomePage =
        HomePage(blocks.map { if (it.id == id) change(it) else it })

    fun plus(block: PageBlock, after: String? = null): HomePage? {
        if (blocks.size >= BLOCKS_MAX) return null
        val behind = blocks.indexOfFirst { it.id == after }
        val at = if (behind < 0) blocks.size else behind + 1
        return HomePage(blocks.take(at) + block + blocks.drop(at))
    }

    fun without(id: String): HomePage = HomePage(blocks.filter { it.id != id })

    fun without(pile: PileId): HomePage = HomePage(
        blocks.mapNotNull { block ->
            when {
                block is PageBlock.Shelf && block.source == pile -> null
                block is PageBlock.Piles && pile in block.piles -> block.copy(piles = block.piles - pile).takeIf { it.piles.isNotEmpty() }
                else -> block
            }
        }
    )

    fun newId(): String = generateSequence(blocks.size) { it + 1 }.map { "block-$it" }.first { id -> blocks.none { it.id == id } }

    /**
     * Block [id] moved one step in [dir], or null when nothing lies that way. Left and Right change places with the
     * neighbour, across lines too; Up and Down take the place nearest its column on the next line, where the fewest
     * lines come of it.
     */
    fun moved(id: String, dir: NavDir): HomePage? {
        val from = blocks.indexOfFirst { it.id == id }
        if (from < 0) return null
        if (dir.isHorizontal) return put(from, from + if (dir == NavDir.Left) -1 else 1)
        val here = slots()[from]
        return blocks.indices.mapNotNull { to ->
            val page = put(from, to) ?: return@mapNotNull null
            val slots = page.slots()
            val lines = if (dir == NavDir.Up) here.line - slots[to].line else slots[to].line - here.line
            if (lines < 1) null else Landing(page, lines, abs(slots[to].at - here.at), slots.last().line, abs(to - from))
        }.minWithOrNull(compareBy({ it.lines }, { it.aside }, { it.length }, { it.far }))?.page
    }

    fun movedTo(id: String, other: String): HomePage? =
        put(blocks.indexOfFirst { it.id == id }, blocks.indexOfFirst { it.id == other })

    private fun put(from: Int, to: Int): HomePage? {
        if (from !in blocks.indices || to !in blocks.indices || from == to) return null
        return HomePage(blocks.toMutableList().apply { add(to, removeAt(from)) })
    }

    private class Landing(val page: HomePage, val lines: Int, val aside: Float, val length: Int, val far: Int)

    private val PageBlock.columns: Int get() = span.coerceIn(1, COLUMNS)

    companion object {
        const val COLUMNS = 6
        const val BLOCKS_MAX = 48

        /**
         * What a player who arranged nothing finds: every pile on one line, the games played last beside the whole
         * library stood on its spines, then the games played online beside the apps. The three lines fill the screen.
         */
        val Shipped = HomePage(
            listOf(
                PageBlock.Piles("piles", look = BlockLook(size = 0.6f)),
                PageBlock.Shelf("recent", recent = true, span = 3, look = BlockLook(size = 0.8f)),
                PageBlock.Shelf("all", span = 3, look = BlockLook(size = 0.8f, spines = true)),
                PageBlock.Shelf("online", PileId.Online, span = 3, look = BlockLook(size = 0.8f)),
                PageBlock.Apps("apps", span = 3, look = BlockLook(size = 0.8f)),
            ),
        )
    }
}

internal object HomePages {
    private var prefs: SharedPreferences? = null

    private val _page = MutableStateFlow(HomePage.Shipped)
    val page: StateFlow<HomePage> = _page.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _page.value = decode(p.getString(PAGE, null)) ?: HomePage.Shipped
    }

    fun set(page: HomePage) {
        val fitted = decode(encode(page)) ?: return
        _page.value = fitted
        prefs?.edit { putString(PAGE, encode(fitted)) }
    }

    fun forget(pile: PileId) = set(page.value.without(pile))

    /** Puts a picture of the asset bank at the page's end, starting [game] if it is given one: false once the page is full. */
    fun pin(asset: String, game: String? = null): Boolean {
        val page = page.value
        set(page.plus(PageBlock.Picture(page.newId(), asset, game, look = PictureLook)) ?: return false)
        return true
    }

    fun reset() {
        _page.value = HomePage.Shipped
        prefs?.edit { remove(PAGE) }
    }

    fun encode(page: HomePage): String = JSONObject().put("v", VERSION).put(
        "blocks",
        JSONArray().apply {
            for (block in page.blocks) {
                val stored = JSONObject().put("id", block.id).put("span", block.span).put(
                    "look",
                    JSONObject().put("size", block.look.size.toDouble()).put("spacing", block.look.spacing.toDouble())
                        .put("spines", block.look.spines).put("plate", block.look.plate).put("names", block.look.names),
                )
                when (block) {
                    is PageBlock.Piles -> stored.put("kind", PILES).put("piles", JSONArray(block.piles.map { it.token }))
                    is PageBlock.Shelf -> stored.put("kind", SHELF).put("recent", block.recent).apply { block.source?.let { put("source", it.token) } }
                    is PageBlock.Game -> stored.put("kind", GAME).put("game", block.game)
                    is PageBlock.Apps -> stored.put("kind", APPS)
                    is PageBlock.App -> stored.put("kind", APP).put("app", block.app)
                    is PageBlock.Picture -> stored.put("kind", PICTURE).put("asset", block.asset).put("game", block.game)
                    is PageBlock.Shortcuts -> stored.put("kind", SHORTCUTS).put("pages", JSONArray(block.pages))
                }
                put(stored)
            }
        },
    ).toString()

    /**
     * Null when nothing readable is stored. Block by block: one this version does not know, or a damaged one, costs
     * itself, and a pile that names nothing here is dropped from its block.
     */
    fun decode(text: String?): HomePage? {
        val stored = runCatching { JSONObject(text ?: return null).getJSONArray("blocks") }.getOrNull() ?: return null
        val seen = HashSet<String>()
        return HomePage((0 until stored.length()).mapNotNull { i ->
            val block = stored.optJSONObject(i) ?: return@mapNotNull null
            val id = block.optString("id").takeIf { it.length in 1..ID_MAX && it !in seen } ?: return@mapNotNull null
            val span = block.optInt("span", HomePage.COLUMNS).coerceIn(1, HomePage.COLUMNS)
            val look = block.optJSONObject("look").let { l ->
                val base = BlockLook()
                if (l == null) base else BlockLook(
                    l.optDouble("size", base.size.toDouble()).toFloat(), l.optDouble("spacing", base.spacing.toDouble()).toFloat(),
                    l.optBoolean("spines", base.spines), l.optBoolean("plate", base.plate), l.optBoolean("names", base.names),
                ).fitted()
            }
            when (block.optString("kind")) {
                PILES -> {
                    val named = block.optJSONArray("piles")
                    PageBlock.Piles(id, (0 until (named?.length() ?: 0)).mapNotNull { PileId.of(named?.optString(it).orEmpty()) }.distinct(), span, look)
                }
                SHELF -> {
                    val source = block.optString("source")
                    if (source.isEmpty()) PageBlock.Shelf(id, null, block.optBoolean("recent"), span, look)
                    else PileId.of(source)?.let { PageBlock.Shelf(id, it, block.optBoolean("recent"), span, look) }
                }
                GAME -> block.optString("game").takeIf { it.isNotEmpty() }?.let { PageBlock.Game(id, it, span, look) }
                APPS -> PageBlock.Apps(id, span, look)
                APP -> block.optString("app").takeIf { it.isNotEmpty() }?.let { PageBlock.App(id, it, span, look) }
                PICTURE -> block.optString("asset").takeIf { it.isNotEmpty() }?.let { asset ->
                    PageBlock.Picture(id, asset, block.optString("game").ifEmpty { null }, span, look)
                }
                SHORTCUTS -> {
                    val pages = block.optJSONArray("pages")
                    PageBlock.Shortcuts(id, (0 until (pages?.length() ?: 0)).map { pages?.optString(it).orEmpty() }.filter { it.isNotEmpty() }.distinct(), span, look)
                }
                else -> null
            }?.also { seen += id }
        }.take(HomePage.BLOCKS_MAX))
    }

    private const val VERSION = 1
    private const val ID_MAX = 36
    private const val PILES = "piles"
    private const val SHELF = "shelf"
    private const val GAME = "game"
    private const val APPS = "apps"
    private const val APP = "app"
    private const val PICTURE = "picture"
    private const val SHORTCUTS = "shortcuts"
    private const val PREFS = "home_page"
    private const val PAGE = "page"
}
