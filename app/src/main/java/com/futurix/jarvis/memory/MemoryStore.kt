package com.futurix.jarvis.memory

import java.io.File

/** Line-based memory file ("- note" per line). Refuses obviously sensitive text. */
class MemoryStore(private val file: () -> File) {
    fun lines(): List<String> = file().let { f ->
        if (!f.exists()) emptyList() else f.readLines().map { it.removePrefix("- ").trim() }.filter { it.isNotBlank() }
    }
    fun search(q: String): List<String> = if (q.isBlank()) lines() else lines().filter { it.contains(q, ignoreCase = true) }

    /** Returns null on success, or the reason the note was refused. */
    fun add(text: String): String? {
        val t = text.replace("\n", " ").trim()
        if (t.isEmpty()) return "Empty note"
        if (looksSensitive(t)) return "Refused: the note looks like a password, key, code or card number"
        val f = file(); f.parentFile?.mkdirs(); f.appendText("- $t\n"); return null
    }
    fun remove(index: Int) { val l = lines().toMutableList(); if (index in l.indices) { l.removeAt(index); write(l) } }
    fun clear() { file().delete() }
    fun exportMarkdown(): String = "# JARVIS memory\n\n" + lines().joinToString("\n") { "- $it" } + "\n"
    private fun write(l: List<String>) { val f = file(); f.parentFile?.mkdirs(); f.writeText(l.joinToString("") { "- $it\n" }) }

    companion object {
        private val PATTERNS = listOf(
            Regex("(?i)\\b(password|passwd|passcode|pin code|otp|verification code|api[_ -]?key|secret|token)\\b\\s*(is|=|:)"),
            Regex("\\b(?:\\d[ -]?){13,19}\\b"),
            Regex("(?i)\\b(sk|pk|ghp|xox[bap])[-_][A-Za-z0-9_-]{16,}"))
        fun looksSensitive(t: String) = PATTERNS.any { it.containsMatchIn(t) }
    }
}
