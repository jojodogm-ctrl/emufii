package eu.emufii.app.ui.screens.library

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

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

    companion object {
        const val SIZE_MIN = 0.4f
        const val SIZE_MAX = 1.6f
        const val SPACING = 0.12f
        const val SPACING_MIN = -0.85f
        const val SPACING_MAX = 1f
    }
}

/** A block of the page under the home row. [span] is how many of the page's columns it takes. */
internal sealed interface PageBlock {
    val id: String
    val span: Int
    val look: BlockLook

    /** Piles side by side: the ones named, in that order, or every pile the shelf stands when none is. */
    data class Piles(
        override val id: String,
        val piles: List<PileId> = emptyList(),
        override val span: Int = HomePage.COLUMNS,
        override val look: BlockLook = BlockLook(),
    ) : PageBlock

    /** A row of games that scrolls sideways: a pile's, or every game's. [recent], the ones played last come first. */
    data class Shelf(
        override val id: String,
        val source: PileId? = null,
        val recent: Boolean = false,
        override val span: Int = HomePage.COLUMNS,
        override val look: BlockLook = BlockLook(),
    ) : PageBlock

    /** One game on its own, by the key its settings follow: read through [pinned], which finds it again in a group. */
    data class Game(
        override val id: String,
        val game: String,
        override val span: Int = 1,
        override val look: BlockLook = BlockLook(),
    ) : PageBlock
}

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
            val span = block.span.coerceIn(1, COLUMNS)
            if (span > room) {
                lines += ArrayList<PageBlock>()
                room = COLUMNS
            }
            lines.last() += block
            room -= span
        }
        return lines
    }

    companion object {
        const val COLUMNS = 4

        /** What a player who arranged nothing finds: every pile, on one line. */
        val Shipped = HomePage(listOf(PageBlock.Piles("piles")))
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
                else -> null
            }?.also { seen += id }
        }.take(BLOCKS_MAX))
    }

    private const val VERSION = 1
    private const val ID_MAX = 36
    private const val BLOCKS_MAX = 48
    private const val PILES = "piles"
    private const val SHELF = "shelf"
    private const val GAME = "game"
    private const val PREFS = "home_page"
    private const val PAGE = "page"
}
