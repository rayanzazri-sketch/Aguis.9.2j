package com.futurix.jarvis.models

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.futurix.jarvis.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

enum class ApiType { OPENAI, ANTHROPIC, GEMINI }
data class ApiProfile(val id: String, val name: String, val type: ApiType, val baseUrl: String, val model: String, val apiKey: String)

class SettingsStore(private val ctx: Context) {
    private val p = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
    private fun openSecure(): SharedPreferences = EncryptedSharedPreferences.create(ctx, "jarvis_secure",
        MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    /** Lazy (startup speed). If the Keystore key was lost/corrupted, the unreadable file is reset (API keys must be re-entered). */
    private val sec: SharedPreferences by lazy {
        try { openSecure() } catch (e: Exception) { ctx.deleteSharedPreferences("jarvis_secure"); openSecure() }
    }
    var provider: String get() = p.getString("provider", "api")!!; set(v) = p.edit().putString("provider", v).apply()
    var activeModel: String get() = p.getString("activeModel", "")!!; set(v) = p.edit().putString("activeModel", v).apply()
    var activeProject: String get() = p.getString("activeProject", "")!!; set(v) = p.edit().putString("activeProject", v).apply()
    var activeProfileId: String get() = p.getString("activeProfile", "")!!; set(v) = p.edit().putString("activeProfile", v).apply()

    var theme: String get() = p.getString("theme", "system")!!; set(v) = p.edit().putString("theme", v).apply()
    var ctxSize: Int get() = p.getInt("ctxSize", 2048); set(v) = p.edit().putInt("ctxSize", v.coerceIn(512, 32768)).apply()
    var threads: Int get() = p.getInt("threads", Runtime.getRuntime().availableProcessors().coerceIn(1, 4)); set(v) = p.edit().putInt("threads", v.coerceIn(1, 16)).apply()
    var temperature: Float get() = p.getFloat("temperature", 0.7f); set(v) = p.edit().putFloat("temperature", v.coerceIn(0f, 2f)).apply()
    var maxTokens: Int get() = p.getInt("maxTokens", 512); set(v) = p.edit().putInt("maxTokens", v.coerceIn(16, 8192)).apply()

    fun profiles(): List<ApiProfile> {
        val a = JSONArray(sec.getString("profiles", "[]"))
        return (0 until a.length()).map { val o = a.getJSONObject(it)
            ApiProfile(o.getString("id"), o.getString("name"), ApiType.valueOf(o.getString("type")), o.getString("baseUrl"), o.getString("model"), o.getString("apiKey")) }
    }
    fun saveProfiles(l: List<ApiProfile>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("type", it.type.name).put("baseUrl", it.baseUrl).put("model", it.model).put("apiKey", it.apiKey)) }
        sec.edit().putString("profiles", a.toString()).apply()   // API keys live only in encrypted prefs
    }
    fun activeProfile(): ApiProfile? = profiles().let { l -> l.firstOrNull { it.id == activeProfileId } ?: l.firstOrNull() }
}

/** One provider for any hosted API: OpenAI-compatible (OpenAI, OpenRouter, Groq, LM Studio, llama.cpp server...), Anthropic, Gemini. */
class ApiProvider(private val pr: ApiProfile?) : ModelProvider {
    override val id = pr?.id ?: "none"; override val label = pr?.name ?: "No API configured"
    override fun supports(f: ModelFeature) = f == ModelFeature.TEXT || f == ModelFeature.STREAMING || f == ModelFeature.IMAGE_INPUT

    private fun msgs(l: List<ChatMsg>, t: ApiType) = JSONArray().also { a -> l.forEach { m ->
        val imgs = m.media.filter { it.mime.startsWith("image/") }
        if (imgs.isEmpty()) a.put(JSONObject().put("role", m.role).put("content", m.content))
        else a.put(JSONObject().put("role", m.role).put("content", JSONArray().also { c ->
            imgs.forEach { im -> c.put(if (t == ApiType.ANTHROPIC) JSONObject().put("type", "image").put("source", JSONObject().put("type", "base64").put("media_type", im.mime).put("data", im.b64))
                else JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:${im.mime};base64,${im.b64}"))) }
            c.put(JSONObject().put("type", "text").put("text", m.content)) })) } }

    private fun extract(t: ApiType, j: JSONObject): String? = when (t) {
        ApiType.OPENAI -> j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")?.let { if (it.isNull("content")) null else it.optString("content") }
        ApiType.ANTHROPIC -> if (j.optString("type") == "content_block_delta") j.optJSONObject("delta")?.optString("text") else null
        ApiType.GEMINI -> j.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)?.optString("text")
    }

    override fun generate(messages: List<ChatMsg>): Flow<String> = flow {
        val p = pr ?: throw IOException("No API configured. Add an API key in AI Models.")
        val base = p.baseUrl.trimEnd('/')
        val sys = messages.filter { it.role == "system" }.joinToString("\n") { it.content }
        val rest = messages.filter { it.role != "system" }
        val url: String; val headers: Map<String, String>; val body = JSONObject()
        when (p.type) {
            ApiType.OPENAI -> { url = "$base/chat/completions"; headers = mapOf("Authorization" to "Bearer ${p.apiKey}")
                body.put("model", p.model).put("stream", true).put("messages", msgs(messages, ApiType.OPENAI)) }
            ApiType.ANTHROPIC -> { url = "$base/v1/messages"; headers = mapOf("x-api-key" to p.apiKey, "anthropic-version" to "2023-06-01")
                body.put("model", p.model).put("max_tokens", 4096).put("stream", true).put("messages", msgs(rest, ApiType.ANTHROPIC))
                if (sys.isNotBlank()) body.put("system", sys) }
            ApiType.GEMINI -> {
                url = "$base/v1beta/models/${p.model}:streamGenerateContent?alt=sse"
                headers = mapOf("x-goog-api-key" to p.apiKey)

                val contents = JSONArray()
                rest.forEach { msg ->
                    val parts = JSONArray()
                    parts.put(JSONObject().put("text", msg.content))
                    msg.media.forEach { media ->
                        parts.put(
                            JSONObject().put(
                                "inlineData",
                                JSONObject()
                                    .put("mimeType", media.mime)
                                    .put("data", media.b64)
                            )
                        )
                    }
                    contents.put(
                        JSONObject()
                            .put("role", if (msg.role == "assistant") "model" else "user")
                            .put("parts", parts)
                    )
                }
                body.put("contents", contents)

                if (sys.isNotBlank()) {
                    body.put(
                        "systemInstruction",
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", sys))
                        )
                    )
                }
            }
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"; conn.doOutput = true; conn.connectTimeout = 15000; conn.readTimeout = 120000
            conn.setRequestProperty("Content-Type", "application/json")
            if (p.apiKey.isNotBlank()) headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode !in 200..299)
                throw IOException("HTTP ${conn.responseCode}: ${conn.errorStream?.bufferedReader()?.readText()?.take(300)}")
            val r = conn.inputStream.bufferedReader()
            while (true) {
                currentCoroutineContext().ensureActive()
                val line = r.readLine() ?: break
                if (!line.startsWith("data:")) continue
                val d = line.removePrefix("data:").trim()
                if (d == "[DONE]") break
                val j = runCatching { JSONObject(d) }.getOrNull() ?: continue
                val t = extract(p.type, j); if (!t.isNullOrEmpty()) emit(t)
            }
        } finally { conn.disconnect() }
    }.flowOn(Dispatchers.IO)
}

class Providers(private val s: SettingsStore, models: ModelManager, val engine: LlamaEngine) {
    val local = LocalLlamaProvider(s, models, engine)
    fun active(): ModelProvider = if (s.provider == "local") local else ApiProvider(s.activeProfile())
}
