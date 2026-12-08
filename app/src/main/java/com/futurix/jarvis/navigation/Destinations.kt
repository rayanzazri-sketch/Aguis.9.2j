package com.futurix.jarvis.navigation

enum class Destination(val route: String, val title: String, val arrivesInPhase: Int) {
    NewChat("chat", "New Chat", 2),
    Search("search", "Search", 2),
    Projects("projects", "Projects", 6),
    AgentTasks("tasks", "Agent Tasks", 10),
    Models("models", "AI Models", 3),
    History("history", "History", 2),
    Settings("settings", "Settings", 1)
}
