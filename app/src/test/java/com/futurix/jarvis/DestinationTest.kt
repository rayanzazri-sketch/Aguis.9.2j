package com.futurix.jarvis

import com.futurix.jarvis.godot.GodotTarget
import com.futurix.jarvis.navigation.Destination
import org.junit.Assert.*
import org.junit.Test

class DestinationTest {
    @Test fun routesAreUnique() =
        assertEquals(Destination.entries.size, Destination.entries.map { it.route }.toSet().size)
    @Test fun sevenMainDestinations() = assertEquals(7, Destination.entries.size)
    @Test fun godotTarget() { assertEquals("4.7", GodotTarget.VERSION); assertTrue(GodotTarget.isSupported("4.7")) }
}
