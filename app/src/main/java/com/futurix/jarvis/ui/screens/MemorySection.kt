package com.futurix.jarvis.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.futurix.jarvis.Graph

/** Memory of the ACTIVE project (or the global memory when no project is open): search, add, delete, export, clear. */
@Composable
fun MemorySection() {
    val ctx = LocalContext.current
    var version by remember { mutableStateOf(0) }
    var q by remember { mutableStateOf("") }
    var newNote by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val scope = Graph.settings.activeProject.let { if (it.isEmpty()) "global memory" else "memory of the active project" }
    val lines = remember(version, q, scope) { Graph.memory.search(q) }
    val all = remember(version, scope) { Graph.memory.lines() }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) note = try { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Graph.memory.exportMarkdown().toByteArray()) }; "Exported" }
            catch (e: Exception) { "Export failed: ${e.message}" }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("Delete all notes in this memory?") },
        confirmButton = { TextButton({ Graph.memory.clear(); version++; confirmClear = false }) { Text("Delete") } },
        dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel") } })
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Memory", style = MaterialTheme.typography.titleMedium)
        Text("Showing the $scope. JARVIS saves nothing automatically except through the approved 'remember' tool; passwords, codes and card numbers are refused.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Search memory") }, singleLine = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(newNote, { newNote = it }, Modifier.weight(1f), label = { Text("New note") }, singleLine = true)
            TextButton({ note = Graph.memory.add(newNote) ?: "Saved".also { newNote = "" }; version++ }) { Text("Add") }
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (lines.isEmpty()) Text("(no notes)")
        lines.forEach { line ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(line, Modifier.weight(1f))
                TextButton({ val idx = all.indexOf(line); if (idx >= 0) Graph.memory.remove(idx); version++ }) { Text("Delete") }
            }
        }
        Row { TextButton({ export.launch("jarvis-memory.md") }, enabled = all.isNotEmpty()) { Text("Export") }
            TextButton({ confirmClear = true }, enabled = all.isNotEmpty()) { Text("Clear all") } }
        HorizontalDivider()
    }
}
