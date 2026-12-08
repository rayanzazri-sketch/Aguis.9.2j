package com.futurix.jarvis.models

import com.futurix.jarvis.chat.ContextTrimmer
import com.futurix.jarvis.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.locks.ReentrantLock

/** Receives raw UTF-8 bytes of generated text; return false to stop generation. Called from native code. */
fun interface TokenSink { fun onToken(bytes: ByteArray): Boolean }

/**
 * JNI bridge to llama.cpp (src/main/cpp/llama_jni.cpp). The native library only exists when llama.cpp was fetched
 * before building (scripts/fetch_llama_cpp.sh). Without it [available] is false and nothing here is called.
 */
object LlamaBridge {
    val available: Boolean = try { System.loadLibrary("jarvis_llama"); true } catch (t: Throwable) { false }
    external fun load(path: String, nCtx: Int, nThreads: Int): Long
    external fun free(handle: Long)
    external fun applyTemplate(handle: Long, roles: Array<String>, contents: Array<ByteArray>): ByteArray?
    external fun generate(handle: Long, prompt: ByteArray, maxTokens: Int, temperature: Float, sink: TokenSink): Int
}

/** Holds at most ONE loaded model (shared by chat, floating assistant, agent). Reloads only when path/context change. */
class LlamaEngine {
    private val lock = ReentrantLock()
    private var handle = 0L
    private var loadedPath: String? = null
    private var loadedCtx = 0
    private var loadedThreads = 0

    val isLoaded: Boolean get() = handle != 0L

    /** Runs [block] with a loaded model, holding the engine for the whole call (blocking). */
    fun <T> use(path: String, nCtx: Int, threads: Int, block: (Long) -> T): T {
        lock.lock()
        try {
            if (handle == 0L || loadedPath != path || loadedCtx != nCtx || loadedThreads != threads) {
                unloadLocked()
                handle = LlamaBridge.load(path, nCtx, threads)   // throws RuntimeException with a readable message
                loadedPath = path; loadedCtx = nCtx; loadedThreads = threads
            }
            return block(handle)
        } finally { lock.unlock() }
    }

    /** Frees the model if no generation is running. Returns true if memory was released. */
    fun unloadIfIdle(): Boolean {
        if (!lock.tryLock()) return false
        try { val had = handle != 0L; unloadLocked(); return had } finally { lock.unlock() }
    }

    private fun unloadLocked() {
        if (handle != 0L) { try { LlamaBridge.free(handle) } catch (t: Throwable) { } }
        handle = 0L; loadedPath = null
    }
}

class LocalLlamaProvider(private val s: SettingsStore, private val models: ModelManager, private val engine: LlamaEngine) : ModelProvider {
    override val id = "local"
    override val label: String get() = "Local: " + s.activeModel.ifEmpty { "no model selected" }
    override val contextChars: Int get() = (s.ctxSize - s.maxTokens).coerceAtLeast(256) * 3
    override fun supports(f: ModelFeature) = LlamaBridge.available && (f == ModelFeature.TEXT || f == ModelFeature.STREAMING)

    override fun generate(messages: List<ChatMsg>): Flow<String> = channelFlow {
        if (!LlamaBridge.available) throw UnsupportedOperationException(
            "This APK was built without the native llama.cpp engine. Run scripts/fetch_llama_cpp.sh and rebuild, or use an API key.")
        if (s.activeModel.isEmpty()) throw IllegalStateException("No local model selected. Import or download a GGUF in AI Models.")
        val f = models.file(s.activeModel)
        if (!f.isFile) throw IllegalStateException("Model file '${f.name}' not found. Re-import it.")
        val trimmed = ContextTrimmer.trim(messages, contextChars)
        val temp = s.temperature; val maxTok = s.maxTokens
        withContext(Dispatchers.IO) {
            try {
                engine.use(f.absolutePath, s.ctxSize, s.threads) { h ->
                    val templ = LlamaBridge.applyTemplate(h, trimmed.map { it.role }.toTypedArray(),
                        trimmed.map { it.content.toByteArray(Charsets.UTF_8) }.toTypedArray())
                    val prompt = templ ?: chatMlFallback(trimmed).toByteArray(Charsets.UTF_8)
                    LlamaBridge.generate(h, prompt, maxTok, temp, TokenSink { b -> trySendBlocking(String(b, Charsets.UTF_8)).isSuccess })
                }
            } catch (oom: OutOfMemoryError) {
                engine.unloadIfIdle()
                throw IllegalStateException("Out of memory while running the model. Use a smaller model/quantization or a smaller context size.")
            }
        }
    }

    companion object {
        /** Used only when the GGUF has no (supported) chat template. */
        fun chatMlFallback(m: List<ChatMsg>): String =
            m.joinToString("") { "<|im_start|>${it.role}\n${it.content}<|im_end|>\n" } + "<|im_start|>assistant\n"
    }
}

/** Heuristic checks shown in the Model Manager. Cannot prove a model runs; only flags obvious problems. */
object ModelCompat {
    fun warnings(m: InstalledModel, availableRamBytes: Long, ctx: Int): List<String> {
        val out = mutableListOf<String>()
        val i = m.info
        if (i == null) { out += "Invalid or unreadable GGUF header"; return out }
        if (availableRamBytes > 0 && m.sizeBytes > availableRamBytes * 0.7)
            out += "Model file is %.1f GB but only about %.1f GB RAM is free right now: it may not load".format(m.sizeBytes / 1e9, availableRamBytes / 1e9)
        if (i.contextLength != null && ctx > i.contextLength) out += "Configured context ($ctx) is larger than the model's trained context (${i.contextLength})"
        if (i.quantization == null) out += "Unknown quantization"
        return out
    }
}
