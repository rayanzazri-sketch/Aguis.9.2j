package com.futurix.jarvis.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.futurix.jarvis.control.JarvisAccessibilityService

@Composable
fun ControlSection() {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text("Phone control (Accessibility)", style = MaterialTheme.typography.titleMedium)
        Text(if (JarvisAccessibilityService.instance != null) "Status: ON" else "Status: OFF (re-open this screen after enabling)", style = MaterialTheme.typography.bodySmall)
        Text("Lets the agent read the screen and tap/type/scroll in any app. Every action still asks for your approval. Passwords are never read or typed.", style = MaterialTheme.typography.bodySmall)
        Button({ ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Open Accessibility settings") }
    }
}
