package eu.emufii.app.gameart

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject

internal fun glbMesh(bytes: ByteArray): String? = runCatching {
    val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    require(input.int == 0x46546c67 && input.int == 2 && input.int == bytes.size)
    val size = input.int
    require(input.int == 0x4e4f534a && size in 1..input.remaining())
    val doc = JSONObject(String(bytes, input.position(), size, Charsets.UTF_8))
    input.position(input.position() + size)
    val length = input.int
    require(input.int == 0x004e4942 && length in 1..input.remaining())
    val binary = input.position()
    val accessors = doc.getJSONArray("accessors")
    val views = doc.getJSONArray("bufferViews")
    fun read(index: Int, vertices: Boolean, readItem: (Int, Int) -> Unit): Int {
        val item = accessors.getJSONObject(index)
        require(!item.has("sparse") && item.getString("type") == if (vertices) "VEC3" else "SCALAR")
        val type = item.getInt("componentType")
        val width = when {
            vertices && type == 5126 -> 12
            vertices -> error("Position format")
            type == 5121 -> 1
            type == 5123 -> 2
            type == 5125 -> 4
            else -> error("Index format")
        }
        val count = item.getInt("count")
        require(count in 1..4096)
        val view = views.getJSONObject(item.getInt("bufferView"))
        require(view.getInt("buffer") == 0)
        val offset = view.optInt("byteOffset")
        val start = item.optInt("byteOffset")
        val span = view.getInt("byteLength")
        val stride = view.optInt("byteStride", width)
        require(offset in 0..length && span in 1..length - offset && start in 0 until span)
        require(stride in width..252 && start + (count - 1) * stride + width <= span)
        repeat(count) { readItem(binary + offset + start + it * stride, width) }
        return count
    }
    val output = StringBuilder()
    var total = 0
    var triangles = 0
    val meshes = doc.getJSONArray("meshes")
    for (m in 0 until meshes.length()) {
        val primitives = meshes.getJSONObject(m).getJSONArray("primitives")
        for (i in 0 until primitives.length()) {
            val part = primitives.getJSONObject(i)
            require(part.optInt("mode", 4) == 4)
            val count = read(part.getJSONObject("attributes").getInt("POSITION"), true) { at, _ ->
                output.append("v ${input.getFloat(at)} ${input.getFloat(at + 4)} ${input.getFloat(at + 8)}\n")
            }
            require(total + count <= 4096)
            val indices = ArrayList<Int>()
            if (part.has("indices")) {
                read(part.getInt("indices"), false) { at, width ->
                    val index = when (width) {
                        1 -> bytes.u8(at)
                        2 -> bytes.u16(at)
                        else -> input.getInt(at)
                    }
                    require(index in 0 until count)
                    indices.add(index)
                }
            } else indices.addAll(0 until count)
            require(indices.size % 3 == 0)
            triangles += indices.size / 3
            require(triangles <= 1200)
            for ((a, b, c) in indices.chunked(3)) {
                output.append("f ${total + a + 1} ${total + b + 1} ${total + c + 1}\n")
            }
            total += count
        }
    }
    output.toString().takeIf { triangles > 0 }
}.getOrNull()
