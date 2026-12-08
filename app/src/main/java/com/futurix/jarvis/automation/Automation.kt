package com.futurix.jarvis.automation

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import java.io.File
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.futurix.jarvis.Graph
import com.futurix.jarvis.core.ChatMsg
import com.futurix.jarvis.core.complete
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.UUID

data class Rule(val id: String, val name: String, val packageName: String, val senderContains: String, val instruction: String, val enabled: Boolean)

object RuleCodec {
    fun encode(l: List<Rule>): String = JSONArray().also { a -> l.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("pkg", it.packageName)
        .put("sender", it.senderContains).put("instr", it.instruction).put("on", it.enabled)) } }.toString()
    fun decode(s: String): List<Rule> { val a = JSONArray(s)
        return (0 until a.length()).map { val o = a.getJSONObject(it); Rule(o.getString("id"), o.getString("name"), o.getString("pkg"), o.optString("sender"), o.optString("instr"), o.optBoolean("on", true)) } }
}

class AutomationStore(ctx: Context) {
    private val p = ctx.getSharedPreferences("automation", Context.MODE_PRIVATE)
    fun list(): List<Rule> = RuleCodec.decode(p.getString("rules", "[]")!!)
    fun save(l: List<Rule>) = p.edit().putString("rules", RuleCodec.encode(l)).apply()
    fun add(name: String, pkg: String, sender: String, instr: String) = save(list() + Rule(UUID.randomUUID().toString(), name, pkg, sender, instr, true))
}

/** Persistent log (file-backed, last 100 lines). */
object AutomationLog {
    val entries = MutableStateFlow<List<String>>(emptyList())
    private var file: File? = null
    fun attach(f: File) { file = f; f.parentFile?.mkdirs(); if (f.exists()) entries.value = runCatching { f.readLines().takeLast(100) }.getOrDefault(emptyList()) }
    fun add(s: String) {
        val line = "${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())}  ${s.replace('\n', ' ')}"
        entries.update { (it + line).takeLast(100) }
        file?.let { f -> runCatching { f.appendText(line + "\n"); if (f.length() > 200_000) f.writeText(entries.value.joinToString("\n", postfix = "\n")) } }
    }
    fun clear() { entries.value = emptyList(); file?.delete() }
}

/** A drafted reply waiting for the user's explicit approval. Held in memory only (PendingIntents cannot be persisted). */
class PendingReply(val id: String, val rule: String, val from: String, val message: String, val reply: String,
                   val action: Notification.Action?)

object PendingReplies {
    val items = MutableStateFlow<List<PendingReply>>(emptyList())
    fun add(p: PendingReply) = items.update { (it + p).takeLast(20) }
    fun dismiss(id: String) = items.update { l -> l.filter { it.id != id } }

    /** Sends through the notification's own RemoteInput reply action (the same mechanism as the "Reply" button). Only after approval. */
    fun approveAndSend(ctx: Context, p: PendingReply): String {
        val act = p.action ?: return "This notification has no Reply action, so JARVIS cannot send it. Copy the text and send it yourself."
        val inputs = act.remoteInputs
        if (inputs == null || inputs.isEmpty()) return "This notification has no Reply action, so JARVIS cannot send it."
        return try {
            val intent = Intent(); val b = Bundle()
            inputs.forEach { b.putCharSequence(it.resultKey, p.reply) }
            RemoteInput.addResultsToIntent(inputs, intent, b)
            act.actionIntent.send(ctx, 0, intent)
            dismiss(p.id); AutomationLog.add("[${p.rule}] APPROVED by user and sent to ${p.from}: ${p.reply}")
            "Sent via the notification's reply action"
        } catch (e: PendingIntent.CanceledException) {
            "The notification is gone (replied or dismissed), nothing was sent"
        } catch (e: Exception) { "Send failed: ${e.message}" }
    }
}

/** Reads notifications of apps named in user-enabled rules and drafts replies. NEVER sends anything. */
class JarvisNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var last = ""
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val rules = Graph.automation.list().filter { it.enabled && it.packageName == sbn.packageName }
        if (rules.isEmpty() || sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val title = sbn.notification.extras.getString(Notification.EXTRA_TITLE) ?: ""
        val text = sbn.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val sig = sbn.key + title + text; if (sig == last || text.isBlank()) return; last = sig
        rules.filter { it.senderContains.isBlank() || title.contains(it.senderContains, true) }.forEach { r ->
            scope.launch {
                try {
                    val reply = Graph.providers.active().complete(listOf(
                        ChatMsg("system", "Suggest ONE short, polite reply. Rule: ${r.instruction}. Output only the reply text."),
                        ChatMsg("user", "Message from $title: $text")))
                    AutomationLog.add("[${r.name}] $title: \"$text\" -> suggested reply: $reply   (not sent; waiting for your approval)")
                    val replyAction = sbn.notification.actions?.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true }
                    PendingReplies.add(PendingReply(UUID.randomUUID().toString(), r.name, title, text, reply.trim(), replyAction))
                } catch (e: Exception) { AutomationLog.add("[${r.name}] error: ${e.message}") }
            }
        }
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
