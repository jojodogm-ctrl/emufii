package eu.emufii.app.gameart

import java.io.Reader
import kotlin.math.abs
import kotlin.math.max

internal data class ModelPoint(val x: Float, val y: Float, val z: Float)

internal class WorkshopModel(val vertices: List<ModelPoint>, val faces: List<IntArray>) {
    companion object {
        const val MAX_BYTES = 2 * 1024 * 1024
        private const val MAX_VERTICES = 4096
        private const val MAX_FACES = 1200

        fun read(source: Reader): WorkshopModel? {
            val vertices = ArrayList<ModelPoint>()
            val faces = ArrayList<IntArray>()
            for (line in source.buffered().lineSequence()) {
                if (line.length > 4096) return null
                val fields = line.substringBefore('#').trim().splitToSequence(' ', '	').filter(String::isNotEmpty).toList()
                when (fields.firstOrNull()) {
                    "v" -> {
                        if (vertices.size >= MAX_VERTICES || fields.size < 4) return null
                        val x = fields[1].toFloatOrNull() ?: return null
                        val y = fields[2].toFloatOrNull() ?: return null
                        val z = fields[3].toFloatOrNull() ?: return null
                        if (!x.isFinite() || !y.isFinite() || !z.isFinite() ||
                            maxOf(abs(x), abs(y), abs(z)) > 1e9f) return null
                        vertices += ModelPoint(x, y, z)
                    }
                    "f" -> {
                        if (fields.size !in 4..33 || faces.size + fields.size - 3 > MAX_FACES) return null
                        val indices = fields.drop(1).map { token ->
                            val index = token.substringBefore('/').toIntOrNull() ?: return null
                            if (index < 0) vertices.size + index else index - 1
                        }
                        if (indices.any { it !in vertices.indices }) return null
                        for (i in 1 until indices.lastIndex) faces += intArrayOf(indices[0], indices[i], indices[i + 1])
                    }
                }
            }
            if (faces.isEmpty()) return null
            val minX = vertices.minOf { it.x }
            val minY = vertices.minOf { it.y }
            val minZ = vertices.minOf { it.z }
            val maxX = vertices.maxOf { it.x }
            val maxY = vertices.maxOf { it.y }
            val maxZ = vertices.maxOf { it.z }
            val scale = max(maxX - minX, max(maxY - minY, maxZ - minZ))
            if (scale <= 0f) return null
            val center = ModelPoint((minX + maxX) / 2f, (minY + maxY) / 2f, (minZ + maxZ) / 2f)
            return WorkshopModel(vertices.map {
                ModelPoint((it.x - center.x) / scale, (it.y - center.y) / scale, (it.z - center.z) / scale)
            }, faces)
        }
    }
}
