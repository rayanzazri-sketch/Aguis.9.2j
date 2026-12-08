package com.futurix.jarvis.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.app.ActivityManager
import android.content.Context
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.futurix.jarvis.Graph
import com.futurix.jarvis.models.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private val PRESETS = listOf(
    Triple("OpenAI", ApiType.OPENAI, "https://api.openai.com/v1"),
    Triple("OpenRouter", ApiType.OPENAI, "https://openrouter.ai/api/v1"),
    Triple("Groq", ApiType.OPENAI, "https://api.groq.com/openai/v1"),
    Triple("Anthropic", ApiType.ANTHROPIC, "https://api.anthropic.com"),
    Triple("Gemini", ApiType.GEMINI, "https://generativelanguage.googleapis.com"),
    Triple("Custom (OpenAI-compatible)", ApiType.OPENAI, ""))

@Composable
fun ModelsScreen() {
    val scope = rememberCoroutineScope(); val s = Graph.settings
    var models by remember { mutableStateOf<List<InstalledModel>>(emptyList()) }
    var profiles by remember { mutableStateOf(s.profiles()) }
    var status by remember { mutableStateOf<String?>(null) }
    var provider by remember { mutableStateOf(s.provider) }
    var activeId by remember { mutableStateOf(s.activeProfile()?.id) }
    var active by remember { mutableStateOf(s.activeModel) }
    var preset by remember { mutableStateOf(PRESETS[0]) }
    var url by remember { mutableStateOf(PRESETS[0].third) }
    var model by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    val ctx = LocalContext.current
    fun availRam(): Long { val mi = ActivityManager.MemoryInfo(); (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi); return mi.availMem }
    val dl by Graph.downloader.state.collectAsStateWithLifecycle()
    var dlUrl by remember { mutableStateOf("") }
    var ctxText by remember { mutableStateOf(s.ctxSize.toString()) }
    var thrText by remember { mutableStateOf(s.threads.toString()) }
    var tmpText by remember { mutableStateOf(s.temperature.toString()) }
    var maxText by remember { mutableStateOf(s.maxTokens.toString()) }
    fun reload() { scope.launch { models = withContext(Dispatchers.IO) { Graph.models.list() } } }
    LaunchedEffect(Unit) { reload() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            status = "Importing…"
            status = try { val n = withContext(Dispatchers.IO) { Graph.models.import(uri) }; reload(); "Imported $n" }
            catch (e: Exception) { "Import failed: ${e.message}" }
        }
    }
    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Option 1 — Add an AI API key", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PRESETS.forEach { pr -> FilterChip(preset == pr, { preset = pr; url = pr.third }, { Text(pr.first) }) }
        }
        OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Base URL") })
        OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("Model name (exactly as the provider lists it)") })
        OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("API key (stored encrypted)") }, visualTransformation = PasswordVisualTransformation())
        Button({
            if (url.isBlank() || model.isBlank()) status = "Base URL and model name are required"
            else { val p = ApiProfile(UUID.randomUUID().toString(), preset.first, preset.second, url.trim(), model.trim(), key.trim())
                s.saveProfiles(s.profiles() + p); s.activeProfileId = p.id; s.provider = "api"
                profiles = s.profiles(); activeId = p.id; provider = "api"; key = ""; status = "API added and selected" }
        }) { Text("Add API") }
        profiles.forEach { p ->
            Card(Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp)) {
                Column(Modifier.weight(1f)) { Text(p.name); Text("${p.model} · ${p.type}", style = MaterialTheme.typography.bodySmall) }
                TextButton({ s.activeProfileId = p.id; s.provider = "api"; activeId = p.id; provider = "api" }) { Text(if (provider == "api" && activeId == p.id) "Active ✓" else "Use") }
                TextButton({ s.saveProfiles(s.profiles().filter { it.id != p.id }); profiles = s.profiles(); activeId = s.activeProfile()?.id }) { Text("Delete") }
            } }
        }
        HorizontalDivider()
        Text("Option 2 — Local model (GGUF)", style = MaterialTheme.typography.titleMedium)
        Text(if (LlamaBridge.available) "Native llama.cpp engine: available in this APK."
             else "Native llama.cpp engine: NOT built into this APK (run scripts/fetch_llama_cpp.sh and rebuild). Files can still be imported and inspected.",
            style = MaterialTheme.typography.bodySmall)
        Button({ picker.launch(arrayOf("*/*")) }) { Text("Import GGUF file") }
        OutlinedTextField(dlUrl, { dlUrl = it }, Modifier.fillMaxWidth(), label = { Text("Download link to a .gguf file") }, singleLine = true)
        val d = dl
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ Graph.downloader.start(Graph.appScope, dlUrl) }, enabled = d?.phase != DownloadPhase.RUNNING && dlUrl.isNotBlank()) { Text("Download") }
            OutlinedButton({ Graph.downloader.pause() }, enabled = d?.phase == DownloadPhase.RUNNING) { Text("Pause") }
            OutlinedButton({ Graph.downloader.resume(Graph.appScope) }, enabled = d?.phase == DownloadPhase.PAUSED || d?.phase == DownloadPhase.FAILED) { Text("Resume") }
            OutlinedButton({ Graph.downloader.cancelAndDelete() }, enabled = d != null && d.phase != DownloadPhase.DONE) { Text("Cancel") }
        }
        if (d != null) {
            if (d.total > 0) LinearProgressIndicator(progress = { (d.downloaded.toFloat() / d.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text("${d.name}: ${d.phase} · %.2f / %s GB".format(d.downloaded / 1e9, if (d.total > 0) "%.2f".format(d.total / 1e9) else "?") +
                (d.error?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
            LaunchedEffect(d.phase) { if (d.phase == DownloadPhase.DONE) reload() }
        }
        Text("Downloads only continue while JARVIS stays open.", style = MaterialTheme.typography.bodySmall)
        Text("Inference settings", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(ctxText, { ctxText = it.filter(Char::isDigit); ctxText.toIntOrNull()?.let { v -> s.ctxSize = v } }, Modifier.weight(1f), label = { Text("Context") }, singleLine = true)
            OutlinedTextField(thrText, { thrText = it.filter(Char::isDigit); thrText.toIntOrNull()?.let { v -> s.threads = v } }, Modifier.weight(1f), label = { Text("Threads") }, singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(tmpText, { tmpText = it; it.toFloatOrNull()?.let { v -> s.temperature = v } }, Modifier.weight(1f), label = { Text("Temperature") }, singleLine = true)
            OutlinedTextField(maxText, { maxText = it.filter(Char::isDigit); maxText.toIntOrNull()?.let { v -> s.maxTokens = v } }, Modifier.weight(1f), label = { Text("Max new tokens") }, singleLine = true)
        }
        FilterChip(provider == "local", { provider = "local"; s.provider = "local" }, { Text("Use local engine") })
        status?.let { Text(it) }
        models.forEach { m ->
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                Text(m.fileName, style = MaterialTheme.typography.titleSmall)
                val i = m.info
                Text("%.2f GB".format(m.sizeBytes / 1e9) + (i?.let { " · ${it.architecture} · ${it.sizeLabel ?: "?"} · ${it.quantization ?: "?"} · ctx ${it.contextLength ?: "?"}" } ?: " · invalid GGUF header"))
                ModelCompat.warnings(m, availRam(), s.ctxSize).forEach { w -> Text("⚠ $w", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Row {
                    TextButton({ s.activeModel = m.fileName; active = m.fileName }) { Text(if (active == m.fileName) "Active ✓" else "Set active") }
                    TextButton({ Graph.llama.unloadIfIdle(); Graph.models.delete(m.fileName); if (active == m.fileName) { s.activeModel = ""; active = "" }; reload() }) { Text("Delete") }
                }
            } }
        }
        Text("Free storage: %.1f GB · free RAM now: %.1f GB".format(Graph.models.freeBytes() / 1e9, availRam() / 1e9))
    }
}
