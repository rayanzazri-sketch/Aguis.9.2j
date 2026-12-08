package com.futurix.jarvis.ui.screens

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futurix.jarvis.Graph
import com.futurix.jarvis.core.ChatMsg
import com.futurix.jarvis.core.complete
import com.futurix.jarvis.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel : ViewModel() {
    private val dao get() = Graph.db.chat()
    private val convId = MutableStateFlow<String?>(null)
    val messages = convId.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else dao.messages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val conversations = dao.conversations().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val archived = dao.archived().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val streaming = MutableStateFlow<String?>(null)
    val error = MutableStateFlow<String?>(null)
    val notice = MutableStateFlow<String?>(null)
    private var job: Job? = null
    val busy: Boolean get() = job?.isActive == true

    fun newChat() { if (!busy) { convId.value = null; error.value = null } }
    fun open(id: String) { if (!busy) { convId.value = id; error.value = null } }
    fun search(q: String) = dao.search(q)
    fun pin(id: String, p: Boolean) { viewModelScope.launch { dao.pin(id, p) } }
    fun archive(id: String, a: Boolean) { viewModelScope.launch { dao.archive(id, a); if (a && convId.value == id) convId.value = null } }
    fun rename(id: String, title: String) { if (title.isNotBlank()) viewModelScope.launch { dao.rename(id, title.trim().take(80)) } }
    fun delete(id: String) { viewModelScope.launch { dao.delete(id); if (convId.value == id) convId.value = null } }
    fun stop() { job?.cancel() }

    fun send(text: String) { if (text.isNotBlank()) launchGen(text) { id -> dao.insert(MessageEntity(conversationId = id, role = "user", content = text, createdAt = System.currentTimeMillis())); true } }

    /** Deletes the last assistant answer(s) and asks the model again. */
    fun regenerate() {
        val id = convId.value ?: return
        launchGen("") { cid ->
            val last = dao.messagesOnce(cid).lastOrNull { it.role == "user" } ?: return@launchGen false
            dao.deleteFrom(cid, last.id + 1); true
        }
    }

    /** Replaces message [msgId] (and everything after it) with [text] and generates a new answer. */
    fun editAndResend(msgId: Long, text: String) {
        val id = convId.value ?: return
        if (text.isBlank()) return
        launchGen(text) { cid ->
            dao.deleteFrom(cid, msgId)
            dao.insert(MessageEntity(conversationId = cid, role = "user", content = text, createdAt = System.currentTimeMillis())); true
        }
    }

    private fun launchGen(titleHint: String, prepare: suspend (String) -> Boolean) {
        if (busy) return
        job = viewModelScope.launch {
            error.value = null
            val provider = Graph.providers.active()
            val now = System.currentTimeMillis()
            val id = convId.value ?: UUID.randomUUID().toString().also {
                dao.upsert(ConversationEntity(it, titleHint.take(40).ifBlank { "New chat" }, provider.id, updatedAt = now)); convId.value = it
            }
            if (!prepare(id)) return@launch
            val history = com.futurix.jarvis.core.PendingMedia.attachTo(Graph.prepareHistory(dao.messagesOnce(id).map { ChatMsg(it.role, it.content) }))
            val sb = StringBuilder(); streaming.value = ""
            try { provider.generate(history).collect { sb.append(it); streaming.value = sb.toString() } }
            catch (e: CancellationException) { throw e }
            catch (e: Throwable) { error.value = e.message ?: e.toString() }
            finally {
                withContext(NonCancellable) {
                    if (sb.isNotEmpty()) dao.insert(MessageEntity(conversationId = id, role = "assistant", content = sb.toString(), createdAt = System.currentTimeMillis()))
                    dao.touch(id, System.currentTimeMillis()); streaming.value = null
                }
            }
        }
    }

    /** Asks the model for a summary of the current conversation and stores it as a message. */
    fun summarize() {
        val id = convId.value ?: return
        if (busy) return
        job = viewModelScope.launch {
            error.value = null; streaming.value = ""
            try {
                val msgs = dao.messagesOnce(id).map { ChatMsg(it.role, it.content) }
                val s = Graph.providers.active().complete(Graph.prepareHistory(msgs) + ChatMsg("user", "Summarize this conversation in at most 8 short bullet points."))
                if (s.isNotBlank()) { dao.insert(MessageEntity(conversationId = id, role = "assistant", content = "**Summary**\n$s", createdAt = System.currentTimeMillis())) }
            } catch (e: CancellationException) { throw e }
            catch (e: Throwable) { error.value = e.message ?: e.toString() }
            finally { streaming.value = null }
        }
    }

    suspend fun exportJson(id: String): String? {
        val c = dao.conversation(id) ?: return null
        return ConversationExport.toJson(c, dao.messagesOnce(id))
    }
    suspend fun exportMarkdown(id: String): String? {
        val c = dao.conversation(id) ?: return null
        return ConversationExport.toMarkdown(c, dao.messagesOnce(id))
    }
    fun currentId(): String? = convId.value

    /** Imports a conversation JSON as a NEW conversation. Returns a message for the user. */
    suspend fun importJson(cr: ContentResolver, uri: Uri): String = withContext(Dispatchers.IO) {
        try {
            val text = cr.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val imp = ConversationExport.fromJson(text)
            val id = UUID.randomUUID().toString(); val now = System.currentTimeMillis()
            dao.upsert(ConversationEntity(id, imp.title, imp.modelId, updatedAt = now))
            imp.messages.forEachIndexed { i, m -> dao.insert(MessageEntity(conversationId = id, role = m.first, content = m.second, createdAt = now + i)) }
            "Imported \"${imp.title}\" (${imp.messages.size} messages)"
        } catch (e: Exception) { "Import failed: ${e.message}" }
    }

    /** Images (any API provider; downscaled to 1280px JPEG) and audio (Gemini only). Held in memory and sent with the next message. */
    private fun attachMedia(cr: ContentResolver, uri: Uri, type: String): String? {
        try {
            val p = Graph.providers.active()
            if (!p.supports(com.futurix.jarvis.core.ModelFeature.IMAGE_INPUT)) { error.value = "The active model (local GGUF) cannot take images/audio. Switch to an API model that supports them."; return null }
            val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: run { error.value = "Could not read the file"; return null }
            if (type.startsWith("audio/")) {
                if (!p.label.contains("gemini", true) || bytes.size > 8_000_000) { error.value = "Audio input needs a Gemini model and a file under 8 MB (other providers here do not accept audio)."; return null }
                com.futurix.jarvis.core.PendingMedia.add(com.futurix.jarvis.core.Media(type, android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))); return "[audio attached]"
            }
            val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: run { error.value = "Unreadable image"; return null }
            val s = 1280f / maxOf(bmp.width, bmp.height).coerceAtLeast(1); val out = java.io.ByteArrayOutputStream()
            (if (s < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true) else bmp)
                .compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
            com.futurix.jarvis.core.PendingMedia.add(com.futurix.jarvis.core.Media("image/jpeg", android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)))
            return "[image attached]"
        } catch (e: Exception) { error.value = "Attachment failed: ${e.message}"; return null }
    }

    /** Reads a text attachment (max ~20k chars). Images and binaries are refused with a clear message. */
    suspend fun attachmentText(cr: ContentResolver, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val type = cr.getType(uri) ?: ""
            if (type.startsWith("image/") || type.startsWith("audio/")) return@withContext attachMedia(cr, uri, type)
            var name = "file"; var size = -1L
            cr.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
                }
            }
            if (size > 5_000_000) { error.value = "File is larger than 5 MB; not attached."; return@withContext null }
            val text = cr.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            if (text.contains('\u0000')) { error.value = "'$name' looks like a binary file; only text files can be attached."; return@withContext null }
            val clipped = text.length > 20_000
            "[Attached file: $name${if (clipped) " (first 20000 characters)" else ""}]\n```\n${text.take(20_000)}\n```\n"
        } catch (e: Exception) { error.value = "Could not read the file: ${e.message}"; null }
    }
}
