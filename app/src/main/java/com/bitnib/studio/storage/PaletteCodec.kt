package com.bitnib.studio.storage

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class SavedPalette(
    val name: String,
    val colorsArgb: IntArray
)

/**
 * Parser and exporter for common pixel-art palette formats:
 * - GIMP / Aseprite `.gpl`
 * - JASC-PAL `.pal`
 * - Lospec `.hex` (6-digit RRGGBB or 8-digit RRGGBBAA per line)
 */
object PaletteCodec {

    private val whitespaceRegex = Regex("\\s+")
    private val hexTokenRegex = Regex("^#?[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$")

    fun parsePalette(text: String): IntArray {
        val lines = text.lineSequence().map { it.trim() }.toList()
        if (lines.isEmpty()) return IntArray(0)

        val firstNonEmpty = lines.firstOrNull { it.isNotEmpty() } ?: return IntArray(0)
        return when {
            firstNonEmpty.startsWith("GIMP Palette", ignoreCase = true) -> parseGpl(lines)
            firstNonEmpty.equals("JASC-PAL", ignoreCase = true) -> parseJascPal(lines)
            else -> parseHexOrRgbLines(lines)
        }
    }

    private fun parseGpl(lines: List<String>): IntArray {
        val out = ArrayList<Int>()
        for (line in lines) {
            if (line.isEmpty() || line.startsWith("#") ||
                line.startsWith("GIMP Palette", ignoreCase = true) ||
                line.startsWith("Name:", ignoreCase = true) ||
                line.startsWith("Columns:", ignoreCase = true)
            ) {
                continue
            }
            val parts = line.split(whitespaceRegex)
            if (parts.size >= 3) {
                val r = parts[0].toIntOrNull()?.coerceIn(0, 255) ?: continue
                val g = parts[1].toIntOrNull()?.coerceIn(0, 255) ?: continue
                val b = parts[2].toIntOrNull()?.coerceIn(0, 255) ?: continue
                out.add((0xFF shl 24) or (r shl 16) or (g shl 8) or b)
            }
        }
        return out.toIntArray()
    }

    private fun parseJascPal(lines: List<String>): IntArray {
        val nonEmpty = lines.filter { it.isNotEmpty() }
        val out = ArrayList<Int>()
        // Header: JASC-PAL / 0100 / <count> / R G B...
        for (i in 3 until nonEmpty.size) {
            val parts = nonEmpty[i].split(whitespaceRegex)
            if (parts.size >= 3) {
                val r = parts[0].toIntOrNull()?.coerceIn(0, 255) ?: continue
                val g = parts[1].toIntOrNull()?.coerceIn(0, 255) ?: continue
                val b = parts[2].toIntOrNull()?.coerceIn(0, 255) ?: continue
                out.add((0xFF shl 24) or (r shl 16) or (g shl 8) or b)
            }
        }
        return out.toIntArray()
    }

    private fun parseHexOrRgbLines(lines: List<String>): IntArray {
        val out = ArrayList<Int>()
        for (line in lines) {
            if (line.isEmpty() || line.startsWith("#") && !hexTokenRegex.matches(line) ||
                line.startsWith("//") || line.startsWith(";")
            ) {
                continue
            }
            if (hexTokenRegex.matches(line)) {
                val clean = line.removePrefix("#")
                if (clean.length == 6) {
                    val rgb = clean.toLong(16).toInt()
                    out.add((0xFF shl 24) or (rgb and 0x00FFFFFF))
                } else if (clean.length == 8) {
                    val rgba = clean.toLong(16)
                    val r = ((rgba shr 24) and 0xFF).toInt()
                    val g = ((rgba shr 16) and 0xFF).toInt()
                    val b = ((rgba shr 8) and 0xFF).toInt()
                    val a = (rgba and 0xFF).toInt()
                    out.add((a shl 24) or (r shl 16) or (g shl 8) or b)
                }
            } else {
                val parts = line.split(whitespaceRegex)
                if (parts.size >= 3) {
                    val r = parts[0].toIntOrNull()
                    val g = parts[1].toIntOrNull()
                    val b = parts[2].toIntOrNull()
                    if (r != null && g != null && b != null && r in 0..255 && g in 0..255 && b in 0..255) {
                        out.add((0xFF shl 24) or (r shl 16) or (g shl 8) or b)
                    }
                }
            }
        }
        return out.toIntArray()
    }

    fun encodeGpl(name: String, colorsArgb: IntArray): String {
        val sb = StringBuilder()
        sb.append("GIMP Palette\n")
        sb.append("Name: ").append(name.ifBlank { "Bitnib Palette" }).append('\n')
        sb.append("Columns: 8\n#\n")
        for ((idx, argb) in colorsArgb.withIndex()) {
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            sb.append(String.format(Locale.US, "%3d %3d %3d\t#%02x%02x%02x (%d)\n", r, g, b, r, g, b, idx))
        }
        return sb.toString()
    }

    fun encodeHex(colorsArgb: IntArray): String =
        colorsArgb.joinToString("\n") { argb ->
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            String.format(Locale.US, "%02x%02x%02x", r, g, b)
        }

    fun encodeCustomPalettesJson(list: List<SavedPalette>): String {
        val arr = JSONArray()
        for (item in list) {
            val colors = JSONArray()
            for (c in item.colorsArgb) {
                colors.put(String.format(Locale.US, "#%08x", c))
            }
            arr.put(JSONObject().put("name", item.name).put("colors", colors))
        }
        return arr.toString()
    }

    fun decodeCustomPalettesJson(json: String): List<SavedPalette> {
        if (json.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "").trim()
                    val cols = obj.optJSONArray("colors") ?: continue
                    if (name.isEmpty() || cols.length() == 0) continue
                    val parsed = IntArray(cols.length()) { idx ->
                        val hex = cols.optString(idx, "#FF000000").removePrefix("#")
                        val v = hex.toLongOrNull(16) ?: 0xFF000000L
                        if (hex.length <= 6) (0xFF000000L or v).toInt() else v.toInt()
                    }
                    add(SavedPalette(name, parsed))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun loadCustomPalettes(context: Context): List<SavedPalette> {
        val file = File(context.filesDir, "custom_palettes.json")
        if (!file.exists()) return emptyList()
        return runCatching { decodeCustomPalettesJson(file.readText()) }.getOrDefault(emptyList())
    }

    fun saveCustomPalette(context: Context, name: String, colorsArgb: IntArray): List<SavedPalette> {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || colorsArgb.isEmpty()) return loadCustomPalettes(context)
        val updated = loadCustomPalettes(context)
            .filterNot { it.name.equals(cleanName, ignoreCase = true) } +
            SavedPalette(cleanName, colorsArgb.copyOf())
        File(context.filesDir, "custom_palettes.json").writeText(encodeCustomPalettesJson(updated))
        return updated
    }

    fun deleteCustomPalette(context: Context, name: String): List<SavedPalette> {
        val updated = loadCustomPalettes(context)
            .filterNot { it.name.equals(name, ignoreCase = true) }
        File(context.filesDir, "custom_palettes.json").writeText(encodeCustomPalettesJson(updated))
        return updated
    }
}
