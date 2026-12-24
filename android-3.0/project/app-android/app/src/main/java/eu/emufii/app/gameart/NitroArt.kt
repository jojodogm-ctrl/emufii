package eu.emufii.app.gameart

import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Files of one game that draw together: [tiles], their [palette], and the [cells] that assemble them when the game
 * has any. The paths are those inside [archive], or inside the game when it is null.
 */
internal data class ArtCandidate(val archive: String?, val tiles: String, val palette: String, val cells: String?, val texture: Boolean = false, val bank: Int? = null, val animation: String? = null, val shared: String? = null) {
    /** The tile file's place in the game: its path, after the archive's and a colon when it sits in one. */
    val id: String get() = if (archive == null) tiles else "$archive:$tiles"
}

/** One picture: ARGB [pixels] row after row, 0 where it is transparent. [id] is the candidate's, with `#` and the cell's number for a cell. */
internal class ArtImage(val id: String, val width: Int, val height: Int, val pixels: IntArray, val ticks: List<Int> = emptyList())

/** The 2D art a DS game keeps as tiles, palettes and cells, found by the names of its files. */
internal class NitroArt(private val fs: NitroFs) {
    private var held: Pair<String, Narc>? = null

    /**
     * What the file names promise, without decoding any of it: loose files first, then one archive after the other,
     * each opened one level deep. [cancelled] is asked before each archive.
     */
    fun candidates(cancelled: () -> Boolean = { false }): List<ArtCandidate> {
        val found = ArrayList(guarded(emptyList()) { groups(null, fs.files.map { it.path }) })
        var budget = MAX_ARCHIVE_BYTES
        var opened = 0
        for (file in fs.files.sortedBy { it.path }) {
            if (file.size > NitroFs.MAX_FILE || !ARCHIVE.matches(file.path.lowercase())) continue
            if (found.size >= MAX_CANDIDATES || opened++ >= MAX_ARCHIVES || cancelled()) break
            if (file.size > budget) continue
            budget -= file.size
            val narc = guarded(null) { archive(file.path) } ?: continue
            budget -= narc.size
            val paths = narc.files.map { it.path }
            val shared = file.path.replace(Regex("_[a-z]{2}(?=[.][cn]arc$)"), "").takeIf { it != file.path }
            val common = shared?.let { guarded(null) { archive(it) } }
            if (common == null) found += guarded(emptyList()) { groups(file.path, paths) }
            else {
                val local = paths.toSet()
                val companion = common.files.map { it.path }.filterNot { it in local }
                found += groups(file.path, paths + companion).filter { it.tiles in local }.map { it.copy(shared = shared) }
            }
        }
        return found.take(MAX_CANDIDATES)
    }

    /**
     * The pictures of one candidate: each cell, or the tiles as one sheet when it has no cells. Left out: what is
     * smaller than 8x8, larger than 512x512 or empty, and a picture the candidate already gave.
     */
    fun decode(candidate: ArtCandidate): List<ArtImage> = guarded(emptyList()) { pictures(candidate, HashSet()) }

    /**
     * Decodes [candidates] in turn and hands over what each one adds: a picture an earlier candidate gave is left
     * out. [cancelled] is asked before each candidate.
     */
    fun decodeAll(
        candidates: List<ArtCandidate>,
        cancelled: () -> Boolean = { false },
        each: (ArtCandidate, List<ArtImage>) -> Unit,
    ) {
        val seen = HashSet<ByteBuffer>()
        for (candidate in candidates) {
            if (cancelled()) return
            val images = guarded(emptyList()) { pictures(candidate, seen) }
            if (images.isNotEmpty()) each(candidate, images)
        }
    }

    private fun pictures(candidate: ArtCandidate, seen: MutableSet<ByteBuffer>): List<ArtImage> {
        val narc = candidate.archive?.let { archive(it) ?: return emptyList() }
        val common = candidate.shared?.let { archive(it) }
        fun file(path: String): ByteArray? =
            if (narc == null) fs.find(path)?.let { fs.read(it) } else narc.find(path)?.let { narc.read(it) } ?: common?.find(path)?.let { common.read(it) }

        val data = file(candidate.tiles) ?: return emptyList()
        val images = ArrayList<ArtImage>()
        var budget = MAX_PIXELS
        val maxSide = if (candidate.texture) NitroTextures.MAX_SIDE else Raster.MAX_SIDE
        fun keep(id: String, raster: Raster?) {
            if (raster == null || raster.width < MIN_SIDE || raster.height < MIN_SIDE) return
            if (raster.width > maxSide || raster.height > maxSide || raster.pixels.all { it == 0 }) return
            val mark = fingerprint(raster)
            if (mark in seen) return
            if (seen.size < MAX_REMEMBERED) seen += mark
            budget -= raster.pixels.size
            images += ArtImage(id, raster.width, raster.height, raster.pixels)
        }
        if (candidate.texture) {
            NitroTextures.read(data, { budget > 0 }) { name, raster ->
                keep("${candidate.id}#$name", raster)
            }
            return images
        }
        val tiles = Ncgr.parse(data) ?: return emptyList()
        val colors = file(candidate.palette)?.let { Nclr.parse(it) } ?: return emptyList()
        if (candidate.cells == null) {
            keep(candidate.id, tiles.sheet(colors))
        } else {
            val cells = file(candidate.cells)?.let { Ncer.parse(it) } ?: return emptyList()
            val animation = candidate.animation?.let { file(it) }
            if (animation != null) {
                for ((number, track) in cellTracks(animation).withIndex()) {
                    if (track.isEmpty()) continue
                    val indices = track.map { it.index }
                    val first = cells.render(indices.first(), tiles, colors, indices) ?: continue
                    val width = first.width * track.size
                    if (width > 4096 || width * first.height > budget) continue
                    val pixels = IntArray(width * first.height)
                    var complete = true
                    for ((frame, index) in indices.withIndex()) {
                        val image = cells.render(index, tiles, colors, indices)
                        if (image == null) {
                            complete = false
                            break
                        }
                        for (y in 0 until image.height) {
                            image.pixels.copyInto(pixels, y * width + frame * image.width, y * image.width, (y + 1) * image.width)
                        }
                    }
                    if (!complete || pixels.all { it == 0 }) continue
                    budget -= pixels.size
                    images += ArtImage("${candidate.id}#▶ ${number + 1}", width, first.height, pixels, track.map { it.ticks })
                }
            }
            for (cell in 0 until cells.count) {
                if (budget <= 0) break
                keep("${candidate.id}#$cell", cells.render(cell, tiles, colors))
            }
        }
        return images
    }

    @Synchronized
    private fun archive(path: String): Narc? {
        held?.let { if (it.first == path) return it.second }
        val narc = fs.find(path)?.let { fs.read(it) }?.let { Narc.open(it) } ?: return null
        held = path to narc
        return narc
    }

    companion object {
        const val MAX_CANDIDATES = 10_000
        const val MAX_ARCHIVES = 4096

        /** What the archives of one listing may add up to, read and unpacked. */
        const val MAX_ARCHIVE_BYTES = 2L * 1024 * 1024 * 1024

        /** What the pictures of one candidate may add up to: 16 of the largest. */
        const val MAX_PIXELS = 16 * Raster.MAX_SIDE * Raster.MAX_SIDE

        /** Past this many different pictures, [decodeAll] no longer notices one that comes back. */
        const val MAX_REMEMBERED = 65_536

        private const val MIN_SIDE = 8

        private val GRAPHIC = Regex("""(.+)\.(ncgr|ncbr|nclr|ncer|nanr)""")
        private val ARCHIVE = Regex(""".+\.[cn]arc""")

        fun open(rom: RomBytes): NitroArt? = guarded(null) { NitroFs.open(rom)?.let { NitroArt(it) } }

        /**
         * One candidate per tile file that has a palette of the same name beside it, in the order of the paths. Case is
         * ignored; a tile file `x.nce.ncgr` also takes the palette `x_o.nclr` or `x.nclr`. Cells have the tile file's name.
         */
        fun groups(archive: String?, paths: List<String>): List<ArtCandidate> {
            val tiles = ArrayList<Pair<String, String>>()
            val textures = ArrayList<ArtCandidate>()
            val palettes = HashMap<String, String>()
            val cells = HashMap<String, String>()
            val tracks = HashMap<String, String>()
            for (path in paths.sorted()) {
                val lower = path.lowercase()
                if (lower.endsWith(".nsbtx") || lower.endsWith(".nsbmd")) {
                    textures += ArtCandidate(archive, path, "", null, texture = true)
                    continue
                }
                val (stem, kind) = GRAPHIC.matchEntire(lower)?.destructured ?: continue
                when (kind) {
                    "nclr" -> palettes.getOrPut(stem) { path }
                    "ncer" -> cells.getOrPut(stem) { path }
                    "nanr" -> tracks.getOrPut(stem) { path }
                    else -> tiles += stem to path
                }
            }
            return tiles.mapNotNull { (stem, path) ->
                val bare = stem.removeSuffix(".nce")
                val objectName = bare.removeSuffix("_o")
                val animated = listOf(stem, bare, objectName).firstOrNull { it in tracks && it in cells }
                val palette = palettes[stem] ?: palettes[bare + "_o"] ?: palettes[bare] ?: return@mapNotNull null
                ArtCandidate(archive, path, palette, cells[stem] ?: cells[animated], animation = tracks[animated])
            } + textures
        }

        private fun fingerprint(raster: Raster): ByteBuffer {
            val bytes = ByteBuffer.allocate(8 + raster.pixels.size * 4).putInt(raster.width).putInt(raster.height)
            bytes.asIntBuffer().put(raster.pixels)
            return ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(bytes.array()))
        }

        /** Game files are not trusted: whatever a damaged one still trips over ends as nothing found. */
        private inline fun <T> guarded(fallback: T, block: () -> T): T = try {
            block()
        } catch (_: IndexOutOfBoundsException) {
            fallback
        } catch (_: IllegalArgumentException) {
            fallback
        } catch (_: NegativeArraySizeException) {
            fallback
        } catch (_: ArithmeticException) {
            fallback
        }
    }
}
