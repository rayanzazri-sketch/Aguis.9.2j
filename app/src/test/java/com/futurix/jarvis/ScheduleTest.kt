package com.futurix.jarvis

import com.futurix.jarvis.automation.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class ScheduleTest {
    @Test fun codecRoundTrip() { val l = listOf(Scheduled("1", "a", "do x", 8, 30, false)); assertEquals(l, ScheduleCodec.decode(ScheduleCodec.encode(l))) }
    @Test fun nextRunIsFutureWithin24h() {
        val now = System.currentTimeMillis(); val n = ScheduleCodec.nextRun(8, 0, now)
        assertTrue(n > now && n - now <= 24 * 3600_000L + 3600_000L)
        assertEquals(8, Calendar.getInstance().apply { timeInMillis = n }.get(Calendar.HOUR_OF_DAY))
    }
}

class PendingMediaTest {
    @Test fun attachesToLastUserMessageOnce() {
        com.futurix.jarvis.core.PendingMedia.add(com.futurix.jarvis.core.Media("image/jpeg", "QQ=="))
        val h = listOf(com.futurix.jarvis.core.ChatMsg("user", "a"), com.futurix.jarvis.core.ChatMsg("assistant", "b"), com.futurix.jarvis.core.ChatMsg("user", "c"))
        val r = com.futurix.jarvis.core.PendingMedia.attachTo(h)
        assertTrue(r[0].media.isEmpty() && r[2].media.size == 1)
        assertSame(h, com.futurix.jarvis.core.PendingMedia.attachTo(h))
    }
}
