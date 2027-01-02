package com.lenshub.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.lenshub.domain.repository.LanSyncController
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Keeps LensHub's TLS LAN Sync server alive in the background during APK pushes or bundle pulls.
 */
@AndroidEntryPoint
class LanSyncForegroundService : Service() {

    @Inject lateinit var lanSyncController: LanSyncController

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            lanSyncController.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val state = lanSyncController.state.value
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "LAN Sync Server", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Active while syncing with Windows PC over local Wi-Fi"
            }
        )
        val stopIntent = Intent(this, LanSyncForegroundService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this, 4201, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("DarrenHub LAN Sync active")
            .setContentText(if (state.running) "${state.baseUrl} · PIN ${state.pin}" else "Starting local TLS server…")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        return START_NOT_STICKY
    }

    companion object {
        const val CHANNEL_ID = "lenshub_lan_sync"
        const val NOTIF_ID = 4200
        const val ACTION_STOP = "com.lenshub.platform.action.STOP_LAN_SYNC"

        fun start(context: Context) {
            val intent = Intent(context, LanSyncForegroundService::class.java)
            runCatching { context.startForegroundService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, LanSyncForegroundService::class.java).apply { action = ACTION_STOP }
            runCatching { context.startService(intent) }
        }
    }
}
