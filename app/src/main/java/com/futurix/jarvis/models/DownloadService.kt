package com.futurix.jarvis.models

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.futurix.jarvis.Graph
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

/** Foreground service that keeps the process alive while a model download runs (unverified on device). */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    companion object {
        private const val CH = "jarvis_download"; private const val ID = 4107
        fun start(ctx: Context) {
            val i = Intent(ctx, DownloadService::class.java)
            runCatching { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) }
        }
    }
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, "Model downloads", NotificationManager.IMPORTANCE_LOW))
        fun note(text: String, pct: Int) = NotificationCompat.Builder(this, CH).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("JARVIS model download").setContentText(text).setOnlyAlertOnce(true).setOngoing(true)
            .setProgress(100, pct.coerceIn(0, 100), pct < 0).build()
        val first = note("Starting…", -1)
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, first)
        scope.coroutineContext.cancelChildren()
        scope.launch {
            Graph.downloader.state.collectLatest { s ->
                when (s?.phase) {
                    DownloadPhase.RUNNING -> nm.notify(ID, note(s.name, if (s.total > 0) (s.downloaded * 100 / s.total).toInt() else -1))
                    else -> { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }   // DONE/PAUSED/FAILED/null
                }
            }
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
