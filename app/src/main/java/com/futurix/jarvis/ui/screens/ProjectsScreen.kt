package com.futurix.jarvis.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalContext
import com.futurix.jarvis.tools.SafSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.futurix.jarvis.Graph
import com.futurix.jarvis.projects.Project

@Composable
fun ProjectsScreen() {
    var projects by remember { mutableStateOf(Graph.projects.list()) }
    var active by remember { mutableStateOf(Graph.settings.activeProject) }
    var name by remember { mutableStateOf("") }; var desc by remember { mutableStateOf("") }; var instr by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Project?>(null) }; var mem by remember { mutableStateOf("") }
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var syncMsg by remember { mutableStateOf<String?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch { syncMsg = "Importing…"
            syncMsg = try { val (n, c) = withContext(Dispatchers.IO) { SafSync.importTree(ctx, uri, Graph.workspace.root) }; "Imported $c files into workspace folder '$n'" }
                      catch (e: Exception) { "Import failed: ${e.message}" } }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch { syncMsg = "Exporting…"
            syncMsg = try { val c = withContext(Dispatchers.IO) { SafSync.exportTree(ctx, Graph.workspace.root, uri) }; "Exported $c files to the chosen folder" }
                      catch (e: Exception) { "Export failed: ${e.message}" } }
    }
    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("New project", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") })
        OutlinedTextField(desc, { desc = it }, Modifier.fillMaxWidth(), label = { Text("Description") })
        OutlinedTextField(instr, { instr = it }, Modifier.fillMaxWidth(), label = { Text("Instructions for the AI") })
        Button({ if (name.isNotBlank()) { Graph.projects.create(name.trim(), desc, instr); projects = Graph.projects.list(); name = ""; desc = ""; instr = "" } }) { Text("Create") }
        HorizontalDivider()
        Text("Files (agent workspace)", style = MaterialTheme.typography.titleMedium)
        Text("JARVIS only sees its private workspace. Copy a folder in (for example a Godot project), let the agent edit it, then export it back.", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ importer.launch(null) }) { Text("Import folder") }
            OutlinedButton({ exporter.launch(null) }) { Text("Export to folder") }
        }
        syncMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (active.isNotEmpty()) Text("Active project files (agent workspace): ${Graph.workspace.root.path}", style = MaterialTheme.typography.bodySmall)
        projects.forEach { p ->
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                Text(p.name, style = MaterialTheme.typography.titleSmall); if (p.description.isNotBlank()) Text(p.description)
                Row {
                    TextButton({ Graph.activateProject(if (active == p.id) null else p.id); active = Graph.settings.activeProject }) { Text(if (active == p.id) "Active ✓ (tap to close)" else "Open") }
                    TextButton({ editing = p; mem = Graph.projects.memory(p.id) }) { Text("Memory") }
                    TextButton({ if (active == p.id) { Graph.activateProject(null); active = "" }; Graph.projects.delete(p.id); projects = Graph.projects.list(); if (editing?.id == p.id) editing = null }) { Text("Delete") }
                }
            } }
        }
        editing?.let { e ->
            Text("Memory — ${e.name}", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(mem, { mem = it }, Modifier.fillMaxWidth(), minLines = 4)
            Button({ Graph.projects.setMemory(e.id, mem) }) { Text("Save memory") }
        }
    }
}
