package com.futurix.jarvis.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futurix.jarvis.Graph
import com.futurix.jarvis.agent.*
import java.text.DateFormat
import java.util.Date

@Composable
fun AgentTasksScreen() {
    val tasks by Graph.agent.tasks.collectAsStateWithLifecycle()
    var goal by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(goal, { goal = it }, Modifier.weight(1f), label = { Text("Task for the agent") })
            Spacer(Modifier.width(8.dp))
            Button({ if (goal.isNotBlank()) { Graph.agent.start(goal); goal = "" } }) { Text("Run") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ Graph.agent.cancelAll() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("EMERGENCY STOP") }
            OutlinedButton({ Graph.agent.clearFinished() }) { Text("Clear finished") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) { items(tasks.reversed(), key = { it.id }) { TaskCard(it) } }
    }
}

@Composable
private fun TaskCard(t: AgentTask) {
    val status by t.status.collectAsStateWithLifecycle()
    val events by t.events.collectAsStateWithLifecycle()
    val current by t.current.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    val fmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(t.goal, style = MaterialTheme.typography.titleSmall)
            Text("$status · started ${fmt.format(Date(t.startedAt))}" + (t.finishedAt?.let { " · ended ${fmt.format(Date(it))}" } ?: "") +
                (if (current.isNotEmpty()) " · $current" else ""), style = MaterialTheme.typography.bodySmall)
            Row {
                if (status == TaskStatus.RUNNING) TextButton({ Graph.agent.pause(t) }) { Text("Pause") }
                if (status == TaskStatus.PAUSED) TextButton({ Graph.agent.resume(t) }) { Text("Resume") }
                if (status == TaskStatus.RUNNING || status == TaskStatus.PAUSED) TextButton({ Graph.agent.cancel(t) }) { Text("Cancel") }
                if (status == TaskStatus.FAILED || status == TaskStatus.CANCELLED) TextButton({ Graph.agent.start(t.goal) }) { Text("Retry") }
                TextButton({ open = !open }) { Text(if (open) "Hide log" else "Inspect (${events.size})") }
                if (status != TaskStatus.RUNNING && status != TaskStatus.PAUSED) TextButton({ Graph.agent.remove(t) }) { Text("Delete") }
            }
            if (open) events.forEach { Text("[${it.kind}] ${it.text}", style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
fun SettingsScreen() {
    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Theme", style = MaterialTheme.typography.titleMedium)
        var theme by remember { mutableStateOf(Graph.settings.theme) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to "System", "dark" to "Dark", "light" to "Light").forEach { (k, label) ->
                FilterChip(theme == k, { theme = k; Graph.settings.theme = k; Graph.themeMode.value = k }, { Text(label) })
            }
        }
        HorizontalDivider()
        AssistantSettings()
        MemorySection()
        ScheduleSection()
        ControlSection()
        Text("Agent workspace: ${Graph.workspace.root.path}")
        Text("Tool permissions", style = MaterialTheme.typography.titleMedium)
        Graph.tools.all().forEach { t ->
            var on by remember(t.name) { mutableStateOf(Graph.permissions.isEnabled(t.name)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.name)
                    Text(t.description + if (t.requiresApproval) " • asks approval each time" else "", style = MaterialTheme.typography.bodySmall)
                }
                Switch(on, { on = it; Graph.permissions.setEnabled(t.name, it) })
            }
        }
    }
}
