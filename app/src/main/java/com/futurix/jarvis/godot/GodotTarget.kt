package com.futurix.jarvis.godot

/** Godot module targets Godot 4.7 (read from project.godot -> config/features). Implemented in Phase 7. */
object GodotTarget {
    const val VERSION = "4.7"
    fun isSupported(featureVersion: String) = featureVersion.startsWith("4.")
}
