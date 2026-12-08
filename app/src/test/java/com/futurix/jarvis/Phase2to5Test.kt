package com.futurix.jarvis

import com.futurix.jarvis.agent.*
import com.futurix.jarvis.core.*
import com.futurix.jarvis.models.GgufReader
import com.futurix.jarvis.tools.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files

class Phase2to5Test {
    private fun le(n: Int, f: ByteBuffer.() -> Unit) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).apply(f).array()

    @Test fun ggufHeaderParsed() {
        val o = ByteArrayOutputStream()
        fun str(s: String) { o.write(le(8) { putLong(s.length.toLong()) }); o.write(s.toByteArray()) }
        fun u32kv(k: String, v: Int) { str(k); o.write(le(4) { putInt(4) }); o.write(le(4) { putInt(v) }) }
        o.write("GGUF".toByteArray()); o.write(le(4) { putInt(3) }); o.write(le(8) { putLong(0) }); o.write(le(8) { putLong(3) })
        str("general.architecture"); o.write(le(4) { putInt(8) }); str("llama")
        u32kv("llama.context_length", 4096); u32kv("general.file_type", 15)
        val i = GgufReader.read(ByteArrayInputStream(o.toByteArray()))
        assertEquals("llama", i.architecture); assertEquals("Q4_K_M", i.quantization); assertEquals(4096L, i.contextLength)
    }
    @Test(expected = java.io.IOException::class) fun nonGgufRejected() { GgufReader.read(ByteArrayInputStream("hello world".toByteArray())) }

    @Test fun workspaceBlocksTraversal() {
        val ws = Workspace(Files.createTempDirectory("ws").toFile())
        ws.resolve("a/b.txt")
        assertThrows(SecurityException::class.java) { ws.resolve("../evil") }
    }

    private class Scripted(val replies: List<String>) : ModelProvider {
        var i = 0; override val id = "t"; override val label = "t"
        override fun supports(f: ModelFeature) = true
        override fun generate(messages: List<ChatMsg>): Flow<String> = flowOf(replies[minOf(i++, replies.lastIndex)])
    }
    private class Appr(val allow: Boolean) : Approver {
        override fun isEnabled(tool: String) = true
        override suspend fun request(tool: String, args: String) = allow
    }
    private fun engine(replies: List<String>, allow: Boolean = true): AgentEngine {
        val reg = DefaultToolRegistry()
        reg.register(FnTool("echo", "echo", false) { ToolResult.Success("got ${it["x"]}") })
        reg.register(FnTool("danger", "needs approval", true) { ToolResult.Success("did it") })
        return AgentEngine({ Scripted(replies) }, reg, Appr(allow), CoroutineScope(Dispatchers.Default))
    }
    private fun runTask(e: AgentEngine, goal: String) = runBlocking { e.start(goal).also { it.job!!.join() } }

    @Test fun agentCompletesWithToolCall() {
        val t = runTask(engine(listOf("1. echo", """{"tool":"echo","args":{"x":"hi"}}""", """{"final":"ok"}""")), "g")
        assertEquals(TaskStatus.DONE, t.status.value); assertTrue(t.events.value.any { it.text.contains("got hi") })
    }
    @Test fun agentStopsAfterRepeatedErrors() {
        val t = runTask(engine(listOf("plan", """{"tool":"nope","args":{}}""")), "g")
        assertEquals(TaskStatus.FAILED, t.status.value)
    }
    @Test fun deniedApprovalIsNotExecuted() {
        val t = runTask(engine(listOf("plan", """{"tool":"danger","args":{}}"""), allow = false), "g")
        assertTrue(t.events.value.any { it.text.contains("denied") }); assertFalse(t.events.value.any { it.text.contains("did it") })
    }
}
