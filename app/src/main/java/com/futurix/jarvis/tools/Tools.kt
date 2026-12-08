package com.futurix.jarvis.tools

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import com.futurix.jarvis.core.*
import java.io.File

class DefaultToolRegistry : ToolRegistry {
    private val m = linkedMapOf<String, Tool>()
    override fun register(tool: Tool) { m[tool.name] = tool }
    override fun find(name: String) = m[name]
    override fun all() = m.values.toList()
}

class FnTool(override val name: String, override val description: String, override val requiresApproval: Boolean,
             private val fn: suspend (Map<String, String>) -> ToolResult) : Tool {
    override suspend fun execute(args: Map<String, String>): ToolResult =
        try { fn(args) } catch (e: Exception) { ToolResult.Failure(e.message ?: e.toString()) }
}

/** Sandbox: every path must stay inside [root]. Default root = app-private "workspace". */
class Workspace(initial: File) {
    var root: File = initial
    init { root.mkdirs() }
    fun resolve(rel: String): File {
        val base = root.canonicalFile
        val f = File(base, rel).canonicalFile
        if (f != base && !f.path.startsWith(base.path + File.separator)) throw SecurityException("Path outside authorized workspace")
        return f
    }
    fun backup(f: File) { Backups.save(this, f) }
}

fun registerFileTools(r: ToolRegistry, ws: Workspace) {
    r.register(FnTool("list_files", "List a directory. args: path ('' = workspace root)", false) { a ->
        val d = ws.resolve(a["path"] ?: "")
        if (!d.isDirectory) ToolResult.Failure("Not a directory")
        else ToolResult.Success(d.listFiles()!!.filter { it.name != ".backups" }.sortedBy { it.name }
            .joinToString("\n") { (if (it.isDirectory) "[dir] " else "") + it.name + (if (it.isFile) " (${it.length()} B)" else "") }.ifEmpty { "(empty)" })
    })
    r.register(FnTool("read_file", "Read a text file. args: path", false) { a ->
        val f = ws.resolve(a["path"] ?: ""); if (!f.isFile) ToolResult.Failure("File not found") else ToolResult.Success(f.readText().take(20000))
    })
    r.register(FnTool("search_files", "Find files by name substring. args: query", false) { a ->
        val q = a["query"] ?: ""
        ToolResult.Success(ws.root.walkTopDown().filter { it.isFile && !it.path.contains("/.backups/") && it.name.contains(q, true) }
            .take(50).joinToString("\n") { it.relativeTo(ws.root).path }.ifEmpty { "(no matches)" })
    })
    r.register(FnTool("create_dir", "Create a directory. args: path", false) { a ->
        if (ws.resolve(a["path"] ?: "").mkdirs()) ToolResult.Success("Created") else ToolResult.Failure("Not created (exists or invalid)")
    })
    r.register(FnTool("write_file", "Create/overwrite a text file (old version is backed up). args: path, content", true) { a ->
        val f = ws.resolve(a["path"] ?: ""); f.parentFile?.mkdirs(); ws.backup(f); f.writeText(a["content"] ?: "")
        ToolResult.Success("Wrote ${f.length()} bytes to ${a["path"]}")
    })
    r.register(FnTool("move_file", "Move/rename. args: from, to", true) { a ->
        val s = ws.resolve(a["from"] ?: ""); val d = ws.resolve(a["to"] ?: "")
        if (!s.exists()) ToolResult.Failure("Source not found") else if (d.exists()) ToolResult.Failure("Destination exists")
        else { d.parentFile?.mkdirs(); if (s.renameTo(d)) ToolResult.Success("Moved") else ToolResult.Failure("Move failed") }
    })
    r.register(FnTool("delete_file", "Delete a file (moved to .backups, recoverable). args: path", true) { a ->
        val f = ws.resolve(a["path"] ?: ""); if (!f.isFile) ToolResult.Failure("Only files can be deleted")
        else { ws.backup(f); f.delete(); ToolResult.Success("Deleted (backup kept)") }
    })
}

fun registerDeviceTools(r: ToolRegistry, app: Application) {
    r.register(FnTool("open_app", "Launch an installed app. args: package", true) { a ->
        val i = app.packageManager.getLaunchIntentForPackage(a["package"] ?: "")
        if (i == null) ToolResult.Failure("App not found or not visible")
        else { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); ToolResult.Success("Launch requested (Android may block background launches)") }
    })
    r.register(FnTool("get_clipboard", "Read clipboard text (only works while JARVIS is in foreground)", true) { a ->
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        ToolResult.Success(cm.primaryClip?.getItemAt(0)?.text?.toString() ?: "(empty or not accessible)")
    })
    r.register(FnTool("set_clipboard", "Copy text to clipboard. args: text", true) { a ->
        (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("jarvis", a["text"] ?: ""))
        ToolResult.Success("Copied")
    })
    r.register(FnTool("share_text", "Open the Android share sheet. args: text", true) { a ->
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, a["text"] ?: "")
        app.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ToolResult.Success("Share sheet requested")
    })
}

fun registerMemoryTools(r: ToolRegistry, file: () -> File) {
    val store = com.futurix.jarvis.memory.MemoryStore(file)
    r.register(FnTool("remember", "Save a durable note to project (or global) memory. Never save passwords or sensitive data (they are refused). args: text", true) { a ->
        val err = store.add(a["text"] ?: ""); if (err == null) ToolResult.Success("Saved") else ToolResult.Failure(err)
    })
    r.register(FnTool("recall", "Read saved memory notes. args: query (optional filter)", false) { a ->
        val l = store.search(a["query"] ?: ""); ToolResult.Success(if (l.isEmpty()) "(memory empty)" else l.joinToString("\n") { "- $it" })
    })
}
