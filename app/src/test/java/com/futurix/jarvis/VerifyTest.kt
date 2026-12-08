package com.futurix.jarvis

import com.futurix.jarvis.core.*
import com.futurix.jarvis.security.*
import org.junit.Assert.*
import org.junit.Test

class VerifyTest {
    @Test fun typedTextFound() = assertTrue(Verify.textShown("package=x\n[3] EditText: hello   world", "hello world"))
    @Test fun typedTextMissing() = assertFalse(Verify.textShown("package=x\n[1] Send", "hello"))
    @Test fun emptyTextNeverVerified() = assertFalse(Verify.textShown("anything", "  "))
    @Test fun sameScreenNotChanged() = assertFalse(Verify.screenChanged("package=a\n[0] OK\n[1] Cancel", "package=a\n[0] OK\n[1] Cancel"))
    @Test fun differentScreenChanged() = assertTrue(Verify.screenChanged("package=a\n[0] OK", "package=b\n[0] Done"))
    @Test fun statusMapping() {
        assertEquals(VerifyStatus.COMPLETED, ToolResult.Success("x").status())
        assertEquals(VerifyStatus.ATTEMPTED, ToolResult.Attempted("x", "n").status())
        assertEquals(VerifyStatus.BLOCKED, ToolResult.Blocked("x").status())
        assertEquals(VerifyStatus.UNSUPPORTED, ToolResult.Unsupported("x").status())
        assertEquals(VerifyStatus.FAILED, ToolResult.Failure("x").status())
    }
    @Test fun permissionStates() {
        assertEquals(PermState.GRANTED, decidePermState(true, true, true, true))
        assertEquals(PermState.REVOKED, decidePermState(false, true, true, true))
        assertEquals(PermState.NOT_REQUESTED, decidePermState(false, false, false, true))
        assertEquals(PermState.REQUIRES_SYSTEM_SETTINGS, decidePermState(false, false, true, true))
        assertEquals(PermState.DENIED, decidePermState(false, false, true, false))
    }
}
