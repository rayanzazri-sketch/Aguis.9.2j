package com.futurix.jarvis.tools

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException

/**
 * Bridge between a folder the user picks with the system folder picker (Storage Access Framework) and the app's
 * private workspace. Files are COPIED; JARVIS never gets blanket access to storage.
 */
object SafSync {
    fun importTree(ctx: Context, tree: Uri, destParent: File, maxBytes: Long = 200L shl 20): Pair<String, Int> {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: throw IOException("Cannot open that folder")
        val folder = File(root.name ?: "imported").name.ifBlank { "imported" }
        var bytes = 0L; var count = 0
        fun walk(d: DocumentFile, out: File) {
            out.mkdirs()
            for (c in d.listFiles()) {
                val name = c.name ?: continue
                if (name == "." || name == ".." || name.contains('/')) continue
                if (c.isDirectory) walk(c, File(out, name))
                else if (c.isFile) {
                    bytes += c.length()
                    if (bytes > maxBytes) throw IOException("Folder is larger than ${maxBytes shr 20} MB; import a smaller folder")
                    ctx.contentResolver.openInputStream(c.uri)?.use { i -> File(out, name).outputStream().use { o -> i.copyTo(o) } }
                    count++
                }
            }
        }
        walk(root, File(destParent, folder))
        return folder to count
    }

    /** Copies [src] into the chosen folder, overwriting files with the same name. Skips hidden entries and .backups. */
    fun exportTree(ctx: Context, src: File, tree: Uri): Int {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: throw IOException("Cannot open that folder")
        var count = 0
        fun walk(from: File, to: DocumentFile) {
            for (f in from.listFiles() ?: emptyArray()) {
                if (f.name.startsWith(".")) continue
                if (f.isDirectory) {
                    val sub = to.findFile(f.name)?.takeIf { it.isDirectory } ?: to.createDirectory(f.name) ?: throw IOException("Cannot create folder ${f.name}")
                    walk(f, sub)
                } else {
                    val target = to.findFile(f.name)?.takeIf { it.isFile } ?: to.createFile("application/octet-stream", f.name) ?: throw IOException("Cannot create ${f.name}")
                    ctx.contentResolver.openOutputStream(target.uri, "wt")?.use { o -> f.inputStream().use { it.copyTo(o) } } ?: throw IOException("Cannot write ${f.name}")
                    count++
                }
            }
        }
        walk(src, root)
        return count
    }
}
