package com.arena.offlinemessenger.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.arena.offlinemessenger.MainActivity
import com.arena.offlinemessenger.OfflineMessengerApp
import com.arena.offlinemessenger.R
import com.arena.offlinemessenger.transport.ConnectionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ConnectionService : Service() {

    companion object {
        private const val TAG = "ConnectionService"
        private const val NOTIF_ID_SERVICE = 1001
        private const val NOTIF_ID_MESSAGE_BASE = 2000

        const val ACTION_START = "com.arena.offlinemessenger.action.START"
        const val ACTION_STOP = "com.arena.offlinemessenger.action.STOP"

        fun start(context: Context) {
            val intent = Intent(context, ConnectionService::class.java).apply { action = ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ConnectionService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var eventsJob: Job? = null
    private var messageNotifCounter = 0

    private val container get() = (application as OfflineMessengerApp).container
    private val connectionManager: ConnectionManager get() = container.connectionManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForegroundSafely()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                startForeground(NOTIF_ID_SERVICE, buildServiceNotification())
                ensureRunning()
                return START_STICKY
            }
        }
    }

    private fun ensureRunning() {
        if (!connectionManager.isRunning.value) {
            connectionManager.start()
        }
        if (eventsJob == null) {
            eventsJob = scope.launch {
                connectionManager.connectionEvents.collectLatest { event ->
                    when (event) {
                        is ConnectionManager.ConnectionEvent.IncomingChat -> {
                            maybeShowMessageNotification(event.peerId)
                        }
                        else -> {}
                    }
                }
            }
        }
    }

    private fun maybeShowMessageNotification(peerId: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        scope.launch {
            try {
                val notificationsEnabled = container.settingsRepository.notificationsEnabledFlow.first()
                if (!notificationsEnabled) return@launch
                val peer = container.peerRepository.getPeer(peerId)
                val title = getString(R.string.notif_new_message)
                val body = getString(R.string.notif_new_message_from, peer?.displayName ?: peerId.take(8))
                val notif = NotificationCompat.Builder(this@ConnectionService, OfflineMessengerApp.CHANNEL_MESSAGES)
                    .setSmallIcon(android.R.drawable.ic_dialog_email)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setContentIntent(openAppPendingIntent())
                    .setAutoCancel(true)
                    .build()
                nm.notify(NOTIF_ID_MESSAGE_BASE + (messageNotifCounter++ % 100), notif)
            } catch (e: SecurityException) {
                Log.w(TAG, "notification permission missing: ${e.message}")
            } catch (e: Exception) {
                Log.w(TAG, "notification error: ${e.message}")
            }
        }
    }

    private fun buildServiceNotification(): Notification {
        return NotificationCompat.Builder(this, OfflineMessengerApp.CHANNEL_CONNECTION)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(getString(R.string.notif_service_running))
            .setContentText(getString(R.string.notif_service_detail))
            .setContentIntent(openAppPendingIntent())
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "توقف",
                stopPendingIntent()
            )
            .build()
    }

    private fun openAppPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        return PendingIntent.getActivity(this, 0, intent, flags)
    }

    private fun stopPendingIntent(): PendingIntent {
        val intent = Intent(this, ConnectionService::class.java).apply { action = ACTION_STOP }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        return PendingIntent.getService(this, 1, intent, flags)
    }

    private fun stopForegroundSafely() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onDestroy() {
        eventsJob?.cancel()
        scope.cancel()
        // نکته: connectionManager را اینجا stop نمی‌کنیم اگر UI هنوز فعال است.
        // اما برای سادگی، وقتی سرویس از بین رفت اتصال هم بسته می‌شود.
        // در نسخه بهتر باید ref-count داشت.
        super.onDestroy()
    }
}
