package com.futurix.jarvis.models

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

enum class DownloadPhase { RUNNING, PAUSED, DONE, FAILED }
data class DownloadState(val name: String, val url: String, val downloaded: Long, val total: Long,
                         val phase: DownloadPhase, val error: String? = null)

/**
 * Resumable GGUF download over HTTP(S) using Range requests. Only works while the app process is alive
 * (DownloadService keeps the process alive; if the system kills it anyway, resume from .part). Pause keeps the ".part" file; Resume continues from it. No auth headers are sent
 * (gated Hugging Face models need a different flow).
 */
class ModelDownloader(private val dir: File, private val onActive: (() -> Unit)? = null) {
    val state = MutableStateFlow<DownloadState?>(null)
    private var job: Job? = null

    companion object {
        fun fileNameFrom(url: String): String {
            val path = url.substringBefore('?').substringBefore('#').trimEnd('/')
            val n = path.substringAfterLast('/')
            require(n.endsWith(".gguf", ignoreCase = true)) { "The link must point to a .gguf file" }
            return File(n).name
        }
    }

    fun start(scope: CoroutineScope, url: String) {
        if (job?.isActive == true) return
        val name = try { fileNameFrom(url.trim()) } catch (e: Exception) {
            state.value = DownloadState("", url, 0, -1, DownloadPhase.FAILED, e.message); return }
        job = scope.launch(Dispatchers.IO) { run(url.trim(), name) }
        onActive?.invoke()
    }

    fun resume(scope: CoroutineScope) { state.value?.takeIf { it.phase == DownloadPhase.PAUSED || it.phase == DownloadPhase.FAILED }?.let { start(scope, it.url) } }
    fun pause() { job?.cancel() }
    fun cancelAndDelete() { job?.cancel(); state.value?.let { File(dir, it.name + ".part").delete() }; state.value = null }

    private suspend fun run(url: String, name: String) {
        val part = File(dir, "$name.part"); val dest = File(dir, name)
        var downloaded = if (part.exists()) part.length() else 0L
        var total = -1L
        try {
            state.value = DownloadState(name, url, downloaded, total, DownloadPhase.RUNNING)
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = true; conn.connectTimeout = 20000; conn.readTimeout = 30000
                if (downloaded > 0) conn.setRequestProperty("Range", "bytes=$downloaded-")
                val code = conn.responseCode
                if (code == 416) { finish(part, dest, name, url); return }          // already complete
                if (code !in listOf(200, 206)) throw IOException("HTTP $code")
                val append = code == 206
                if (!append) downloaded = 0
                val len = conn.contentLengthLong
                total = if (len > 0) downloaded + len else -1
                if (total > 0 && total - downloaded > dir.usableSpace) throw IOException("Not enough storage space")
                var lastUi = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(part, append).use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf); if (n < 0) break
                            out.write(buf, 0, n); downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastUi > 300) { lastUi = now; state.value = DownloadState(name, url, downloaded, total, DownloadPhase.RUNNING) }
                        }
                    }
                }
                if (total > 0 && downloaded < total) throw IOException("Connection ended early ($downloaded of $total bytes). Press Resume.")
            } finally { conn.disconnect() }
            finish(part, dest, name, url)
        } catch (e: CancellationException) {
            state.value = DownloadState(name, url, if (part.exists()) part.length() else 0, total, DownloadPhase.PAUSED); throw e
        } catch (e: Exception) {
            state.value = DownloadState(name, url, if (part.exists()) part.length() else 0, total, DownloadPhase.FAILED, e.message ?: e.toString())
        }
    }

    private fun finish(part: File, dest: File, name: String, url: String) {
        try { part.inputStream().use { GgufReader.read(it) } } catch (e: Exception) {
            part.delete(); throw IOException("Downloaded file is not a valid GGUF: ${e.message}") }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) throw IOException("Could not move the finished file into place")
        state.value = DownloadState(name, url, dest.length(), dest.length(), DownloadPhase.DONE)
    }
}
