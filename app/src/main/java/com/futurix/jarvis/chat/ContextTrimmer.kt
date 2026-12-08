package com.futurix.jarvis.chat

import com.futurix.jarvis.core.ChatMsg

/** Keeps system messages and the newest messages that fit in [maxChars]. The newest message is always kept. */
object ContextTrimmer {
    fun trim(msgs: List<ChatMsg>, maxChars: Int): List<ChatMsg> {
        val system = msgs.filter { it.role == "system" }
        val rest = msgs.filter { it.role != "system" }
        var budget = maxChars - system.sumOf { it.content.length }
        val kept = ArrayDeque<ChatMsg>()
        for (m in rest.asReversed()) {
            if (kept.isNotEmpty() && budget - m.content.length < 0) break
            kept.addFirst(m); budget -= m.content.length
        }
        return system + kept
    }
}
