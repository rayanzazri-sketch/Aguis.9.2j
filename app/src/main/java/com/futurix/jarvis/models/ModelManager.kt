package com.futurix.jarvis.models

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException

data class InstalledModel(val fileName: String, val sizeBytes: Long, val info: GgufInfo?)

class ModelManager(private val ctx: Context) {
    val dir = File(ctx.filesDir, "models").apply { mkdirs() }

    fun list(): List<InstalledModel> = (dir.listFiles { f -> f.extension.equals("gguf", true) } ?: emptyArray())
        .sortedBy { it.name }
        .map { f -> InstalledModel(f.name, f.length(), runCatching { f.inputStream().use { GgufReader.read(it) } }.getOrNull()) }

    fun freeBytes() = dir.usableSpace
    fun file(name: String) = File(dir, File(name).name)
    fun delete(name: String) = File(dir, File(name).name).delete()

    /** Copies a user-picked GGUF into private storage and validates its header. Blocking: call off the main thread. */
    fun import(uri: Uri): String {
        var name = "model-${System.currentTimeMillis()}.gguf"; var size = -1L
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) }
                c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
            }
        }
        if (size > 0 && size > freeBytes()) throw IOException("Not enough storage")
        val dest = File(dir, File(name).name)
        ctx.contentResolver.openInputStream(uri)!!.use { i -> dest.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
        try { dest.inputStream().use { GgufReader.read(it) } } catch (e: Exception) { dest.delete(); throw e }
        return dest.name
    }
}
