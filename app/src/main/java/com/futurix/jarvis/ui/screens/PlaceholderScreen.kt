package com.futurix.jarvis.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.futurix.jarvis.navigation.Destination

/** Honest status screen: the feature is NOT implemented yet. */
@Composable
fun PlaceholderScreen(d: Destination) {
    Column(Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(d.title, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        val msg = if (d.arrivesInPhase <= 1) "Settings foundation: theme follows system. More options arrive in later phases."
                  else "Not implemented yet. Planned for Phase ${d.arrivesInPhase}."
        Text(msg, style = MaterialTheme.typography.bodyMedium)
    }
}
