package com.futurix.jarvis.security

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.futurix.jarvis.MainActivity
import com.futurix.jarvis.core.Approver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

class ApprovalRequest(val tool: String, val args: String, val result: CompletableDeferred<Boolean> = CompletableDeferred())

/**
 * Per-tool on/off switches + approval prompts. A request that nobody answers within [timeoutMs] is DENIED
 * (an agent must never wait forever or proceed silently). A notification tells the user an approval is waiting.
 */
class PermissionManager(private val ctx: Context, private val timeoutMs: Long = 120_000) : Approver {
    private val p = ctx.getSharedPreferences("tool_perms", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    val pending = MutableStateFlow<ApprovalRequest?>(null)
    override fun isEnabled(tool: String) = p.getBoolean(tool, true)
    fun setEnabled(tool: String, on: Boolean) = p.edit().putBoolean(tool, on).apply()

    override suspend fun request(tool: String, args: String): Boolean = mutex.withLock {
        val r = ApprovalRequest(tool, args); pending.value = r; notifyWaiting(tool)
        try { withTimeoutOrNull(timeoutMs) { r.result.await() } ?: false }
        finally { pending.value = null; cancelNotification() }
    }

    private fun notifyWaiting(tool: String) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("approvals", "Agent approvals", NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
            val n = android.app.Notification.Builder(ctx, "approvals").setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("JARVIS needs your approval").setContentText("Tool: $tool. Open the app to allow or deny (auto-denied in 2 min).")
                .setContentIntent(open).setAutoCancel(true).build()
            nm.notify(2, n)
        } catch (e: Exception) { /* notifications may be disabled: the in-app dialog still works */ }
    }
    private fun cancelNotification() { try { ctx.getSystemService(NotificationManager::class.java).cancel(2) } catch (e: Exception) { } }
}
