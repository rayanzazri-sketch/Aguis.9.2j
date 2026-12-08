package com.futurix.jarvis.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futurix.jarvis.Graph
import com.futurix.jarvis.data.ConversationEntity
import com.futurix.jarvis.data.MessageEntity
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(vm: ChatViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val msgs by vm.messages.collectAsStateWithLifecycle()
    val streaming by vm.streaming.collectAsStateWithLifecycle()
    val err by vm.error.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<Long?>(null) }
    val list = rememberLazyListState()
    val provider = remember(msgs.size, streaming == null) { Graph.providers.active().label }
    val attach = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { vm.attachmentText(ctx.contentResolver, uri)?.let { input = input + "\n" + it } }
    }
    LaunchedEffect(msgs.size, streaming) {
        val n = msgs.size + if (streaming != null) 1 else 0
        if (n > 0) list.scrollToItem(n - 1)
    }
    Column(Modifier.fillMaxSize().imePadding().padding(12.dp)) {
        Text("Model: $provider", style = MaterialTheme.typography.labelSmall)
        LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (msgs.isEmpty() && streaming == null) item {
                Text("Start a conversation. Configure a model in AI Models first (API key or local GGUF).")
            }
            items(msgs, key = { it.id }) { m ->
                val lastAssistant = streaming == null && m.id == msgs.lastOrNull()?.id && m.role == "assistant"
                Bubble(m.role, m.content)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    if (m.role == "user" && streaming == null) TextButton({ editingId = m.id; input = m.content }) { Text("Edit") }
                    if (lastAssistant) TextButton({ vm.regenerate() }) { Text("Regenerate") }
                }
            }
            streaming?.let { s -> item { Bubble("assistant", s.ifEmpty { "…" }) } }
        }
        err?.let { Text("Error: $it", color = MaterialTheme.colorScheme.error) }
        if (editingId != null) Text("Editing a message: sending replaces it and everything after it.", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton({ attach.launch(arrayOf("*/*")) }, enabled = streaming == null) { Text("Attach") }
            TextButton({ vm.summarize() }, enabled = streaming == null && msgs.isNotEmpty()) { Text("Summarize") }
            TextButton({
                scope.launch {
                    val id = vm.currentId() ?: return@launch
                    val md = vm.exportMarkdown(id) ?: return@launch
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, md.take(200_000)), "Share conversation"))
                }
            }, enabled = msgs.isNotEmpty()) { Text("Share") }
            if (editingId != null) TextButton({ editingId = null; input = "" }) { Text("Cancel edit") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Message JARVIS") }, maxLines = 5)
            Spacer(Modifier.width(8.dp))
            if (streaming != null) Button(onClick = vm::stop) { Text("Stop") }
            else Button(onClick = {
                val eid = editingId
                if (eid != null) vm.editAndResend(eid, input) else vm.send(input)
                editingId = null; input = ""
            }) { Text("Send") }
        }
    }
}

@Composable
fun Bubble(role: String, text: String) {
    val user = role == "user"
    val clip = LocalClipboardManager.current
    Box(Modifier.fillMaxWidth(), contentAlignment = if (user) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            color = if (user) MaterialTheme.colorScheme.primary.copy(alpha = .2f) else MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(16.dp), modifier = Modifier.widthIn(max = 340.dp)
        ) {
            Column(Modifier.padding(12.dp)) {
                text.split("```").forEachIndexed { i, part ->
                    if (i % 2 == 0) { if (part.isNotBlank()) Text(part.trim()) }
                    else {
                        val code = part.substringAfter('\n', part).trimEnd()
                        Surface(color = Color(0xFF0B1016), shape = RoundedCornerShape(8.dp)) {
                            Column {
                                Text(code, fontFamily = FontFamily.Monospace, color = Color(0xFFE6EEF5), modifier = Modifier.padding(8.dp))
                                TextButton(onClick = { clip.setText(AnnotatedString(code)) }) { Text("Copy") }
                            }
                        }
                    }
                }
                if (!user) TextButton({ clip.setText(AnnotatedString(text)) }) { Text("Copy all") }
            }
        }
    }
}

@Composable
fun ConversationsScreen(vm: ChatViewModel, searchMode: Boolean, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ConversationEntity?>(null) }
    var newTitle by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf<ConversationEntity?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val flow = remember(q, searchMode, showArchived) { if (searchMode) vm.search(q) else if (showArchived) vm.archived else vm.conversations }
    val items by flow.collectAsStateWithLifecycle(emptyList<ConversationEntity>())

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { note = vm.importJson(ctx.contentResolver, uri) }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val c = exporting; exporting = null
        if (uri != null && c != null) scope.launch {
            note = try {
                val json = vm.exportJson(c.id) ?: error("Conversation not found")
                ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray()) }; "Exported \"${c.title}\""
            } catch (e: Exception) { "Export failed: ${e.message}" }
        }
    }
    renaming?.let { c ->
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename conversation") },
            text = { OutlinedTextField(newTitle, { newTitle = it }, singleLine = true) },
            confirmButton = { TextButton({ vm.rename(c.id, newTitle); renaming = null }) { Text("Save") } },
            dismissButton = { TextButton({ renaming = null }) { Text("Cancel") } })
    }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        if (searchMode) OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Search titles and messages") })
        else Row {
            FilterChip(!showArchived, { showArchived = false }, { Text("Active") })
            Spacer(Modifier.width(8.dp))
            FilterChip(showArchived, { showArchived = true }, { Text("Archived") })
            Spacer(Modifier.width(8.dp))
            TextButton({ importer.launch(arrayOf("application/json", "*/*")) }) { Text("Import") }
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (items.isEmpty()) Text("No conversations.", Modifier.padding(8.dp))
        LazyColumn {
            items(items, key = { it.id }) { c ->
                var menu by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().clickable { vm.open(c.id); onOpen() }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text((if (c.pinned) "★ " else "") + c.title, Modifier.weight(1f))
                    Box {
                        TextButton({ menu = true }) { Text("⋮") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text(if (c.pinned) "Unpin" else "Pin") }, { vm.pin(c.id, !c.pinned); menu = false })
                            DropdownMenuItem({ Text("Rename") }, { newTitle = c.title; renaming = c; menu = false })
                            DropdownMenuItem({ Text(if (c.archived) "Unarchive" else "Archive") }, { vm.archive(c.id, !c.archived); menu = false })
                            DropdownMenuItem({ Text("Export (JSON)") }, { exporting = c; menu = false; saver.launch(c.title.take(30).replace('/', '_') + ".json") })
                            DropdownMenuItem({ Text("Delete") }, { vm.delete(c.id); menu = false })
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}
