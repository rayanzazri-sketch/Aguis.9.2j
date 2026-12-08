package com.futurix.jarvis

import com.futurix.jarvis.godot.GodotProject
import com.futurix.jarvis.projects.ProjectStore
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class Phase6to7Test {
    @Test fun projectsAreIndependentAndPersist() {
        val s = ProjectStore(Files.createTempDirectory("pr").toFile())
        val a = s.create("A", "d", "i"); val b = s.create("B", "", "")
        s.setMemory(a.id, "note A")
        assertEquals(2, s.list().size); assertEquals("note A", s.memory(a.id)); assertEquals("", s.memory(b.id))
        s.delete(a.id); assertEquals(listOf("B"), s.list().map { it.name })
    }
    @Test fun godotNewProjectInspectsAndValidates() {
        val d = Files.createTempDirectory("g").toFile()
        GodotProject.newFiles("Demo").forEach { (p, c) -> java.io.File(d, p).writeText(c) }
        val i = GodotProject.inspect(d)
        assertEquals("Demo", i.name); assertEquals("4.7", i.features); assertEquals(1, i.scripts); assertEquals(1, i.scenes)
        assertTrue(GodotProject.validate(d).isEmpty())
        java.io.File(d, "main.gd").delete()
        assertTrue(GodotProject.validate(d).any { it.contains("missing resource") })
    }
}
