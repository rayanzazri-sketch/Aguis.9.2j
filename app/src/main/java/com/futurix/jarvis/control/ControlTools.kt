package com.futurix.jarvis.control

import android.app.Application
import android.content.Intent
import com.futurix.jarvis.core.*
import com.futurix.jarvis.tools.FnTool
import com.futurix.jarvis.core.Verify
import kotlinx.coroutines.delay

private const val NEED = "Accessibility service is OFF. Ask the user to enable 'JARVIS AI' in Settings > Accessibility (Agent screen has a button)."
private fun svc() = JarvisAccessibilityService.instance

/** Rules the agent follows when driving other apps. Appended to the agent's context. */
const val CONTROL_PLAYBOOK = """Phone control: loop = screen_read -> ONE action -> screen_read to verify. Use open_app first, then screen_*.
Prefer screen_tap with index from the last screen_read; use text only if unique. After opening an app or tapping, call screen_wait 1500 before reading.
Apps (WhatsApp, Snapchat, Instagram, Discord, Gmail, ...): to reply, open the chat, screen_type the reply, tap the send button. To delete/clean something, do it item by item and confirm with the user first.
NEVER: enter passwords, payment details or 2FA codes; change account/security settings; send, post or delete anything the user did not ask for; act if the screen is not what you expect (stop and report instead).
If the user's goal is done or you are stuck after 3 tries, stop and say what you see."""

fun registerControlTools(r: ToolRegistry, app: Application) {
    fun need(): ToolResult? = if (svc() == null) ToolResult.Failure(NEED) else null
    r.register(FnTool("screen_read", "Read the current screen as a numbered list. Use before every action.", true) { need() ?: ToolResult.Success(svc()!!.dump()) })
    r.register(FnTool("screen_tap", "Tap something. args: index (from screen_read) OR text OR x and y", true) { a ->
        need() ?: run {
            val s = svc()!!
            val pre = s.dump()
            val ok = when { a["index"] != null -> s.tapIndex(a["index"]!!.trim().toInt()); a["text"] != null -> s.tapText(a["text"]!!)
                a["x"] != null && a["y"] != null -> s.tapXY(a["x"]!!.toInt(), a["y"]!!.toInt()); else -> return@run ToolResult.Failure("give index, text, or x+y") }
            if (!ok) return@run ToolResult.Failure("tap failed; call screen_read again")
            delay(600)
            if (Verify.screenChanged(pre, s.dump())) ToolResult.Success("tapped; screen changed")
            else ToolResult.Attempted("tap dispatched", "screen did not change; the tap may have had no effect") } })
    r.register(FnTool("screen_type", "Type text into the focused/first input field (never password fields). args: text", true) { a ->
        need() ?: run {
            val text = a["text"] ?: ""
            if (!svc()!!.typeText(text)) return@run ToolResult.Failure("no editable field found; tap the field first")
            delay(300)
            // Verify: the text must now be visible on screen (password fields are hidden by dump(), so they stay ATTEMPTED).
            when (Verify.textShown(svc()!!.dump(), text)) {
                true -> ToolResult.Success("typed and confirmed on screen")
                else -> ToolResult.Attempted("text was sent to the field", "could not see it on screen; call screen_read to check")
            } } })
    r.register(FnTool("screen_scroll", "Scroll. args: direction = up|down|left|right", true) { a ->
        need() ?: if (svc()!!.scroll(a["direction"] ?: "down")) ToolResult.Success("scrolled") else ToolResult.Failure("scroll failed") })
    r.register(FnTool("screen_key", "System key. args: key = back|home|recents|notifications", true) { a ->
        need() ?: if (svc()!!.global(a["key"] ?: "")) ToolResult.Success("done") else ToolResult.Failure("unknown key") })
    r.register(FnTool("screen_wait", "Wait for the UI to load. args: ms (max 5000)", false) { a ->
        delay((a["ms"]?.toLongOrNull() ?: 1000).coerceIn(100, 5000)); ToolResult.Success("waited") })
    r.register(FnTool("godot_open", "Open the Godot editor app for Android (org.godotengine.editor.v4) if installed. Godot cannot run inside JARVIS; export a project folder with the SAF export first, then open it in Godot.", true) {
        val pm = app.packageManager
        val i = listOf("org.godotengine.editor.v4", "org.godotengine.editor.v4.debug").firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it) }
        if (i == null) ToolResult.Failure("Godot editor for Android is not installed")
        else { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); ToolResult.Success("Godot editor opened. Choose the exported project folder there.") } })
}
