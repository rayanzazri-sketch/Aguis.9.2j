package com.futurix.jarvis.godot

import com.futurix.jarvis.core.ToolRegistry
import com.futurix.jarvis.core.ToolResult
import com.futurix.jarvis.tools.FnTool
import com.futurix.jarvis.tools.Workspace
import java.io.File

data class GodotInfo(val name: String?, val features: String?, val mainScene: String?, val scripts: Int, val scenes: Int)

object GodotProject {
    private fun files(dir: File) = dir.walkTopDown().filter { f -> f.isFile && f.relativeTo(dir).path.split('/').none { it.startsWith(".") } }.toList()

    fun inspect(dir: File): GodotInfo {
        val f = File(dir, "project.godot"); require(f.isFile) { "No project.godot in this folder" }
        val t = f.readText()
        fun v(k: String) = Regex("(?m)^" + Regex.escape(k) + "=(.*)$").find(t)?.groupValues?.get(1)?.trim()
        val all = files(dir)
        return GodotInfo(v("config/name")?.trim('"'), v("config/features")?.let { Regex("\"([0-9.]+)\"").find(it)?.groupValues?.get(1) },
            v("run/main_scene")?.trim('"'), all.count { it.extension == "gd" }, all.count { it.extension == "tscn" })
    }

    /** Static checks only (headers, missing res:// paths, scripts without extends). Does NOT run Godot. */
    fun validate(dir: File): List<String> {
        val info = runCatching { inspect(dir) }.getOrElse { return listOf(it.message ?: "invalid project") }
        val out = mutableListOf<String>()
        if (info.features == null) out += "project.godot: no config/features version"
        info.mainScene?.removePrefix("res://")?.let { if (!File(dir, it).exists()) out += "Main scene missing: $it" }
        files(dir).forEach { f ->
            val rel = f.relativeTo(dir).path
            when (f.extension) {
                "tscn" -> { val t = f.readText()
                    if (!t.trimStart().startsWith("[gd_scene")) out += "$rel: invalid scene header"
                    Regex("path=\"res://([^\"]+)\"").findAll(t).forEach { m -> if (!File(dir, m.groupValues[1]).exists()) out += "$rel: missing resource ${m.groupValues[1]}" } }
                "gd" -> if (!Regex("(?m)^\\s*(extends|class_name)\\b").containsMatchIn(f.readText())) out += "$rel: no extends/class_name"
            }
        }
        return out
    }

    fun newFiles(name: String): Map<String, String> = mapOf(
        "project.godot" to "; Engine configuration file.\nconfig_version=5\n\n[application]\n\nconfig/name=\"${name.replace("\"", "")}\"\nrun/main_scene=\"res://main.tscn\"\nconfig/features=PackedStringArray(\"${GodotTarget.VERSION}\")\n",
        "main.tscn" to "[gd_scene load_steps=2 format=3]\n\n[ext_resource type=\"Script\" path=\"res://main.gd\" id=\"1\"]\n\n[node name=\"Main\" type=\"Node2D\"]\nscript = ExtResource(\"1\")\n",
        "main.gd" to "extends Node2D\n\nfunc _ready() -> void:\n\tprint(\"Hello from JARVIS\")\n")
}

fun registerGodotTools(r: ToolRegistry, ws: Workspace) {
    r.register(FnTool("godot_new_project", "Create a Godot ${GodotTarget.VERSION} project (project.godot, main scene+script). args: path, name", true) { a ->
        val d = ws.resolve(a["path"] ?: "")
        if (File(d, "project.godot").exists()) ToolResult.Failure("project.godot already exists")
        else { GodotProject.newFiles(a["name"] ?: "NewGame").forEach { (p, c) -> File(d, p).apply { parentFile?.mkdirs() }.writeText(c) }
            ToolResult.Success("Created Godot project in '${a["path"]}'") }
    })
    r.register(FnTool("godot_inspect", "Read project.godot and count scripts/scenes. args: path", false) { a ->
        val i = GodotProject.inspect(ws.resolve(a["path"] ?: "")); ToolResult.Success(i.toString())
    })
    r.register(FnTool("godot_validate", "Static validation of a Godot project (does not run Godot). args: path", false) { a ->
        val p = GodotProject.validate(ws.resolve(a["path"] ?: ""))
        ToolResult.Success(if (p.isEmpty()) "No static problems found (not executed in Godot)" else p.joinToString("\n"))
    })
    r.register(FnTool("godot_run", "Launch/test a project in Godot", false) {
        ToolResult.Unsupported("No Godot executable can run on this Android device, so projects cannot be launched or tested here.")
    })
}
