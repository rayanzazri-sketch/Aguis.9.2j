package com.futurix.jarvis.agent

import com.futurix.jarvis.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.util.UUID

enum class TaskStatus { RUNNING, PAUSED, DONE, FAILED, CANCELLED }
data class AgentEvent(val time: Long, val kind: String, val text: String)

class AgentTask(val id: String, val goal: String, val startedAt: Long = System.currentTimeMillis()) {
    val status = MutableStateFlow(TaskStatus.RUNNING)
    val events = MutableStateFlow<List<AgentEvent>>(emptyList())
    val current = MutableStateFlow("Starting")
    val paused = MutableStateFlow(false)
    @Volatile var finishedAt: Long? = null
    var job: Job? = null
    fun log(kind: String, text: String) { events.update { it + AgentEvent(System.currentTimeMillis(), kind, text) } }
}

class AgentEngine(
    private val provider: () -> ModelProvider, private val tools: ToolRegistry,
    private val approver: Approver, private val scope: CoroutineScope,
    private val maxSteps: Int = 12, private val maxFailures: Int = 3,
    private val history: TaskHistory? = null, private val context: () -> String? = { null }
) {
    val tasks = MutableStateFlow<List<AgentTask>>(emptyList())
    init { history?.let { h -> tasks.value = h.loadAll() } }

    private fun log(t: AgentTask, kind: String, text: String) { t.log(kind, text); history?.save(t) }
    /** Removes a finished task from the list and from disk. Running tasks must be cancelled first. */
    fun remove(t: AgentTask) {
        if (t.status.value == TaskStatus.RUNNING || t.status.value == TaskStatus.PAUSED) return
        tasks.update { l -> l.filter { it.id != t.id } }; history?.delete(t.id)
    }
    fun clearFinished() { tasks.value.filter { it.status.value != TaskStatus.RUNNING && it.status.value != TaskStatus.PAUSED }.forEach { remove(it) } }

    fun start(goal: String): AgentTask {
        val t = AgentTask(UUID.randomUUID().toString(), goal)
        tasks.update { it + t }; history?.save(t)
        t.job = scope.launch { run(t) }
        return t
    }
    fun cancel(t: AgentTask) { t.job?.cancel() }
    fun cancelAll() { tasks.value.forEach { if (it.status.value == TaskStatus.RUNNING || it.status.value == TaskStatus.PAUSED) cancel(it) } }
    fun pause(t: AgentTask) { t.paused.value = true; t.status.value = TaskStatus.PAUSED }   // effective before the next step
    fun resume(t: AgentTask) { t.paused.value = false; if (t.status.value == TaskStatus.PAUSED) t.status.value = TaskStatus.RUNNING }

    private fun end(t: AgentTask, s: TaskStatus) { t.status.value = s; t.finishedAt = System.currentTimeMillis(); t.current.value = ""; history?.save(t) }
    private fun fail(t: AgentTask, why: String) { log(t, "error", why); end(t, TaskStatus.FAILED) }

    private fun parse(s: String): JSONObject? {
        val a = s.indexOf('{'); val b = s.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return try { JSONObject(s.substring(a, b + 1)) } catch (e: Exception) { null }
    }

    private suspend fun run(t: AgentTask) {
        try {
            val p = provider()
            val sys = buildString {
                append("You are JARVIS, an autonomous agent. Act ONLY through tools; never claim an action that a tool result does not confirm. ")
                append("Reply with exactly one JSON object: {\"tool\":\"name\",\"args\":{...}} to call a tool, or {\"final\":\"summary\"} when finished.\nTools:\n")
                tools.all().forEach { append("- ${it.name}: ${it.description}\n") }
                context()?.let { append("\nContext:\n").append(it.take(6000)).append("\n") }
            }
            val msgs = mutableListOf(ChatMsg("system", sys), ChatMsg("user", t.goal))
            t.current.value = "Planning"
            val plan = p.complete(msgs + ChatMsg("user", "Write a short numbered plan in plain text. Do not call tools yet."))
            log(t, "plan", plan); msgs += ChatMsg("assistant", plan); msgs += ChatMsg("user", "Begin. Reply with JSON only.")
            var failures = 0
            for (step in 1..maxSteps) {
                if (t.paused.value) { t.current.value = "Paused"; t.paused.first { !it } }
                t.current.value = "Thinking (step $step)"
                val reply = p.complete(msgs); msgs += ChatMsg("assistant", reply)
                val json = parse(reply)
                if (json == null) {
                    failures++; log(t, "error", "Reply was not valid JSON")
                    msgs += ChatMsg("user", "Invalid. Reply with one JSON object only.")
                    if (failures >= maxFailures) return fail(t, "Too many invalid replies")
                    continue
                }
                val final = json.optString("final")
                if (final.isNotEmpty()) { log(t, "final", final); return end(t, TaskStatus.DONE) }
                val name = json.optString("tool"); val tool = tools.find(name)
                val args = json.optJSONObject("args")?.let { o -> o.keys().asSequence().associateWith { k -> o.get(k).toString() } } ?: emptyMap()
                val res: ToolResult =
                    if (tool == null) ToolResult.Failure("Unknown tool '$name'")
                    else if (!approver.isEnabled(name)) ToolResult.Failure("Tool '$name' is disabled by the user")
                    else if (tool.requiresApproval && !approver.request(name, args.toString())) ToolResult.Blocked("User denied permission or did not answer in time")
                    else { t.current.value = "Running $name"; tool.execute(args) }
                log(t, "tool", "$name $args -> ${res.text()}")
                if (res is ToolResult.Success || res is ToolResult.Attempted) failures = 0 else failures++
                msgs += ChatMsg("user", "Observation: ${res.text()}")
                if (failures >= maxFailures) return fail(t, "Too many consecutive tool errors")
            }
            fail(t, "Step limit reached")
        } catch (e: CancellationException) { log(t, "cancel", "Cancelled"); end(t, TaskStatus.CANCELLED); throw e }
        catch (e: Exception) { fail(t, e.message ?: e.toString()) }
    }
}
