package com.nena.readaloud

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

class DownloadService : Service() {
    companion object {
        const val CH = "voice_dl"
        const val NID = 42

        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
            } catch (e: Exception) {
            }
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private val loop = object : Runnable {
        override fun run() {
            if (Voices.busyId.isEmpty()) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            try {
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NID, build())
            } catch (e: Exception) {
            }
            h.postDelayed(this, 1000)
        }
    }

    private fun build(): Notification {
        val id = Voices.busyId
        val name = Voices.find(id)?.name ?: "音库"
        val st = Voices.status[id] ?: "处理中…"
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("音库:$name")
            .setContentText(st)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CH, "音库下载", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        }
        try {
            val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            ServiceCompat.startForeground(this, NID, build(), type)
        } catch (e: Exception) {
        }
        h.removeCallbacks(loop)
        h.postDelayed(loop, 800)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        h.removeCallbacks(loop)
        super.onDestroy()
    }
}
