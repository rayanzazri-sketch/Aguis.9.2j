package com.futurix.jarvis.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.futurix.jarvis.automation.ScheduleStore

@Composable
fun ScheduleSection() {
    val context = LocalContext.current
    val store = remember(context) { ScheduleStore(context.applicationContext) }
    var items by remember { mutableStateOf(store.list()) }
    var name by remember { mutableStateOf("") }; var goal by remember { mutableStateOf("") }; var time by remember { mutableStateOf("08:00") }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text("Scheduled agent tasks (daily)", style = MaterialTheme.typography.titleMedium)
        Text("Runs the agent at the set time. Tools still ask for approval; unanswered requests are denied after 2 minutes.", style = MaterialTheme.typography.bodySmall)
        items.forEach { s ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("%02d:%02d  %s".format(s.hour, s.minute, s.name), Modifier.weight(1f))
                Switch(s.enabled, { store.toggle(s.id); items = store.list() })
                TextButton({ store.remove(s.id); items = store.list() }) { Text("Delete") }
            }
        }
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(goal, { goal = it }, label = { Text("Goal for the agent") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(time, { time = it }, label = { Text("Time HH:MM (24h)") }, modifier = Modifier.fillMaxWidth())
        val hm = Regex("(\\d{1,2}):(\\d{2})").matchEntire(time.trim())?.destructured?.let { (h, m) -> h.toInt() to m.toInt() }
            ?.takeIf { it.first in 0..23 && it.second in 0..59 }
        Button({ hm?.let { store.add(name.ifBlank { "Task" }, goal, it.first, it.second); name = ""; goal = ""; items = store.list() } },
            enabled = hm != null && goal.isNotBlank()) { Text("Add") }
    }
}
