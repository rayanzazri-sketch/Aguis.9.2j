package com.futurix.jarvis.automation

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.*
import com.futurix.jarvis.Graph
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

/** A daily agent task. Runs the normal agent: every tool still needs approval (unanswered approvals are denied after 2 min). */
data class Scheduled(val id: String, val name: String, val goal: String, val hour: Int, val minute: Int, val enabled: Boolean = true)

object ScheduleCodec {
    fun encode(l: List<Scheduled>): String = JSONArray().also { a -> l.forEach {
        a.put(JSONObject().put("id", it.id).put("name", it.name).put("goal", it.goal).put("h", it.hour).put("m", it.minute).put("on", it.enabled)) } }.toString()
    fun decode(s: String): List<Scheduled> { val a = JSONArray(s)
        return (0 until a.length()).map { val o = a.getJSONObject(it)
            Scheduled(o.getString("id"), o.getString("name"), o.getString("goal"), o.getInt("h"), o.getInt("m"), o.optBoolean("on", true)) } }
    fun nextRun(h: Int, m: Int, now: Long = System.currentTimeMillis()): Long =
        Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
}

class ScheduleStore(private val ctx: Context) {
    private val p = ctx.getSharedPreferences("schedules", Context.MODE_PRIVATE)
    fun list(): List<Scheduled> = runCatching { ScheduleCodec.decode(p.getString("items", "[]")!!) }.getOrDefault(emptyList())
    private fun save(l: List<Scheduled>) { p.edit().putString("items", ScheduleCodec.encode(l)).apply(); rescheduleAll() }
    fun add(name: String, goal: String, h: Int, m: Int) = save(list() + Scheduled(UUID.randomUUID().toString(), name, goal, h, m))
    fun toggle(id: String) = save(list().map { if (it.id == id) it.copy(enabled = !it.enabled) else it })
    fun remove(id: String) { cancel(id); save(list().filter { it.id != id }) }
    private fun pi(id: String) = PendingIntent.getBroadcast(ctx, id.hashCode(),
        Intent(ctx, ScheduleReceiver::class.java).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun cancel(id: String) { ctx.getSystemService(AlarmManager::class.java).cancel(pi(id)) }
    /** Inexact alarms (no SCHEDULE_EXACT_ALARM permission): may fire a few minutes late, which is fine for daily tasks. */
    fun rescheduleAll() = list().forEach {
        if (it.enabled) ctx.getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ScheduleCodec.nextRun(it.hour, it.minute), pi(it.id)) else cancel(it.id) }
}

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getStringExtra("id") ?: return
        val store = ScheduleStore(c.applicationContext)
        val t = store.list().firstOrNull { it.id == id && it.enabled } ?: return
        AutomationLog.add("[schedule ${t.name}] started: ${t.goal}")
        runCatching { Graph.agent.start(t.goal) }.onFailure { AutomationLog.add("[schedule ${t.name}] error: ${it.message}") }
        store.rescheduleAll()   // next day
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_BOOT_COMPLETED) ScheduleStore(c.applicationContext).rescheduleAll() }
}
