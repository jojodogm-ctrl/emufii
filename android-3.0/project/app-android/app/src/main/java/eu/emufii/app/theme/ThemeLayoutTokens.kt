package eu.emufii.app.theme

import eu.emufii.app.ui.theme.BlockPlacement
import eu.emufii.app.ui.theme.LayoutBlocks
import eu.emufii.app.ui.theme.LayoutSpec
import eu.emufii.app.ui.theme.NoticeCorner
import eu.emufii.app.ui.theme.NoticePlacement
import org.json.JSONObject

/** Reads the `layout` object of a tokens.json, every value bounded. */
internal object ThemeLayoutTokens {
    private val KEYS = setOf("dx", "dy", "scale", "hidden")

    fun parse(root: JSONObject, warnings: MutableList<String>): LayoutSpec? {
        if (!root.has("layout")) return null
        val layout = root.optJSONObject("layout")
        if (layout == null) {
            warnings += "\"layout\": not an object"
            return null
        }
        val blocks = LinkedHashMap<String, BlockPlacement>()
        var railRow = false
        var notices = NoticePlacement()
        for (id in layout.keys()) {
            if (id == LayoutBlocks.NOTICES) {
                notices = notices(layout.optJSONObject(id), warnings)
                continue
            }
            if (!LayoutBlocks.known(id)) {
                warnings += "unknown layout block \"$id\""
                continue
            }
            val block = layout.optJSONObject(id)
            if (block == null) {
                warnings += "layout.$id: not an object"
                continue
            }
            val rail = id == LayoutBlocks.RAIL
            for (key in block.keys()) if (key !in KEYS && !(rail && key == "flow")) warnings += "layout.$id: unknown key \"$key\""
            if (rail && block.has("flow")) {
                when (block.opt("flow")) {
                    "row" -> railRow = true
                    "column" -> Unit
                    else -> warnings += "layout.$id.flow: not \"row\" or \"column\""
                }
            }
            fun num(key: String, default: Float, min: Float, max: Float): Float {
                if (!block.has(key)) return default
                val v = block.optDouble(key)
                if (v.isNaN() || v.isInfinite()) {
                    warnings += "layout.$id.$key: not a number"
                    return default
                }
                val f = v.toFloat()
                if (f < min || f > max) warnings += "layout.$id.$key: $f clamped to $min..$max"
                return f.coerceIn(min, max)
            }
            var hidden = false
            if (block.has("hidden")) {
                val v = block.opt("hidden")
                if (v !is Boolean) warnings += "layout.$id.hidden: not true or false"
                else if (v && !LayoutBlocks.hideable(id)) warnings += "layout.$id: this block cannot be hidden"
                else hidden = v
            }
            val placement = BlockPlacement(
                dx = num("dx", 0f, -LayoutBlocks.MOVE_MAX, LayoutBlocks.MOVE_MAX),
                dy = num("dy", 0f, -LayoutBlocks.MOVE_MAX, LayoutBlocks.MOVE_MAX),
                scale = num("scale", 1f, LayoutBlocks.SCALE_MIN, LayoutBlocks.SCALE_MAX),
                hidden = hidden,
            )
            if (placement != BlockPlacement()) blocks[id] = placement
        }
        val spec = LayoutSpec(blocks, railRow, notices)
        return if (spec.isEmpty) null else spec
    }

    private fun notices(raw: JSONObject?, warnings: MutableList<String>): NoticePlacement {
        val at = "layout.${LayoutBlocks.NOTICES}"
        if (raw == null) {
            warnings += "$at: not an object"
            return NoticePlacement()
        }
        for (key in raw.keys()) if (key != "corner" && key != "enter") warnings += "$at: unknown key \"$key\""
        val corner = if (!raw.has("corner")) null else CORNERS[raw.opt("corner")].also {
            if (it == null) warnings += "$at.corner: not one of ${CORNERS.keys.joinToString(", ")}"
        }
        val vertical = when (if (raw.has("enter")) raw.opt("enter") else "side") {
            "side" -> false
            "vertical" -> true
            else -> {
                warnings += "$at.enter: not \"side\" or \"vertical\""
                false
            }
        }
        // Without a corner of the theme's own the stack may change corner under the cursor: only the side is sure to be free.
        if (vertical && corner == null) warnings += "$at.enter: \"vertical\" needs a corner"
        return NoticePlacement(corner, vertical && corner != null)
    }

    private val CORNERS = linkedMapOf<Any?, NoticeCorner>(
        "top-end" to NoticeCorner.TopEnd,
        "top-start" to NoticeCorner.TopStart,
        "bottom-end" to NoticeCorner.BottomEnd,
        "bottom-start" to NoticeCorner.BottomStart,
    )
}
