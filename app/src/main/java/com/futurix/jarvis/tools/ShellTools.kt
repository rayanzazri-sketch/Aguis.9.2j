package com.futurix.jarvis.tools

import android.app.Application
import android.app.PendingIntent
import android.content.*
import android.net.Uri
import com.futurix.jarvis.core.*
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Runs a shell command; kills it on timeout or coroutine cancellation. Returns (exitCode, output). */
object ShellRunner {
    suspend fun run(shell: String, cmd: String, dir: File, timeoutMs: Long = 20_000): Pair<Int, String> = coroutineScope {
        val p = ProcessBuilder(shell, "-c", cmd).directory(dir).redirectErrorStream(true).start()
        val killer = thread(isDaemon = true) { try { Thread.sleep(timeoutMs); p.destroyForcibly() } catch (e: InterruptedException) { } }
        val reader = async(Dispatchers.IO) { val out = p.inputStream.bufferedReader().readText(); p.waitFor() to out.take(8000) }
        try { reader.await() } finally { killer.interrupt(); p.destroyForcibly() }
    }
}

object TermuxResults {
    val waiting = ConcurrentHashMap<String, CompletableDeferred<String>>()
    val counter = AtomicInteger(1)
}

class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getStringExtra("id") ?: return
        val b = i.getBundleExtra("result")
        val text = "exit=${b?.getInt("exitCode")}\n${b?.getString("stdout") ?: ""}" + (b?.getString("stderr")?.takeIf { it.isNotBlank() }?.let { "\n[stderr] $it" } ?: "")
        TermuxResults.waiting[id]?.complete(text)
    }
}

fun registerShellTools(r: ToolRegistry, ws: Workspace) {
    r.register(FnTool("run_shell", "Run a command with Android's /system/bin/sh inside the workspace (toybox utilities only, no root, 20s timeout). args: command", true) { a ->
        val (code, out) = ShellRunner.run("/system/bin/sh", a["command"] ?: "", ws.root)
        if (code == 0) ToolResult.Success(out.ifEmpty { "(no output)" }) else ToolResult.Failure("exit=$code\n$out")
    })
}

fun registerTermuxTool(r: ToolRegistry, app: Application) {
    r.register(FnTool("termux_run", "Run a bash command in the real Termux app (needs Termux installed, allow-external-apps=true, and the RUN_COMMAND permission granted). args: command", true) { a ->
        val id = UUID.randomUUID().toString(); val d = CompletableDeferred<String>(); TermuxResults.waiting[id] = d
        val cb = Intent(app, TermuxResultReceiver::class.java).putExtra("id", id)
        val pi = PendingIntent.getBroadcast(app, TermuxResults.counter.getAndIncrement(), cb, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val i = Intent("com.termux.RUN_COMMAND").setClassName("com.termux", "com.termux.app.RunCommandService")
            .putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", a["command"] ?: ""))
            .putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            .putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pi)
        val started = try { app.startForegroundService(i) != null } catch (e: SecurityException) { false }
        if (!started) { TermuxResults.waiting.remove(id); ToolResult.Failure("Termux not installed, or RUN_COMMAND permission / allow-external-apps is not enabled") }
        else { val res = withTimeoutOrNull(30_000) { d.await() }; TermuxResults.waiting.remove(id)
            if (res == null) ToolResult.Failure("Timed out waiting for Termux (30s)") else ToolResult.Success(res) }
    })
}

fun registerWhatsAppTool(r: ToolRegistry, app: Application) {
    r.register(FnTool("whatsapp_prepare", "Open WhatsApp with a prefilled message. The USER must press Send; JARVIS cannot send automatically. args: text, phone (optional, country code)", true) { a ->
        val phone = (a["phone"] ?: "").filter { it.isDigit() }; val text = Uri.encode(a["text"] ?: "")
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(if (phone.isNotEmpty()) "https://wa.me/$phone?text=$text" else "https://wa.me/?text=$text"))
            .setPackage("com.whatsapp").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { app.startActivity(i); ToolResult.Success("WhatsApp opened with the message prefilled. Nothing has been sent; the user must press Send.") }
        catch (e: ActivityNotFoundException) { ToolResult.Failure("WhatsApp is not installed") }
    })
}
