package com.futurix.jarvis.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futurix.jarvis.Graph
import com.futurix.jarvis.automation.AutomationLog
import com.futurix.jarvis.automation.PendingReplies
import android.os.Build
import com.futurix.jarvis.floating.FloatingService

@Composable
fun AssistantSettings() {
    val ctx = LocalContext.current
    var status by remember { mutableStateOf("") }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { status = if (it) "Microphone granted" else "Microphone denied" }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { status = if (it) "Notifications allowed" else "Notifications denied (approval alerts and the floating assistant's Stop button will not show)" }
    val pendingReplies by PendingReplies.items.collectAsStateWithLifecycle()
    var sendMsg by remember { mutableStateOf<String?>(null) }
    var rules by remember { mutableStateOf(Graph.automation.list()) }
    var rName by remember { mutableStateOf("") }; var rPkg by remember { mutableStateOf("com.whatsapp") }
    var rSender by remember { mutableStateOf("") }; var rInstr by remember { mutableStateOf("Reply politely and briefly") }
    val log by AutomationLog.entries.collectAsStateWithLifecycle()
    val termux = ctx.packageManager.getLaunchIntentForPackage("com.termux")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Floating assistant", style = MaterialTheme.typography.titleMedium)
        Text("Bubble over other apps with a visible notification (Stop button). The microphone is used only when you tap Mic.", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))) }) { Text("Overlay permission") }
            Button({ mic.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Microphone") }
            Button({ if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS) else status = "Notifications need no permission on this Android version" }) { Text("Notifications") }
            Button({ if (!Settings.canDrawOverlays(ctx)) status = "Grant overlay permission first"
                else { ContextCompat.startForegroundService(ctx, Intent(ctx, FloatingService::class.java)); status = "Started" } }) { Text("Start") }
            Button({ ctx.startService(Intent(ctx, FloatingService::class.java).setAction(FloatingService.ACTION_STOP)); status = "Stopped" },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Stop") }
        }
        if (status.isNotEmpty()) Text(status)
        HorizontalDivider()
        Text("Termux", style = MaterialTheme.typography.titleMedium)
        Text(if (termux != null) "Termux detected. The agent tool termux_run asks your approval before each command." else "Termux is not installed (get it from F-Droid or GitHub).")
        Text("One-time setup in Termux:  mkdir -p ~/.termux && echo 'allow-external-apps=true' >> ~/.termux/termux.properties  — restart Termux, then grant JARVIS the \"Run commands in Termux environment\" permission in Android app permissions.", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ termux?.let { ctx.startActivity(it) } }, enabled = termux != null) { Text("Open Termux") }
            Button({ ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }) { Text("App permissions") }
        }
        HorizontalDivider()
        Text("Reply suggestions (automation)", style = MaterialTheme.typography.titleMedium)
        Text("Reads notifications of the app you choose and drafts replies with your AI. Notification text is sent to your selected AI provider. Nothing is ever sent automatically.", style = MaterialTheme.typography.bodySmall)
        Button({ ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) { Text("Notification access") }
        OutlinedTextField(rName, { rName = it }, Modifier.fillMaxWidth(), label = { Text("Rule name") })
        OutlinedTextField(rPkg, { rPkg = it }, Modifier.fillMaxWidth(), label = { Text("App package") })
        OutlinedTextField(rSender, { rSender = it }, Modifier.fillMaxWidth(), label = { Text("Sender/title contains (optional)") })
        OutlinedTextField(rInstr, { rInstr = it }, Modifier.fillMaxWidth(), label = { Text("Reply instruction") })
        Button({ if (rName.isNotBlank() && rPkg.isNotBlank()) { Graph.automation.add(rName.trim(), rPkg.trim(), rSender.trim(), rInstr.trim()); rules = Graph.automation.list(); rName = "" } }) { Text("Add rule") }
        rules.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(r.name); Text("${r.packageName} · ${r.senderContains.ifBlank { "any sender" }}", style = MaterialTheme.typography.bodySmall) }
                Switch(r.enabled, { on -> Graph.automation.save(Graph.automation.list().map { if (it.id == r.id) it.copy(enabled = on) else it }); rules = Graph.automation.list() })
                TextButton({ Graph.automation.save(Graph.automation.list().filter { it.id != r.id }); rules = Graph.automation.list() }) { Text("Delete") }
            }
        }
        Text("Replies waiting for your approval", style = MaterialTheme.typography.titleSmall)
        if (pendingReplies.isEmpty()) Text("(none)", style = MaterialTheme.typography.bodySmall)
        pendingReplies.forEach { p ->
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                Text("${p.from}: ${p.message}", style = MaterialTheme.typography.bodySmall)
                Text("Suggested reply: ${p.reply}")
                Row {
                    TextButton({ sendMsg = PendingReplies.approveAndSend(ctx, p) }) { Text("Approve & send") }
                    TextButton({ PendingReplies.dismiss(p.id) }) { Text("Dismiss") }
                }
            } }
        }
        sendMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Text("Automation log", style = MaterialTheme.typography.titleSmall)
        TextButton({ AutomationLog.clear() }) { Text("Clear log") }
        SelectionContainer { Column { if (log.isEmpty()) Text("(empty)"); log.takeLast(20).reversed().forEach { Text(it, style = MaterialTheme.typography.bodySmall) } } }
        HorizontalDivider()
    }
}
