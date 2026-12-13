package com.bitnib.studio.voxel

import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * JVM mirror of `voxel/vox_io.cpp`, used to pin the MagicaVoxel v150 container
 * contract that the native codec implements: `VOX ` + 150, `MAIN` children,
 * `SIZE` axis order, `XYZI` axis swap, 256-entry `RGBA`, `MATL` dictionaries and
 * clean skipping of unknown chunks.
 *
 * This never touches JNI, so the format stays testable on the host while the
 * shipping path remains the C++ codec.
 */
internal object VoxTestCodec {

    const val VERSION = 150

    data class Voxel(val x: Int, val y: Int, val z: Int, val slot: Int)

    data class Matl(
        val slot: Int,
        val type: String,
        val rough: Float,
        val ior: Float,
        val emit: Float,
        val alpha: Float
    )

    data class Parsed(
        val sizeX: Int,
        val sizeY: Int,
        val sizeZ: Int,
        val voxels: List<Voxel>,
        val paletteArgb: IntArray,
        val matls: List<Matl>
    ) {
        /** Stored MagicaVoxel (x, y, z) mapped back to Bitnib's Y-up (x, y, z). */
        fun bitnibVoxels(): List<Voxel> = voxels.map { Voxel(it.x, it.z, it.y, it.slot) }

        override fun equals(other: Any?): Boolean = this === other
        override fun hashCode(): Int = System.identityHashCode(this)
    }

    fun write(
        width: Int,
        height: Int,
        depth: Int,
        voxels: List<Voxel>,
        paletteArgb: IntArray,
        matls: List<Matl> = emptyList(),
        extraChunks: List<Triple<String, ByteArray, ByteArray>> = emptyList()
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("VOX ".toByteArray(Charsets.US_ASCII))
        writeInt(out, VERSION)

        val children = ByteArrayOutputStream()
        // Declared-but-unknown chunks exercise the skip path.
        for ((id, content, nested) in extraChunks) children.write(chunk(id, content, nested))

        val size = ByteArrayOutputStream()
        // MagicaVoxel axes: x = width, y = depth, z = height.
        writeInt(size, width)
        writeInt(size, depth)
        writeInt(size, height)
        children.write(chunk("SIZE", size.toByteArray(), ByteArray(0)))

        val xyzi = ByteArrayOutputStream()
        writeInt(xyzi, voxels.size)
        for (voxel in voxels) {
            xyzi.write(voxel.x and 0xFF)
            xyzi.write(voxel.z and 0xFF)
            xyzi.write(voxel.y and 0xFF)
            xyzi.write(voxel.slot and 0xFF)
        }
        children.write(chunk("XYZI", xyzi.toByteArray(), ByteArray(0)))

        val rgba = ByteArrayOutputStream()
        for (slot in 1..255) {
            val argb = paletteArgb.getOrElse(slot) { 0xFF000000.toInt() }
            rgba.write((argb ushr 16) and 0xFF)
            rgba.write((argb ushr 8) and 0xFF)
            rgba.write(argb and 0xFF)
            rgba.write((argb ushr 24) and 0xFF)
        }
        rgba.write(0x11)
        rgba.write(0x11)
        rgba.write(0x11)
        rgba.write(0xFF)
        children.write(chunk("RGBA", rgba.toByteArray(), ByteArray(0)))

        for (matl in matls) {
            val content = ByteArrayOutputStream()
            writeInt(content, matl.slot)
            writeInt(content, 6)
            writeDict(content, "_type", matl.type)
            writeDict(content, "_rough", format(matl.rough))
            writeDict(content, "_metal", "0.000")
            writeDict(content, "_emit", format(matl.emit))
            writeDict(content, "_alpha", format(matl.alpha))
            writeDict(content, "_ior", format(matl.ior))
            children.write(chunk("MATL", content.toByteArray(), ByteArray(0)))
        }

        out.write(chunk("MAIN", ByteArray(0), children.toByteArray()))
        return out.toByteArray()
    }

    fun parse(bytes: ByteArray): Parsed {
        require(bytes.size >= 8) { "stream too short" }
        require(String(bytes, 0, 4, Charsets.US_ASCII) == "VOX ") { "bad magic" }
        require(readInt(bytes, 4) == VERSION) { "unexpected version" }

        var sizeX = 0
        var sizeY = 0
        var sizeZ = 0
        var hasSize = false
        val voxels = ArrayList<Voxel>()
        val paletteRgb = IntArray(256)
        val matls = ArrayList<Matl>()

        var offset = 8
        while (offset + 12 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val contentSize = readInt(bytes, offset + 4)
            val childrenSize = readInt(bytes, offset + 8)
            val contentStart = offset + 12
            val contentEnd = contentStart + contentSize
            val end = contentEnd + childrenSize
            require(end <= bytes.size) { "chunk $id overruns the stream" }

            if (id == "MAIN") {
                // MAIN carries no content: its children start right after it.
                var cursor = contentEnd
                while (cursor + 12 <= end) {
                    val childId = String(bytes, cursor, 4, Charsets.US_ASCII)
                    val cs = readInt(bytes, cursor + 4)
                    val chs = readInt(bytes, cursor + 8)
                    val cStart = cursor + 12
                    val cEnd = cStart + cs
                    val childEnd = cEnd + chs
                    require(childEnd <= end) { "child $childId overruns MAIN" }
                    when (childId) {
                        "SIZE" -> {
                            sizeX = readInt(bytes, cStart)
                            sizeY = readInt(bytes, cStart + 4)
                            sizeZ = readInt(bytes, cStart + 8)
                            hasSize = true
                        }

                        "XYZI" -> {
                            val count = readInt(bytes, cStart)
                            for (i in 0 until count) {
                                val p = cStart + 4 + i * 4
                                voxels.add(
                                    Voxel(
                                        x = bytes[p].toInt() and 0xFF,
                                        y = bytes[p + 1].toInt() and 0xFF,
                                        z = bytes[p + 2].toInt() and 0xFF,
                                        slot = bytes[p + 3].toInt() and 0xFF
                                    )
                                )
                            }
                        }

                        "RGBA" -> {
                            for (i in 0 until minOf(cs / 4, 256)) {
                                val p = cStart + i * 4
                                val r = bytes[p].toInt() and 0xFF
                                val g = bytes[p + 1].toInt() and 0xFF
                                val b = bytes[p + 2].toInt() and 0xFF
                                val a = bytes[p + 3].toInt() and 0xFF
                                paletteRgb[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                            }
                        }

                        "MATL" -> {
                            var cursor2 = cStart
                            val slot = readInt(bytes, cursor2)
                            cursor2 += 4
                            val pairCount = readInt(bytes, cursor2)
                            cursor2 += 4
                            val pairs = HashMap<String, String>()
                            repeat(pairCount) {
                                val key = readString(bytes, cursor2)
                                cursor2 += 4 + key.length
                                val value = readString(bytes, cursor2)
                                cursor2 += 4 + value.length
                                pairs[key] = value
                            }
                            matls.add(
                                Matl(
                                    slot = slot,
                                    type = pairs["_type"].orEmpty(),
                                    rough = pairs["_rough"]?.toFloatOrNull() ?: 0f,
                                    ior = pairs["_ior"]?.toFloatOrNull() ?: 0f,
                                    emit = pairs["_emit"]?.toFloatOrNull() ?: 0f,
                                    alpha = pairs["_alpha"]?.toFloatOrNull() ?: 0f
                                )
                            )
                        }
                    }
                    // Unknown children are skipped by content + children size.
                    cursor = childEnd
                }
            }
            offset = end
        }

        require(hasSize) { "no SIZE chunk" }
        require(paletteRgb.isNotEmpty())
        return Parsed(sizeX, sizeY, sizeZ, voxels, paletteRgb, matls)
    }

    private fun chunk(id: String, content: ByteArray, children: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(id.toByteArray(Charsets.US_ASCII))
        writeInt(out, content.size)
        writeInt(out, children.size)
        out.write(content)
        out.write(children)
        return out.toByteArray()
    }

    private fun writeDict(out: ByteArrayOutputStream, key: String, value: String) {
        writeInt(out, key.length)
        out.write(key.toByteArray(Charsets.US_ASCII))
        writeInt(out, value.length)
        out.write(value.toByteArray(Charsets.US_ASCII))
    }

    private fun format(value: Float): String = String.format(Locale.US, "%.3f", value)

    private fun writeInt(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }

    private fun readInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun readString(bytes: ByteArray, offset: Int): String {
        val length = readInt(bytes, offset)
        return String(bytes, offset + 4, length, Charsets.US_ASCII)
    }
}
