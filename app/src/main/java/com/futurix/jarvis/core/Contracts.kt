package com.futurix.jarvis.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.toList

enum class ModelFeature { TEXT, IMAGE_INPUT, TOOL_CALLING, STREAMING }
data class Media(val mime: String, val b64: String)
data class ChatMsg(val role: String, val content: String, val media: List<Media> = emptyList())

/** Image/audio attached in the UI; sent with the NEXT request only (not stored in the database). */
object PendingMedia {
    private val items = java.util.concurrent.CopyOnWriteArrayList<Media>()
    fun add(m: Media) { items.add(m) }
    fun clear() = items.clear()
    fun attachTo(h: List<ChatMsg>): List<ChatMsg> {
        if (items.isEmpty()) return h
        val i = h.indexOfLast { it.role == "user" }; if (i < 0) return h
        val m = items.toList(); items.clear()
        return h.toMutableList().also { it[i] = it[i].copy(media = m) }
    }
}

interface ModelProvider {
    val id: String
    val label: String
    /** Approximate number of characters of history this provider can take. */
    val contextChars: Int get() = 120_000
    fun supports(f: ModelFeature): Boolean
    fun generate(messages: List<ChatMsg>): Flow<String>
}
suspend fun ModelProvider.complete(m: List<ChatMsg>): String = generate(m).toList().joinToString("")

sealed interface ToolResult {
    data class Success(val output: String) : ToolResult
    data class Failure(val reason: String) : ToolResult
    data class Unsupported(val explanation: String) : ToolResult
    /** Action was performed but its effect could NOT be confirmed (never report this as done). */
    data class Attempted(val output: String, val note: String) : ToolResult
    /** Needs a permission, approval or user action before it can run. */
    data class Blocked(val reason: String) : ToolResult
}

/** Task Verification Engine vocabulary: COMPLETED means performed AND verified. */
enum class VerifyStatus { COMPLETED, ATTEMPTED, FAILED, BLOCKED, UNSUPPORTED }
fun ToolResult.status(): VerifyStatus = when (this) {
    is ToolResult.Success -> VerifyStatus.COMPLETED
    is ToolResult.Attempted -> VerifyStatus.ATTEMPTED
    is ToolResult.Failure -> VerifyStatus.FAILED
    is ToolResult.Blocked -> VerifyStatus.BLOCKED
    is ToolResult.Unsupported -> VerifyStatus.UNSUPPORTED
}
fun ToolResult.text(): String = when (this) {
    is ToolResult.Success -> output
    is ToolResult.Failure -> "ERROR: $reason"
    is ToolResult.Unsupported -> "UNSUPPORTED: $explanation"
    is ToolResult.Attempted -> "ATTEMPTED (not verified): $output. $note"
    is ToolResult.Blocked -> "BLOCKED: $reason"
}.take(4000)

interface Tool {
    val name: String
    val description: String
    val requiresApproval: Boolean
    suspend fun execute(args: Map<String, String>): ToolResult
}
interface ToolRegistry { fun register(tool: Tool); fun find(name: String): Tool?; fun all(): List<Tool> }
interface Approver { fun isEnabled(tool: String): Boolean; suspend fun request(tool: String, args: String): Boolean }
