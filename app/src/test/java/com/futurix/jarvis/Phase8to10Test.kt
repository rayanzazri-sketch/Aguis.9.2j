package com.futurix.jarvis

import com.futurix.jarvis.automation.Rule
import com.futurix.jarvis.automation.RuleCodec
import com.futurix.jarvis.tools.ShellRunner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Phase8to10Test {
    private val sh = if (File("/system/bin/sh").exists()) "/system/bin/sh" else "/bin/sh"
    @Test fun shellRunsCommand() = runBlocking {
        val (c, o) = ShellRunner.run(sh, "echo hello", File(".")); assertEquals(0, c); assertEquals("hello", o.trim())
    }
    @Test fun shellTimeoutKillsProcess() = runBlocking {
        val t = System.currentTimeMillis(); val (c, _) = ShellRunner.run(sh, "exec sleep 5", File("."), 300)
        assertNotEquals(0, c); assertTrue(System.currentTimeMillis() - t < 4500)
    }
    @Test fun ruleCodecRoundTrip() {
        val r = listOf(Rule("1", "Teacher", "com.whatsapp", "Mr X", "polite", true), Rule("2", "B", "p", "", "", false))
        assertEquals(r, RuleCodec.decode(RuleCodec.encode(r)))
    }
}
