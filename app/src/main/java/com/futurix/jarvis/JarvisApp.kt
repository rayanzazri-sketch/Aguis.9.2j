package com.futurix.jarvis

import android.app.Application
import android.content.ComponentCallbacks2
import androidx.room.Room
import com.futurix.jarvis.agent.AgentEngine
import com.futurix.jarvis.agent.TaskHistory
import com.futurix.jarvis.automation.AutomationLog
import com.futurix.jarvis.automation.AutomationStore
import com.futurix.jarvis.chat.ContextTrimmer
import com.futurix.jarvis.core.ChatMsg
import com.futurix.jarvis.core.ToolRegistry
import com.futurix.jarvis.data.JarvisDb
import com.futurix.jarvis.godot.registerGodotTools
import com.futurix.jarvis.memory.MemoryStore
import com.futurix.jarvis.models.*
import com.futurix.jarvis.projects.ProjectStore
import com.futurix.jarvis.security.PermissionManager
import com.futurix.jarvis.tools.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

class JarvisApp : Application() {
    override fun onCreate() { super.onCreate(); Graph.app = this; Graph.applyProject(); Graph.themeMode.value = Graph.settings.theme }
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Release the (large) local model when Android is short on memory or the process is cached.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) Graph.llama.unloadIfIdle()
    }
}

/** Manual service locator. Replace with DI if the graph grows. */
object Graph {
    lateinit var app: Application
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val themeMode = MutableStateFlow("system")
    val db by lazy { Room.databaseBuilder(app, JarvisDb::class.java, "jarvis.db").build() }
    val settings by lazy { SettingsStore(app) }
    val models by lazy { ModelManager(app) }
    val downloader by lazy { ModelDownloader(models.dir) { com.futurix.jarvis.models.DownloadService.start(app) } }
    val llama by lazy { LlamaEngine() }
    val permissions by lazy { PermissionManager(app) }
    val workspace by lazy { Workspace(File(app.filesDir, "workspace")) }
    val tools: ToolRegistry by lazy {
        DefaultToolRegistry().also {
            registerFileTools(it, workspace); registerEditTools(it, workspace); registerDeviceTools(it, app)
            registerGodotTools(it, workspace); registerMemoryTools(it) { memoryFile() }
            registerShellTools(it, workspace); com.futurix.jarvis.control.registerControlTools(it, app); registerTermuxTool(it, app); registerWhatsAppTool(it, app)
        }
    }
    val providers by lazy { Providers(settings, models, llama) }
    val agent by lazy {
        AgentEngine({ providers.active() }, tools, permissions, appScope,
            history = TaskHistory(File(app.filesDir, "agent_history")), context = { listOfNotNull(projectContext(), com.futurix.jarvis.control.CONTROL_PLAYBOOK).joinToString("\n\n") })
    }
    val projects by lazy { ProjectStore(File(app.filesDir, "projects")) }
    val automation by lazy { AutomationStore(app).also { AutomationLog.attach(File(app.filesDir, "automation.log")) } }
    val memory by lazy { MemoryStore { memoryFile() } }

    fun memoryFile(): File { val id = settings.activeProject
        return if (id.isNotEmpty() && projects.dir(id).exists()) File(projects.dir(id), "memory.md") else File(app.filesDir, "memory.md") }
    fun applyProject() { val id = settings.activeProject
        workspace.root = if (id.isNotEmpty() && projects.dir(id).exists()) projects.filesDir(id) else File(app.filesDir, "workspace").apply { mkdirs() } }
    fun activateProject(id: String?) { settings.activeProject = id ?: ""; applyProject() }
    fun projectContext(): String? { val id = settings.activeProject
        if (id.isEmpty() || !projects.dir(id).exists()) return null
        val p = projects.load(id)
        return "You are working in project \"${p.name}\".\n${p.description}\nInstructions: ${p.instructions}\nProject memory:\n${projects.memory(id)}" }

    /** System project context + history, trimmed to what the active provider can take. */
    fun prepareHistory(history: List<ChatMsg>): List<ChatMsg> {
        val all = listOfNotNull(projectContext()?.let { ChatMsg("system", it) }) + history
        return ContextTrimmer.trim(all, providers.active().contextChars)
    }
}
