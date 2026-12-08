package com.futurix.jarvis.core

/** Pure evidence checks used by the Task Verification Engine (no Android deps, unit-testable). */
object Verify {
    /** True if (the start of) [text] is visible in a screen dump. Whitespace-insensitive, case-sensitive. */
    fun textShown(dump: String, text: String): Boolean {
        val needle = text.trim().take(40).replace(Regex("\\s+"), " ")
        if (needle.isEmpty()) return false
        return dump.replace(Regex("\\s+"), " ").contains(needle)
    }

    /** True if the screen content differs (ignoring the numbering prefix of each line). */
    fun screenChanged(before: String, after: String): Boolean = norm(before) != norm(after)
    private fun norm(d: String) = d.lines().joinToString("\n") { it.replace(Regex("^\\s*\\[?\\d+\\]?[.:)]?\\s*"), "") }.trim()
}
