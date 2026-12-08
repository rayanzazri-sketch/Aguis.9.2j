package com.futurix.jarvis.data

import org.json.JSONArray
import org.json.JSONObject

/** Export/import of a single conversation as JSON, plus a readable Markdown export. */
object ConversationExport {
    data class Imported(val title: String, val modelId: String?, val messages: List<Pair<String, String>>)

    fun toJson(c: ConversationEntity, msgs: List<MessageEntity>): String = JSONObject()
        .put("format", "jarvis-conversation").put("version", 1)
        .put("title", c.title).put("modelId", c.modelId ?: JSONObject.NULL)
        .put("messages", JSONArray().also { a ->
            msgs.forEach { a.put(JSONObject().put("role", it.role).put("content", it.content).put("createdAt", it.createdAt)) }
        }).toString(2)

    fun toMarkdown(c: ConversationEntity, msgs: List<MessageEntity>): String = buildString {
        append("# ").append(c.title).append("\n\n")
        msgs.forEach { append("**").append(if (it.role == "user") "You" else "JARVIS").append("**\n\n").append(it.content).append("\n\n") }
    }

    fun fromJson(s: String): Imported {
        val j = JSONObject(s)
        require(j.optString("format") == "jarvis-conversation") { "Not a JARVIS conversation file" }
        val a = j.getJSONArray("messages")
        val msgs = (0 until a.length()).map { val o = a.getJSONObject(it); o.getString("role") to o.getString("content") }
        require(msgs.all { it.first == "user" || it.first == "assistant" }) { "Unexpected message role" }
        return Imported(j.optString("title", "Imported chat").ifBlank { "Imported chat" },
            if (j.isNull("modelId")) null else j.optString("modelId"), msgs)
    }
}
