package com.futurix.jarvis.tools

import com.futurix.jarvis.core.*
import java.io.File

/** Backups live in <workspace>/.backups as "<relative~path>@<millis>". Never overwritten silently. */
object Backups {
    private fun dir(ws: Workspace) = File(ws.root, ".backups").apply { mkdirs() }
    private fun key(ws: Workspace, f: File) = f.canonicalFile.relativeTo(ws.root.canonicalFile).path.replace(File.separatorChar, '~')

    fun save(ws: Workspace, f: File) {
        if (!f.isFile) return
        f.copyTo(File(dir(ws), "${key(ws, f)}@${System.currentTimeMillis()}"), overwrite = true)
    }
    /** Newest first. */
    fun list(ws: Workspace, f: File): List<File> {
        val k = key(ws, f)
        return (dir(ws).listFiles() ?: emptyArray()).filter { it.name.substringBeforeLast('@') == k }
            .sortedByDescending { it.name.substringAfterLast('@').toLongOrNull() ?: 0L }
    }
}

/** Minimal line diff (LCS). Returns null when inputs are too large. */
object LineDiff {
    fun ops(a: List<String>, b: List<String>): List<Pair<Char, String>>? {
        val n = a.size; val m = b.size
        if (n.toLong() * m > 4_000_000L) return null
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        val out = ArrayList<Pair<Char, String>>(); var i = 0; var j = 0
        while (i < n && j < m) {
            if (a[i] == b[j]) { out.add(' ' to a[i]); i++; j++ }
            else if (dp[i + 1][j] >= dp[i][j + 1]) { out.add('-' to a[i]); i++ }
            else { out.add('+' to b[j]); j++ }
        }
        while (i < n) { out.add('-' to a[i]); i++ }
        while (j < m) { out.add('+' to b[j]); j++ }
        return out
    }

    fun unified(a: List<String>, b: List<String>, context: Int = 2): String {
        val o = ops(a, b) ?: return "(files too large to diff)"
        if (o.none { it.first != ' ' }) return "(no differences)"
        val keep = BooleanArray(o.size)
        o.forEachIndexed { idx, op -> if (op.first != ' ') for (k in maxOf(0, idx - context)..minOf(o.size - 1, idx + context)) keep[k] = true }
        val sb = StringBuilder(); var skipped = false
        o.forEachIndexed { idx, op ->
            if (keep[idx]) { sb.append(op.first).append(' ').append(op.second).append('\n'); skipped = false }
            else if (!skipped) { sb.append("...\n"); skipped = true }
        }
        return sb.toString().trimEnd()
    }
}

fun registerEditTools(r: ToolRegistry, ws: Workspace) {
    r.register(FnTool("replace_in_file", "Replace ONE exact occurrence of text in a file (backup is kept). args: path, old, new", true) { a ->
        val f = ws.resolve(a["path"] ?: ""); val old = a["old"] ?: ""
        if (!f.isFile) ToolResult.Failure("File not found")
        else if (old.isEmpty()) ToolResult.Failure("'old' must not be empty")
        else {
            val t = f.readText(); val first = t.indexOf(old)
            if (first < 0) ToolResult.Failure("Text to replace was not found")
            else if (t.indexOf(old, first + 1) >= 0) ToolResult.Failure("Text occurs more than once; include more surrounding context")
            else { ws.backup(f); f.writeText(t.replaceRange(first, first + old.length, a["new"] ?: "")); ToolResult.Success("Replaced 1 occurrence in ${a["path"]}") }
        }
    })
    r.register(FnTool("search_text", "Search inside text files (case-insensitive). args: query, path (optional folder)", false) { a ->
        val q = a["query"] ?: ""; val base = ws.resolve(a["path"] ?: "")
        if (q.isEmpty()) ToolResult.Failure("query is required")
        else {
            val hits = ArrayList<String>()
            base.walkTopDown().onEnter { it.name != ".backups" && !it.name.startsWith(".git") }
                .filter { it.isFile && it.length() < 1_000_000 }.forEach { f ->
                    if (hits.size >= 50) return@forEach
                    val rel = f.relativeTo(ws.root).path
                    val lines = runCatching { f.readLines() }.getOrNull() ?: return@forEach
                    lines.forEachIndexed { i, l -> if (hits.size < 50 && l.contains(q, ignoreCase = true)) hits.add("$rel:${i + 1}: ${l.trim().take(160)}") }
                }
            ToolResult.Success(hits.joinToString("\n").ifEmpty { "(no matches)" })
        }
    })
    r.register(FnTool("list_backups", "List saved backups of a file (newest first). args: path", false) { a ->
        val l = Backups.list(ws, ws.resolve(a["path"] ?: ""))
        ToolResult.Success(l.mapIndexed { i, f -> "#$i ${f.name.substringAfterLast('@')} (${f.length()} B)" }.joinToString("\n").ifEmpty { "(no backups)" })
    })
    r.register(FnTool("diff_backup", "Show what changed between a backup and the current file. args: path, index (optional, default 0 = newest backup)", false) { a ->
        val f = ws.resolve(a["path"] ?: ""); val l = Backups.list(ws, f)
        val b = l.getOrNull(a["index"]?.toIntOrNull() ?: 0)
        if (b == null) ToolResult.Failure("No such backup")
        else ToolResult.Success(LineDiff.unified(b.readLines(), if (f.isFile) f.readLines() else emptyList()))
    })
    r.register(FnTool("restore_backup", "Roll a file back to a backup (current version is backed up first). args: path, index (optional, default 0)", true) { a ->
        val f = ws.resolve(a["path"] ?: ""); val b = Backups.list(ws, f).getOrNull(a["index"]?.toIntOrNull() ?: 0)
        if (b == null) ToolResult.Failure("No such backup")
        else { f.parentFile?.mkdirs(); val data = b.readBytes(); ws.backup(f); f.writeBytes(data); ToolResult.Success("Restored ${a["path"]} from backup") }
    })
}
