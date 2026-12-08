package com.futurix.jarvis.agent

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Persists agent tasks (one JSON file each) so history survives restarts. Never stores API keys. */
class TaskHistory(private val dir: File, private val keep: Int = 100) {
    init { dir.mkdirs() }
    private fun f(id: String) = File(dir, File(id).name + ".json")

    @Synchronized fun save(t: AgentTask) {
        val ev = JSONArray(); t.events.value.forEach { ev.put(JSONObject().put("t", it.time).put("k", it.kind).put("x", it.text)) }
        val j = JSONObject().put("id", t.id).put("goal", t.goal).put("start", t.startedAt)
            .put("end", t.finishedAt ?: JSONObject.NULL).put("status", t.status.value.name).put("events", ev)
        val tmp = File(dir, t.id + ".tmp"); tmp.writeText(j.toString()); if (!tmp.renameTo(f(t.id))) { f(t.id).writeText(j.toString()); tmp.delete() }
        prune()
    }

    @Synchronized fun delete(id: String) { f(id).delete() }
    @Synchronized fun clear() { dir.listFiles()?.forEach { it.delete() } }

    /** Tasks that were RUNNING/PAUSED when the app died are restored as FAILED with an explanatory event. */
    @Synchronized fun loadAll(): List<AgentTask> =
        (dir.listFiles { x -> x.extension == "json" } ?: emptyArray()).mapNotNull { file -> runCatching { read(file) }.getOrNull() }.sortedBy { it.startedAt }

    private fun read(file: File): AgentTask {
        val j = JSONObject(file.readText())
        val t = AgentTask(j.getString("id"), j.getString("goal"), j.getLong("start"))
        val a = j.getJSONArray("events")
        t.events.value = (0 until a.length()).map { val o = a.getJSONObject(it); AgentEvent(o.getLong("t"), o.getString("k"), o.getString("x")) }
        var st = TaskStatus.valueOf(j.getString("status"))
        if (st == TaskStatus.RUNNING || st == TaskStatus.PAUSED) {
            st = TaskStatus.FAILED
            t.events.value = t.events.value + AgentEvent(System.currentTimeMillis(), "error", "Interrupted: the app was closed while this task was running")
            t.finishedAt = file.lastModified()
        } else t.finishedAt = if (j.isNull("end")) null else j.getLong("end")
        t.status.value = st; t.current.value = ""
        return t
    }

    private fun prune() {
        val files = (dir.listFiles { x -> x.extension == "json" } ?: return).sortedByDescending { it.lastModified() }
        files.drop(keep).forEach { it.delete() }
    }
}
