package com.futurix.jarvis.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.*
import com.futurix.jarvis.Graph
import com.futurix.jarvis.ui.screens.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JarvisRoot() {
    val nav = rememberNavController()
    val chatVm: ChatViewModel = viewModel()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val current = nav.currentBackStackEntryAsState().value?.destination?.route
    val approval by Graph.permissions.pending.collectAsStateWithLifecycle()
    val openChat = { nav.navigate(Destination.NewChat.route) { launchSingleTop = true } }

    approval?.let { r ->
        AlertDialog(
            onDismissRequest = { r.result.complete(false) },
            title = { Text("Allow \"${r.tool}\"?") }, text = { Text(r.args) },
            confirmButton = { TextButton({ r.result.complete(true) }) { Text("Allow") } },
            dismissButton = { TextButton({ r.result.complete(false) }) { Text("Deny") } })
    }
    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet {
            Text("JARVIS AI", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(24.dp))
            Destination.entries.forEach { d ->
                NavigationDrawerItem(label = { Text(d.title) }, selected = current == d.route,
                    modifier = Modifier.padding(horizontal = 12.dp), onClick = {
                        scope.launch { drawer.close() }
                        if (d == Destination.NewChat) chatVm.newChat()
                        nav.navigate(d.route) { launchSingleTop = true; popUpTo(Destination.NewChat.route) }
                    })
            }
        }
    }) {
        Scaffold(topBar = {
            TopAppBar(title = { Text(Destination.entries.firstOrNull { it.route == current }?.title ?: "JARVIS AI") },
                navigationIcon = { IconButton({ scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, "Menu") } })
        }) { pad ->
            NavHost(nav, Destination.NewChat.route, Modifier.padding(pad)) {
                composable(Destination.NewChat.route) { ChatScreen(chatVm) }
                composable(Destination.Search.route) { ConversationsScreen(chatVm, true) { openChat() } }
                composable(Destination.History.route) { ConversationsScreen(chatVm, false) { openChat() } }
                composable(Destination.Models.route) { ModelsScreen() }
                composable(Destination.AgentTasks.route) { AgentTasksScreen() }
                composable(Destination.Settings.route) { SettingsScreen() }
                composable(Destination.Projects.route) { ProjectsScreen() }
            }
        }
    }
}
