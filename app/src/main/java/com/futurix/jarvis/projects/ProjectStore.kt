package com.futurix.jarvis.projects

import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Project(val id: String, val name: String, val description: String, val instructions: String)

/** File-based projects: <base>/<id>/{project.json, memory.md, files/}. Each project is fully independent. */
class ProjectStore(private val base: File) {
    init { base.mkdirs() }
    fun dir(id: String) = File(base, File(id).name)
    fun filesDir(id: String) = File(dir(id), "files").apply { mkdirs() }
    fun load(id: String): Project {
        val j = JSONObject(File(dir(id), "project.json").readText())
        return Project(id, j.optString("name"), j.optString("description"), j.optString("instructions"))
    }
    fun list(): List<Project> = (base.listFiles { f -> File(f, "project.json").exists() } ?: emptyArray())
        .mapNotNull { runCatching { load(it.name) }.getOrNull() }.sortedBy { it.name.lowercase() }
    fun save(p: Project) {
        dir(p.id).mkdirs()
        File(dir(p.id), "project.json").writeText(JSONObject().put("name", p.name).put("description", p.description).put("instructions", p.instructions).toString())
    }
    fun create(name: String, desc: String, instr: String): Project =
        Project(UUID.randomUUID().toString(), name, desc, instr).also { save(it); filesDir(it.id) }
    fun memory(id: String) = File(dir(id), "memory.md").let { if (it.exists()) it.readText() else "" }
    fun setMemory(id: String, text: String) = File(dir(id), "memory.md").writeText(text)
    fun delete(id: String) = dir(id).deleteRecursively()
}
