package com.bitnib.studio.storage

import android.content.Context
import com.bitnib.studio.engine.SpriteCommandTarget
import java.io.File

data class SavedProjectItem(
    val name: String,
    val fileName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long
)

object AutosaveManager {
    private const val AUTOSAVE_FILE = "autosave.aseprite"
    private const val PROJECTS_DIR = "projects"

    fun saveAutosave(context: Context, engine: SpriteCommandTarget) {
        runCatching {
            val bytes = engine.saveAseprite()
            if (bytes.isNotEmpty()) {
                File(context.filesDir, AUTOSAVE_FILE).writeBytes(bytes)
            }
        }
    }

    fun restoreAutosaveIfPresent(context: Context, engine: SpriteCommandTarget): Boolean {
        val f = File(context.filesDir, AUTOSAVE_FILE)
        if (!f.exists() || f.length() < 128L) return false
        return runCatching {
            val bytes = f.readBytes()
            engine.loadAseprite(bytes)
        }.getOrDefault(false)
    }

    private fun projectsDir(context: Context): File =
        File(context.filesDir, PROJECTS_DIR).apply { if (!exists()) mkdirs() }

    fun listProjects(context: Context): List<SavedProjectItem> {
        val dir = projectsDir(context)
        return (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.endsWith(".aseprite", ignoreCase = true) }
            .sortedByDescending { it.lastModified() }
            .map { file ->
                SavedProjectItem(
                    name = file.name.removeSuffix(".aseprite"),
                    fileName = file.name,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified()
                )
            }
    }

    fun saveProject(context: Context, name: String, engine: SpriteCommandTarget): Boolean {
        val safeName = name.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "sprite" }
        val file = File(projectsDir(context), "$safeName.aseprite")
        return runCatching {
            file.writeBytes(engine.saveAseprite())
            true
        }.getOrDefault(false)
    }

    fun loadProject(context: Context, fileName: String, engine: SpriteCommandTarget): Boolean {
        val file = File(projectsDir(context), fileName)
        if (!file.exists()) return false
        return runCatching {
            engine.loadAseprite(file.readBytes())
        }.getOrDefault(false)
    }

    fun deleteProject(context: Context, fileName: String): Boolean {
        val file = File(projectsDir(context), fileName)
        return file.exists() && file.delete()
    }
}
