package com.futurix.jarvis

import com.futurix.jarvis.agent.*
import com.futurix.jarvis.chat.ContextTrimmer
import com.futurix.jarvis.core.ChatMsg
import com.futurix.jarvis.data.*
import com.futurix.jarvis.memory.MemoryStore
import com.futurix.jarvis.models.*
import com.futurix.jarvis.tools.*
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files

class Phase11Test {
    private fun tmp() = Files.createTempDirectory("j").toFile()

    // ---- conversations
    @Test fun conversationJsonRoundTrip() {
        val c = ConversationEntity("id1", "Title \"quoted\" عربي", "m1", updatedAt = 1)
        val ms = listOf(MessageEntity(1, "id1", "user", "hi\n```code```", 1), MessageEntity(2, "id1", "assistant", "hello 😀", 2))
        val imp = ConversationExport.fromJson(ConversationExport.toJson(c, ms))
        assertEquals(c.title, imp.title); assertEquals("m1", imp.modelId)
        assertEquals(listOf("user" to "hi\n```code```", "assistant" to "hello 😀"), imp.messages)
        assertTrue(ConversationExport.toMarkdown(c, ms).contains("**JARVIS**"))
    }
    @Test(expected = IllegalArgumentException::class) fun importRejectsForeignJson() { ConversationExport.fromJson("""{"format":"other","messages":[]}""") }

    @Test fun trimmerKeepsSystemAndNewest() {
        val m = listOf(ChatMsg("system", "S"), ChatMsg("user", "a".repeat(100)), ChatMsg("assistant", "b".repeat(100)), ChatMsg("user", "c".repeat(100)))
        val t = ContextTrimmer.trim(m, 250)
        assertEquals("S", t.first().content); assertEquals("c".repeat(100), t.last().content); assertEquals(3, t.size)
        assertEquals(2, ContextTrimmer.trim(m, 10).size)   // system + newest are always kept
    }

    // ---- memory
    @Test fun memoryAddSearchRemoveAndRefuseSecrets() {
        val f = File(tmp(), "m.md"); val s = MemoryStore { f }
        assertNull(s.add("User prefers Arabic answers")); assertNull(s.add("Project uses Godot 4.7"))
        assertNotNull(s.add("my password is hunter2")); assertNotNull(s.add("card 4111 1111 1111 1111"))
        assertEquals(2, s.lines().size); assertEquals(listOf("Project uses Godot 4.7"), s.search("godot"))
        s.remove(0); assertEquals(listOf("Project uses Godot 4.7"), s.lines())
        assertTrue(s.exportMarkdown().contains("- Project uses Godot 4.7"))
    }

    // ---- diff + backups
    @Test fun diffShowsChanges() {
        val d = LineDiff.unified(listOf("a", "b", "c"), listOf("a", "B", "c"))
        assertTrue(d.contains("- b")); assertTrue(d.contains("+ B"))
        assertEquals("(no differences)", LineDiff.unified(listOf("x"), listOf("x")))
    }
    @Test fun backupsAreKeptPerPathAndRestorable() {
        val ws = Workspace(tmp())
        val a = ws.resolve("a/x.txt"); val b = ws.resolve("b/x.txt")
        a.parentFile!!.mkdirs(); b.parentFile!!.mkdirs()
        a.writeText("A1"); b.writeText("B1")
        ws.backup(a); a.writeText("A2"); ws.backup(b)
        assertEquals(1, Backups.list(ws, a).size); assertEquals(1, Backups.list(ws, b).size)   // same file name, different folders
        assertEquals("A1", Backups.list(ws, a).first().readText())
    }

    // ---- agent history
    @Test fun taskHistoryPersistsAndMarksInterrupted() {
        val h = TaskHistory(tmp())
        val done = AgentTask("t1", "goal one"); done.log("final", "ok"); done.status.value = TaskStatus.DONE; done.finishedAt = 5; h.save(done)
        val running = AgentTask("t2", "goal two"); running.log("plan", "p"); h.save(running)
        val l = h.loadAll().associateBy { it.id }
        assertEquals(TaskStatus.DONE, l.getValue("t1").status.value); assertEquals("ok", l.getValue("t1").events.value.single().text)
        assertEquals(TaskStatus.FAILED, l.getValue("t2").status.value)
        assertTrue(l.getValue("t2").events.value.any { it.text.contains("Interrupted") })
        h.delete("t1"); assertEquals(1, h.loadAll().size)
    }

    // ---- models
    @Test fun fileNameFromUrl() {
        assertEquals("m.Q4_K_M.gguf", ModelDownloader.fileNameFrom("https://h.co/a/b/resolve/main/m.Q4_K_M.gguf?download=true"))
        assertThrows(IllegalArgumentException::class.java) { ModelDownloader.fileNameFrom("https://h.co/file.zip") }
    }
    @Test fun compatWarnings() {
        val m = InstalledModel("x.gguf", 8_000_000_000, GgufInfo("llama", "x", "7B", "Q4_K_M", 4096))
        val w = ModelCompat.warnings(m, 4_000_000_000, 8192)
        assertEquals(2, w.size)
        assertTrue(ModelCompat.warnings(InstalledModel("bad.gguf", 1, null), 0, 2048).first().contains("Invalid"))
    }
    @Test fun chatMlFallbackEndsWithAssistantTurn() {
        val s = LocalLlamaProvider.chatMlFallback(listOf(ChatMsg("user", "hi")))
        assertTrue(s.startsWith("<|im_start|>user\nhi<|im_end|>")); assertTrue(s.endsWith("<|im_start|>assistant\n"))
    }

    private fun minimalGguf(extra: Int): ByteArray {
        val o = ByteArrayOutputStream()
        o.write("GGUF".toByteArray())
        o.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(3).array())
        o.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(0).array())
        o.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(0).array())
        o.write(ByteArray(extra) { (it % 251).toByte() })
        return o.toByteArray()
    }

    @Test fun downloaderResumesFromPartFile() = runBlocking {
        val data = minimalGguf(300_000)
        var range: String? = null
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/m.gguf") { ex ->
            range = ex.requestHeaders.getFirst("Range")
            val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            ex.sendResponseHeaders(if (range != null) 206 else 200, (data.size - from).toLong())
            ex.responseBody.use { it.write(data, from, data.size - from) }
        }
        server.start()
        try {
            val dir = tmp()
            File(dir, "m.gguf.part").writeBytes(data.copyOfRange(0, 100_000))     // simulates a paused download
            val dl = ModelDownloader(dir)
            dl.start(CoroutineScope(Dispatchers.Default), "http://127.0.0.1:${server.address.port}/m.gguf")
            val end = withTimeout(15_000) { dl.state.first { it != null && (it.phase == DownloadPhase.DONE || it.phase == DownloadPhase.FAILED) } }
            assertEquals(end?.error, DownloadPhase.DONE, end?.phase)
            assertEquals("bytes=100000-", range)
            assertArrayEquals(data, File(dir, "m.gguf").readBytes())
            assertFalse(File(dir, "m.gguf.part").exists())
        } finally { server.stop(0) }
    }
}
